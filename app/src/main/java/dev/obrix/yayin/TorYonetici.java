package dev.obrix.yayin;

import android.content.Context;
import android.util.Log;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

/**
 * Gömülü tor sürecini (libtor.so) yönetir ve .onion adresini üretir.
 *
 * libtor.so bir yürütülebilir ikilidir (ELF, aarch64/arm) ve APK'nın
 * nativeLibraryDir'inden çalıştırılır — Android 10+ W^X kuralı yalnızca
 * buradan yürütmeye izin verir.
 */
public class TorYonetici {

    private static final String ETIKET = "TorYonetici";
    private static final int ONION_BEKLEME_SN = 150;

    private final Context ctx;
    private Process surec;
    private Thread izleyici;
    private volatile boolean durdurulsun = false;

    public TorYonetici(Context ctx) {
        this.ctx = ctx.getApplicationContext();
    }

    // ------------------------------------------------------------ yollar
    public static File torDizini(Context c) {
        File d = new File(c.getFilesDir(), "tor");
        if (!d.exists() && !d.mkdirs()) {
            Log.w(ETIKET, "tor dizini oluşturulamadı: " + d);
        }
        return d;
    }

    public static File hsDizini(Context c) {
        File d = new File(torDizini(c), "hs");
        if (!d.exists() && !d.mkdirs()) {
            Log.w(ETIKET, "hs dizini oluşturulamadı: " + d);
        }
        return d;
    }

    public static File hostnameDosyasi(Context c) {
        return new File(hsDizini(c), "hostname");
    }

    public static File gunlukDosyasi(Context c) {
        return new File(torDizini(c), "tor.log");
    }

    public static File ikili(Context c) {
        return new File(c.getApplicationInfo().nativeLibraryDir, "libtor.so");
    }

    public static boolean kullanilabilir(Context c) {
        File f = ikili(c);
        return f.isFile() && f.canExecute();
    }

    public static String onionOku(Context c) {
        java.io.FileInputStream giris = null;
        try {
            File f = hostnameDosyasi(c);
            if (!f.isFile()) {
                return "";
            }
            giris = new java.io.FileInputStream(f);
            byte[] tampon = new byte[128];
            int n = giris.read(tampon);
            String ad = n > 0 ? new String(tampon, 0, n, StandardCharsets.UTF_8).trim() : "";
            return ad.endsWith(".onion") ? ad : "";
        } catch (Throwable e) {
            return "";
        } finally {
            if (giris != null) {
                try {
                    giris.close();
                } catch (Throwable yoksay) {
                    // yoksay
                }
            }
        }
    }

    // ------------------------------------------------------------ torrc
    private String torrcMetni(int yerelPort) {
        StringBuilder s = new StringBuilder();
        s.append("# Obrix Yayın — otomatik üretildi\n");
        s.append("SocksPort 0\n");
        s.append("ControlPort 0\n");
        s.append("ClientOnly 1\n");
        s.append("DataDirectory ").append(new File(torDizini(ctx), "data").getAbsolutePath()).append('\n');
        s.append("Log notice file ").append(gunlukDosyasi(ctx).getAbsolutePath()).append('\n');
        s.append("Log err stdout\n");
        s.append("HiddenServiceDir ").append(hsDizini(ctx).getAbsolutePath()).append('\n');
        s.append("HiddenServiceVersion 3\n");
        s.append("HiddenServicePort 80 127.0.0.1:").append(yerelPort).append('\n');
        return s.toString();
    }

    private void torrcYaz(int yerelPort) throws IOException {
        File torrc = new File(torDizini(ctx), "torrc");
        try (FileOutputStream f = new FileOutputStream(torrc)) {
            f.write(torrcMetni(yerelPort).getBytes(StandardCharsets.UTF_8));
        }
        torrc.setReadable(true, true);
    }

    // ------------------------------------------------------------ başlat
    /**
     * tor'u başlatır; süreç ayağa kalkarsa true döner.
     * Onion adresinin oluşması arka planda izlenir (Durum.onion).
     */
    public boolean basla(int yerelPort) {
        File ikili = ikili(ctx);
        if (!ikili.isFile()) {
            Durum.torDurumu = "hata: libtor.so bulunamadı (APK bozuk olabilir)";
            Durum.degisti();
            return false;
        }
        try {
            torrcYaz(yerelPort);
        } catch (IOException e) {
            Durum.torDurumu = "hata: torrc yazılamadı (" + e.getMessage() + ")";
            Durum.degisti();
            return false;
        }
        // eski hostname dosyası kalsın (adres kalıcı); yoksa tor üretir
        List<String> komut = new ArrayList<>();
        komut.add(ikili.getAbsolutePath());
        komut.add("-f");
        komut.add(new File(torDizini(ctx), "torrc").getAbsolutePath());

        File ev = ctx.getFilesDir();
        File tmp = new File(ctx.getCacheDir(), "tor-tmp");
        if (!tmp.exists()) {
            //noinspection ResultOfMethodCallIgnored
            tmp.mkdirs();
        }
        ProcessBuilder pb = new ProcessBuilder(komut);
        pb.directory(ev);
        pb.redirectErrorStream(true);
        pb.environment().put("HOME", ev.getAbsolutePath());
        pb.environment().put("TMPDIR", tmp.getAbsolutePath());
        pb.environment().put("LANG", "C");
        try {
            surec = pb.start();
        } catch (IOException e) {
            Durum.torDurumu = "hata: tor çalıştırılamadı (" + e.getMessage() + ")";
            Durum.degisti();
            return false;
        }
        Durum.torIstendi = true;
        Durum.torDurumu = "başlıyor…";
        Durum.degisti();
        izleyici = new Thread(this::izle, "tor-izleyici");
        izleyici.setDaemon(true);
        izleyici.start();
        return true;
    }

    // ------------------------------------------------------------ izle
    private void izle() {
        Thread cikti = new Thread(() -> {
            try (BufferedReader r = new BufferedReader(
                    new InputStreamReader(surec.getInputStream(), StandardCharsets.UTF_8))) {
                String satir;
                while ((satir = r.readLine()) != null) {
                    if (satir.contains("Bootstrapped ")) {
                        int i = satir.indexOf("Bootstrapped ");
                        Durum.torDurumu = "ağa bağlanıyor " +
                                satir.substring(i + 13, Math.min(satir.length(), i + 20)).trim();
                        Durum.degisti();
                    } else if (satir.contains("err") || satir.contains("[warn]")) {
                        Log.w(ETIKET, satir);
                    }
                }
            } catch (Throwable yoksay) {
                // süreç kapandı
            }
        }, "tor-cikti");
        cikti.setDaemon(true);
        cikti.start();

        long bitis = System.currentTimeMillis() + ONION_BEKLEME_SN * 1000L;
        while (!durdurulsun && System.currentTimeMillis() < bitis) {
            String ad = onionOku(ctx);
            if (!ad.isEmpty()) {
                boolean yeni = !ad.equals(Durum.onion);
                Durum.onion = ad;
                Durum.torDurumu = "hazır";
                if (yeni) {
                    Durum.degisti();
                }
                // adres hazır; süreç yaşadığı sürece bekle
                while (!durdurulsun && surec != null && surec.isAlive()) {
                    try {
                        Thread.sleep(1500);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                return;
            }
            if (surec == null || !surec.isAlive()) {
                Durum.torDurumu = "hata: tor süreci beklenmedik şekilde kapandı";
                Durum.degisti();
                return;
            }
            try {
                Thread.sleep(700);
            } catch (InterruptedException e) {
                return;
            }
        }
        if (!durdurulsun && Durum.onion.isEmpty()) {
            Durum.torDurumu = "hata: onion adresi " + ONION_BEKLEME_SN + " sn içinde oluşmadı";
            Durum.degisti();
        }
    }

    // ------------------------------------------------------------ durdur
    public void durdur() {
        durdurulsun = true;
        if (izleyici != null) {
            izleyici.interrupt();
            izleyici = null;
        }
        if (surec != null) {
            try {
                surec.destroy();
                if (!surec.waitFor(4, TimeUnit.SECONDS)) {
                    surec.destroyForcibly();
                }
            } catch (Throwable yoksay) {
                // zaten kapalı
            }
            surec = null;
        }
        Durum.torIstendi = false;
        Durum.torDurumu = "";
        Durum.onion = "";
    }

    public static void temizle(Context c) {
        // onion kimliğini silmek adresi değiştirir; kullanıcı isterse çağırır
        File hs = hsDizini(c);
        File[] dosyalar = hs.listFiles();
        if (dosyalar != null) {
            for (File f : dosyalar) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
    }
}

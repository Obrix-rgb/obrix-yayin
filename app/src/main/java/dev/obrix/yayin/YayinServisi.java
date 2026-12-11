package dev.obrix.yayin;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.util.Log;

import org.json.JSONObject;

/**
 * Yayın servisi: Python sunucusunu ve (istenirse) tor gizli servisini ayakta tutar.
 * Ön plan bildirimi sayesinde uygulama arka plana atılsa da yayın sürer.
 */
public class YayinServisi extends Service implements Durum.Dinleyici {

    private static final String ETIKET = "YayinServisi";
    public static final String EYLEM_BASLAT = "dev.obrix.yayin.BASLAT";
    public static final String EYLEM_DURDUR = "dev.obrix.yayin.DURDUR";
    public static final String EYLEM_ONION_YENILE = "dev.obrix.yayin.ONION_YENILE";
    public static final String EK_KLASOR = "klasor";
    public static final String EK_TUR = "tur";
    public static final String EK_PORT = "port";
    public static final String EK_LAN = "lan";
    public static final String EK_TOR = "tor";

    private static final String KANAL = "yayin";
    private static final int BILDIRIM = 41;

    private TorYonetici tor;
    private final Handler ana = new Handler(Looper.getMainLooper());
    private volatile boolean calisiyor = false;

    // ------------------------------------------------------------ yaşam döngüsü
    @Override
    public void onCreate() {
        super.onCreate();
        kanalOlustur();
        Durum.ekle(this);
    }

    @Override
    public void onDestroy() {
        Durum.cikar(this);
        kapat();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public int onStartCommand(Intent niyet, int bayraklar, int baslangicId) {
        String eylem = niyet != null && niyet.getAction() != null ? niyet.getAction() : EYLEM_BASLAT;
        if (EYLEM_DURDUR.equals(eylem)) {
            kapat();
            stopForeground(true);
            stopSelf();
            return START_NOT_STICKY;
        }
        if (EYLEM_ONION_YENILE.equals(eylem)) {
            onionYenile();
            return START_STICKY;
        }
        if (niyet == null) {
            return START_NOT_STICKY;
        }
        String klasor = niyet.getStringExtra(EK_KLASOR);
        String tur = niyet.getStringExtra(EK_TUR);
        int port = niyet.getIntExtra(EK_PORT, 8080);
        boolean lan = niyet.getBooleanExtra(EK_LAN, false);
        boolean torIstendi = niyet.getBooleanExtra(EK_TOR, false);
        if (klasor == null) {
            Durum.hata = "Site klasörü verilmedi";
            Durum.degisti();
            stopSelf();
            return START_NOT_STICKY;
        }
        bildirimGuncelle("Hazırlanıyor…");
        baslat(klasor, tur, port, lan, torIstendi);
        return START_STICKY;
    }

    // ------------------------------------------------------------ başlat / kapat
    private void baslat(String klasor, String tur, int port, boolean lan,
                        boolean torIstendi) {
        if (calisiyor) {
            // yeniden yayın: önce temizle
            kapat();
        }
        Durum.hata = "";
        Durum.onion = "";
        Durum.torDurumu = "";
        Durum.degisti();
        final int istenenPort = port;
        final boolean istenenLan = lan;
        new Thread(() -> {
            String sonuc;
            try {
                sonuc = Sunucu.baslat(getApplicationContext(), klasor, istenenPort, istenenLan, tur);
            } catch (Throwable e) {
                Log.e(ETIKET, "python başlatma hatası", e);
                sonuc = "{\"ok\":false,\"hata\":\"" + String.valueOf(e.getMessage())
                        .replace("\"", "'") + "\"}";
            }
            boolean ok = false;
            int gercekPort = 0;
            String gercekTur = "";
            String hata = "";
            try {
                JSONObject j = new JSONObject(sonuc);
                ok = j.optBoolean("ok", false);
                gercekPort = j.optInt("port", 0);
                gercekTur = j.optString("tur", "");
                hata = j.optString("hata", "");
            } catch (Throwable e) {
                hata = "Sunucu yanıtı okunamadı: " + sonuc;
            }
            if (!ok) {
                Durum.sunucuCalisiyor = false;
                Durum.hata = hata.isEmpty() ? "Sunucu başlatılamadı" : hata;
                Durum.degisti();
                bildirimGuncelle("Başlatılamadı");
                return;
            }
            Durum.sunucuCalisiyor = true;
            Durum.port = gercekPort;
            Durum.tur = gercekTur;
            Durum.yerelAg = istenenLan;
            calisiyor = true;
            Durum.degisti();
            bildirimGuncelle(null);

            if (torIstendi) {
                torBaslat(gercekPort);
            }
        }, "yayin-baslat").start();
    }

    private void torBaslat(int port) {
        if (!TorYonetici.kullanilabilir(this)) {
            Durum.torIstendi = false;
            Durum.torDurumu = "hata: gömülü tor bu cihazla uyumlu değil (yalnız ARM)";
            Durum.degisti();
            bildirimGuncelle("Tor kullanılamıyor");
            return;
        }
        ana.post(() -> {
            if (tor != null) {
                tor.durdur();
            }
            tor = new TorYonetici(this);
            boolean ok = tor.basla(port);
            if (!ok) {
                bildirimGuncelle("Tor başlatılamadı");
            }
        });
    }

    /** Yeni bir .onion kimliği üretir (eski adres geçersiz olur). */
    private void onionYenile() {
        final int port = Durum.port;
        if (port <= 0) {
            Durum.torDurumu = "hata: önce siteyi yayınla";
            Durum.degisti();
            return;
        }
        Durum.onion = "";
        Durum.torIstendi = true;
        Durum.torDurumu = "yeni kimlik üretiliyor…";
        Durum.degisti();
        if (tor != null) {
            tor.durdur();
            tor = null;
        }
        TorYonetici.temizle(this);
        tor = new TorYonetici(this);
        if (!tor.basla(port)) {
            Durum.torIstendi = false;
        }
    }

    public void kapat() {
        calisiyor = false;
        if (tor != null) {
            tor.durdur();
            tor = null;
        }
        try {
            Sunucu.durdur(getApplicationContext());
        } catch (Throwable yoksay) {
            // python henüz yüklenmemiş olabilir
        }
        Durum.sunucuCalisiyor = false;
        Durum.port = 0;
        Durum.torIstendi = false;
        Durum.torDurumu = "";
        Durum.onion = "";
        Durum.degisti();
    }

    // ------------------------------------------------------------ bildirim
    private void kanalOlustur() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            return;
        }
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }
        NotificationChannel kanal = new NotificationChannel(
                KANAL, "Yayın", NotificationManager.IMPORTANCE_LOW);
        kanal.setDescription("Yayın durumu ve Tor adresi");
        nm.createNotificationChannel(kanal);
    }

    private PendingIntent icerikNiyeti() {
        Intent ac = new Intent(this, MainActivity.class);
        ac.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int bayrak = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            bayrak |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getActivity(this, 0, ac, bayrak);
    }

    private PendingIntent durdurNiyeti() {
        Intent i = new Intent(this, YayinServisi.class).setAction(EYLEM_DURDUR);
        int bayrak = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= 23) {
            bayrak |= PendingIntent.FLAG_IMMUTABLE;
        }
        return PendingIntent.getService(this, 1, i, bayrak);
    }

    private void bildirimGuncelle(String ekBaslik) {
        ana.post(() -> {
            String baslik = "Obrix Yayın";
            StringBuilder icerik = new StringBuilder();
            if (Durum.sunucuCalisiyor) {
                icerik.append("Yerel: ").append(Durum.yerelAdres());
            } else {
                icerik.append(ekBaslik != null ? ekBaslik : "Çalışmıyor");
            }
            if (!Durum.onion.isEmpty()) {
                icerik.append("  ·  Onion: ").append(Durum.onion);
            } else if (Durum.torIstendi) {
                icerik.append("  ·  Tor: ").append(Durum.torDurumu);
            }

            Notification.Builder b = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? new Notification.Builder(this, KANAL)
                    : new Notification.Builder(this);
            b.setContentTitle(baslik)
                    .setContentText(icerik.toString())
                    .setStyle(new Notification.BigTextStyle().bigText(icerik.toString()))
                    .setSmallIcon(android.R.drawable.stat_sys_upload)
                    .setOngoing(true)
                    .setContentIntent(icerikNiyeti())
                    .addAction(new Notification.Action.Builder(
                            android.R.drawable.ic_menu_close_clear_cancel, "Durdur",
                            durdurNiyeti()).build());
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.LOLLIPOP) {
                b.setVisibility(Notification.VISIBILITY_PUBLIC);
            }
            Notification n = b.build();
            try {
                startForeground(BILDIRIM, n);
            } catch (Throwable e) {
                Log.w(ETIKET, "startForeground: " + e);
            }
        });
    }

    // ------------------------------------------------------------ Durum dinleyici
    @Override
    public void degisti() {
        bildirimGuncelle(null);
    }

    // ------------------------------------------------------------ yardımcı
    public static void baslat(Context c, String klasor, String tur, int port,
                              boolean lan, boolean tor) {
        Intent i = new Intent(c, YayinServisi.class)
                .setAction(EYLEM_BASLAT)
                .putExtra(EK_KLASOR, klasor)
                .putExtra(EK_TUR, tur)
                .putExtra(EK_PORT, port)
                .putExtra(EK_LAN, lan)
                .putExtra(EK_TOR, tor);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            c.startForegroundService(i);
        } else {
            c.startService(i);
        }
    }

    public static void durdur(Context c) {
        Intent i = new Intent(c, YayinServisi.class).setAction(EYLEM_DURDUR);
        c.startService(i);
    }

    public static void onionYenile(Context c) {
        Intent i = new Intent(c, YayinServisi.class).setAction(EYLEM_ONION_YENILE);
        c.startService(i);
    }
}

package dev.obrix.yayin;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextWatcher;
import android.view.View;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.Spinner;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;

/**
 * Ana ekran: kod gir → yayınla → "Tor'da açılsın mı?" sorusu → bağlantı.
 */
public class MainActivity extends Activity implements Durum.Dinleyici {

    private static final int DOSYA_ISTEGI = 42;

    private EditText adKutusu;
    private EditText kodKutusu;
    private EditText portKutusu;
    private Spinner turSecici;
    private CheckBox yerelAgKutusu;
    private Button yayinlaDugmesi;
    private TextView durumYazisi;
    private TextView linkYazisi;
    private TextView gunlukYazisi;
    private Button kopyalaDugmesi;
    private Button paylasDugmesi;
    private Button torDugmesi;
    private Button durdurDugmesi;
    private Button kayitliDugmesi;
    private Button tarayiciDugmesi;
    private Button yenionionDugmesi;
    private Button depolamaDugmesi;

    /** Depolama tarayıcısında "yukarı" yığını. */
    private final java.util.ArrayDeque<File> gezinme = new java.util.ArrayDeque<>();

    private SharedPreferences tercihler;
    private final Handler ana = new Handler(Looper.getMainLooper());
    private volatile boolean etkin = false;
    private Thread gunlukIplik;

    // ------------------------------------------------------------ yaşam
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        setContentView(R.layout.activity_main);
        tercihler = getSharedPreferences("ayarlar", MODE_PRIVATE);

        adKutusu = findViewById(R.id.ad);
        kodKutusu = findViewById(R.id.kod);
        portKutusu = findViewById(R.id.port);
        turSecici = findViewById(R.id.tur);
        yerelAgKutusu = findViewById(R.id.lan);
        yayinlaDugmesi = findViewById(R.id.yayinla);
        durumYazisi = findViewById(R.id.durum);
        linkYazisi = findViewById(R.id.linkler);
        gunlukYazisi = findViewById(R.id.gunluk);
        kopyalaDugmesi = findViewById(R.id.kopyala);
        paylasDugmesi = findViewById(R.id.paylas);
        torDugmesi = findViewById(R.id.torla);
        durdurDugmesi = findViewById(R.id.durdur);
        kayitliDugmesi = findViewById(R.id.kayitli);
        tarayiciDugmesi = findViewById(R.id.tarayici);
        yenionionDugmesi = findViewById(R.id.yenionion);
        depolamaDugmesi = findViewById(R.id.depolama);

        ArrayList<String> turler = new ArrayList<>();
        turler.add("Otomatik algıla");
        turler.add("HTML sayfası");
        turler.add("Python (Flask / WSGI)");
        turler.add("Python betiği (kendi sunucusu)");
        ArrayAdapter<String> adaptor = new ArrayAdapter<>(this,
                android.R.layout.simple_spinner_dropdown_item, turler);
        turSecici.setAdapter(adaptor);

        String surum = "";
        try {
            surum = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable yoksay) {
            // sürüm okunamadı
        }
        ((TextView) findViewById(R.id.surum)).setText("v" + surum);

        yukle();
        dinleyiciler();
        bildirimIzniIste();

        kodKutusu.addTextChangedListener(new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                // otomatik tür seçimi yalnız kullanıcı "Otomatik"te bıraktıysa bilgilendirir
            }
        });
        guncelle();
        pythonIsit();
    }

    /** Python çalışma zamanını arka planda hazırlar (ilk yayın gecikmesin). */
    private void pythonIsit() {
        new Thread(() -> {
            try {
                Sunucu.hazirla(getApplicationContext());
            } catch (Throwable e) {
                final String hata = "Python başlatılamadı: " + e.getMessage();
                ana.post(() -> {
                    if (Durum.hata == null || Durum.hata.isEmpty()) {
                        Durum.hata = hata;
                        guncelle();
                    }
                });
            }
        }, "python-isit").start();
    }

    @Override
    protected void onResume() {
        super.onResume();
        Durum.ekle(this);
        etkin = true;
        guncelle();
        gunlukBaslat();
    }

    @Override
    protected void onPause() {
        etkin = false;
        Durum.cikar(this);
        if (gunlukIplik != null) {
            gunlukIplik.interrupt();
            gunlukIplik = null;
        }
        super.onPause();
    }

    @Override
    public void degisti() {
        ana.post(this::guncelle);
    }

    // ------------------------------------------------------------ tercihler
    private void yukle() {
        kodKutusu.setText(tercihler.getString("kod", ORNEK_HTML));
        adKutusu.setText(tercihler.getString("ad", ""));
        portKutusu.setText(String.valueOf(tercihler.getInt("port", 8080)));
        turSecici.setSelection(tercihler.getInt("tur", 0));
        yerelAgKutusu.setChecked(tercihler.getBoolean("lan", true));
    }

    private void kaydet() {
        tercihler.edit()
                .putString("kod", kodKutusu.getText().toString())
                .putString("ad", adKutusu.getText().toString())
                .putInt("port", portOku())
                .putInt("tur", turSecici.getSelectedItemPosition())
                .putBoolean("lan", yerelAgKutusu.isChecked())
                .apply();
    }

    private int portOku() {
        try {
            int p = Integer.parseInt(portKutusu.getText().toString().trim());
            return (p >= 1024 && p <= 65535) ? p : 8080;
        } catch (Throwable e) {
            return 8080;
        }
    }

    private String turOku() {
        switch (turSecici.getSelectedItemPosition()) {
            case 1:
                return "html";
            case 2:
                return "python";
            case 3:
                return "betik";
            default:
                return "oto";
        }
    }

    // ------------------------------------------------------------ düğmeler
    private void dinleyiciler() {
        yayinlaDugmesi.setOnClickListener(v -> yayinlaSor());
        durdurDugmesi.setOnClickListener(v -> {
            YayinServisi.durdur(this);
            Durum.sifirla();
            guncelle();
        });
        kopyalaDugmesi.setOnClickListener(v -> {
            String adres = seciliAdres();
            if (adres.isEmpty()) {
                return;
            }
            ClipboardManager pano = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            pano.setPrimaryClip(ClipData.newPlainText("obrix-yayin", adres));
            Toast.makeText(this, "Kopyalandı: " + adres, Toast.LENGTH_SHORT).show();
        });
        paylasDugmesi.setOnClickListener(v -> {
            String adres = seciliAdres();
            if (adres.isEmpty()) {
                return;
            }
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("text/plain");
            i.putExtra(Intent.EXTRA_TEXT, adres);
            startActivity(Intent.createChooser(i, "Bağlantıyı paylaş"));
        });
        torDugmesi.setOnClickListener(v -> {
            if (!Durum.sunucuCalisiyor || Durum.port == 0) {
                Toast.makeText(this, "Önce siteyi yayınla", Toast.LENGTH_SHORT).show();
                return;
            }
            if (!Durum.onion.isEmpty() || Durum.torIstendi) {
                Toast.makeText(this, "Tor zaten açık: " + Durum.onion, Toast.LENGTH_SHORT).show();
                return;
            }
            new AlertDialog.Builder(this)
                    .setTitle("Tor'da açılsın mı?")
                    .setMessage("Site bir .onion adresinden de yayınlanacak. İlk açılışta Tor ağına "
                            + "bağlanmak 10–60 saniye sürebilir. Adresi bilen herkes siteyi açabilir.")
                    .setPositiveButton("Tor'da aç", (d, w) -> toruAc())
                    .setNegativeButton("Vazgeç", null)
                    .show();
        });
        findViewById(R.id.dosya).setOnClickListener(v -> dosyaSec());
        kayitliDugmesi.setOnClickListener(v -> kayitliGoster());
        tarayiciDugmesi.setOnClickListener(v -> tarayicidaAc());
        yenionionDugmesi.setOnClickListener(v -> yeniOnionSor());
        depolamaDugmesi.setOnClickListener(v -> depolamaGoster());
        findViewById(R.id.ornek).setOnClickListener(v -> {
            String mevcut = kodKutusu.getText().toString().trim();
            String[] secenekler = {"HTML örneği", "Python örneği (Flask)",
                    "Python betiği (kendi sunucusu)"};
            new AlertDialog.Builder(this)
                    .setTitle("Örnek yükle")
                    .setItems(secenekler, (d, i) -> {
                        if (i == 0) {
                            kodKutusu.setText(ORNEK_HTML);
                            turSecici.setSelection(1);
                        } else if (i == 1) {
                            kodKutusu.setText(ORNEK_PYTHON);
                            turSecici.setSelection(2);
                        } else {
                            kodKutusu.setText(ORNEK_BETIK);
                            turSecici.setSelection(3);
                        }
                        kaydet();
                    })
                    .show();
            if (mevcut.isEmpty()) {
                // kullanıcı zaten seçim yapacak
            }
        });
        findViewById(R.id.temizle).setOnClickListener(v -> {
            kodKutusu.setText("");
            kaydet();
        });
    }

    private String seciliAdres() {
        if (!Durum.onion.isEmpty()) {
            return Durum.onionAdres();
        }
        return Durum.yerelAdres();
    }

    // ------------------------------------------------------------ yayınla
    private void yayinlaSor() {
        String kod = kodKutusu.getText().toString();
        if (kod.trim().isEmpty()) {
            Toast.makeText(this, "Önce bir kod yaz ya da dosya seç", Toast.LENGTH_SHORT).show();
            return;
        }
        kaydet();
        // v2: yayınlanan kodu kütüphaneye kaydet
        Kayitlar.kaydet(this, adKutusu.getText().toString().trim(),
                "python".equals(turOku()) || ("oto".equals(turOku()) && pythonGorunuyorMu(kodKutusu.getText().toString()))
                        ? "python" : "html",
                kodKutusu.getText().toString());
        String tur = turOku();
        boolean pythonMu = "python".equals(tur) || ("oto".equals(tur) && kod.contains("import "));
        if ("oto".equals(tur)) {
            pythonMu = pythonGorunuyorMu(kod);
        }
        String mesaj = "Site cihazında yayınlanacak.\n\n"
                + "• " + (pythonMu ? "Python uygulaması" : "Statik HTML sayfası") + " olarak servis edilecek\n"
                + "• Yerel ağ: " + (yerelAgKutusu.isChecked() ? "açık (aynı Wi-Fi'daki cihazlar görebilir)" : "kapalı")
                + "\n\nTor ağında da yayınlansın mı? (.onion adresi verilir, adresi bilen herkes açar)";
        new AlertDialog.Builder(this)
                .setTitle("Yayınla")
                .setMessage(mesaj)
                .setPositiveButton("Tor'da aç", (d, w) -> baslat(true))
                .setNeutralButton("Yalnız yerel", (d, w) -> baslat(false))
                .setNegativeButton("Vazgeç", null)
                .show();
    }

    private boolean pythonGorunuyorMu(String kod) {
        String k = kod.trim();
        if (k.startsWith("<")) {
            return false;
        }
        return k.contains("def ") || k.contains("import ") || k.startsWith("#!")
                || k.contains("app = ");
    }

    private void baslat(boolean torIstendi) {
        String klasor;
        try {
            klasor = siteyiYaz(turOku(), kodKutusu.getText().toString());
        } catch (Exception e) {
            Toast.makeText(this, "Kod yazılamadı: " + e.getMessage(), Toast.LENGTH_LONG).show();
            return;
        }
        Durum.sifirla();
        Durum.torIstendi = torIstendi;
        Durum.siteAdi = adKutusu.getText().toString();
        if (torIstendi) {
            Durum.torDurumu = "sırada…";
        }
        guncelle();
        YayinServisi.baslat(this, klasor, turOku(), portOku(),
                yerelAgKutusu.isChecked(), torIstendi);
        if (torIstendi && !TorYonetici.kullanilabilir(this)) {
            Toast.makeText(this, "Bu sürümde Tor ikilisi yok; yalnız yerel yayın yapılır.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void toruAc() {
        Intent i = new Intent(this, YayinServisi.class)
                .setAction(YayinServisi.EYLEM_BASLAT)
                .putExtra(YayinServisi.EK_KLASOR, sonKlasor())
                .putExtra(YayinServisi.EK_TUR, turOku())
                .putExtra(YayinServisi.EK_PORT, Durum.port)
                .putExtra(YayinServisi.EK_LAN, yerelAgKutusu.isChecked())
                .putExtra(YayinServisi.EK_TOR, true);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
        Toast.makeText(this, "Tor başlatılıyor…", Toast.LENGTH_SHORT).show();
    }

    private String sonKlasor() {
        return new File(getFilesDir(), "site").getAbsolutePath();
    }

    /** Kullanıcının kodunu site klasörüne yazar ve klasör yolunu döndürür. */
    private String siteyiYaz(String tur, String kod) throws Exception {
        String ad = adKutusu.getText().toString().trim();
        if (ad.isEmpty()) {
            ad = "site";
        }
        ad = ad.toLowerCase().replaceAll("[^a-z0-9._-]+", "-");
        if (ad.length() > 40) {
            ad = ad.substring(0, 40);
        }
        File klasor = new File(getFilesDir(), "site");
        if (!klasor.exists() && !klasor.mkdirs()) {
            throw new java.io.IOException("klasör oluşturulamadı");
        }
        // eski kalıntıları temizle
        File[] eski = klasor.listFiles();
        if (eski != null) {
            for (File f : eski) {
                //noinspection ResultOfMethodCallIgnored
                f.delete();
            }
        }
        boolean pythonMu = "python".equals(tur) || "betik".equals(tur)
                || ("oto".equals(tur) && pythonGorunuyorMu(kod));
        File hedef = new File(klasor, pythonMu ? "app.py" : "index.html");
        try (FileOutputStream f = new FileOutputStream(hedef)) {
            f.write(kod.getBytes(StandardCharsets.UTF_8));
        }
        return klasor.getAbsolutePath();
    }

    // ------------------------------------------------------------ dosya seç
    private void dosyaSec() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("*/*");
        try {
            startActivityForResult(i, DOSYA_ISTEGI);
        } catch (Throwable e) {
            Toast.makeText(this, "Dosya seçici yok: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onActivityResult(int istek, int sonuc, Intent veri) {
        super.onActivityResult(istek, sonuc, veri);
        if (istek != DOSYA_ISTEGI || sonuc != RESULT_OK || veri == null || veri.getData() == null) {
            return;
        }
        Uri uri = veri.getData();
        try (InputStream giris = getContentResolver().openInputStream(uri)) {
            ByteArrayOutputStream cikti = new ByteArrayOutputStream();
            byte[] tampon = new byte[8192];
            int n;
            int toplam = 0;
            while ((n = giris.read(tampon)) > 0) {
                toplam += n;
                if (toplam > 2 * 1024 * 1024) {
                    throw new java.io.IOException("Dosya 2 MB'tan büyük");
                }
                cikti.write(tampon, 0, n);
            }
            String metin = new String(cikti.toByteArray(), StandardCharsets.UTF_8);
            kodKutusu.setText(metin);
            String ad = uri.getLastPathSegment();
            if (ad != null) {
                String kucuk = ad.toLowerCase();
                if (kucuk.endsWith(".py")) {
                    turSecici.setSelection(2);
                } else if (kucuk.endsWith(".html") || kucuk.endsWith(".htm")) {
                    turSecici.setSelection(1);
                }
                if (adKutusu.getText().toString().trim().isEmpty()) {
                    adKutusu.setText(ad.replaceAll("\\.[^.]+$", ""));
                }
            }
            kaydet();
            Toast.makeText(this, "Dosya yüklendi (" + (toplam / 1024) + " KB)", Toast.LENGTH_SHORT).show();
        } catch (Exception e) {
            Toast.makeText(this, "Dosya okunamadı: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------ v2: kayıtlı kodlar
    private void kayitliGoster() {
        final java.util.List<Kayitlar.Kayit> liste = Kayitlar.hepsi(this);
        if (liste.isEmpty()) {
            Toast.makeText(this, "Henüz kayıt yok. Yayınladığın her kod otomatik kaydedilir.",
                    Toast.LENGTH_LONG).show();
            return;
        }
        final String[] adlar = new String[liste.size()];
        for (int i = 0; i < liste.size(); i++) {
            Kayitlar.Kayit k = liste.get(i);
            adlar[i] = k.ad + "  ·  " + ("python".equals(k.tur) ? "Python" : "HTML")
                    + "  ·  " + k.kod.length() + " karakter";
        }
        new AlertDialog.Builder(this)
                .setTitle("Kayıtlı kodlar")
                .setItems(adlar, (d, i) -> {
                    Kayitlar.Kayit k = liste.get(i);
                    kodKutusu.setText(k.kod);
                    adKutusu.setText(k.ad);
                    turSecici.setSelection("python".equals(k.tur) ? 2 : "html".equals(k.tur) ? 1 : 0);
                    kaydet();
                })
                .setNeutralButton("Tümünü sil", (d, w) -> new AlertDialog.Builder(this)
                        .setMessage("Bütün kayıtlı kodlar silinsin mi?")
                        .setPositiveButton("Sil", (d2, w2) -> {
                            Kayitlar.temizle(this);
                            Toast.makeText(this, "Kayıtlar silindi", Toast.LENGTH_SHORT).show();
                        })
                        .setNegativeButton("Vazgeç", null)
                        .show())
                .setNegativeButton("Kapat", null)
                .show();
    }

    // ------------------------------------------------------------ v2: tarayıcıda aç
    private void tarayicidaAc() {
        String adres = Durum.yerelAdres();
        if (adres.isEmpty()) {
            Toast.makeText(this, "Önce siteyi yayınla", Toast.LENGTH_SHORT).show();
            return;
        }
        try {
            startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(adres)));
        } catch (Throwable e) {
            Toast.makeText(this, "Tarayıcı açılamadı: " + e.getMessage(), Toast.LENGTH_LONG).show();
        }
    }

    // ------------------------------------------------------------ v2: yeni onion
    private void yeniOnionSor() {
        if (Durum.port <= 0) {
            Toast.makeText(this, "Önce siteyi yayınla", Toast.LENGTH_SHORT).show();
            return;
        }
        new AlertDialog.Builder(this)
                .setTitle("Yeni onion adresi")
                .setMessage("Mevcut .onion kimliği silinip sıfırdan üretilecek. "
                        + "Eski adres artık çalışmaz, yeni adres 10–60 saniye içinde gelir.\n\n"
                        + (Durum.onion.isEmpty() ? "Şu an onion açık değil."
                        : "Şu anki adres: " + Durum.onion))
                .setPositiveButton("Yenile", (d, w) -> {
                    YayinServisi.onionYenile(this);
                    Toast.makeText(this, "Yeni kimlik üretiliyor…", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Vazgeç", null)
                .show();
    }

    // ------------------------------------------------------------ v2.2: depolama
    private void depolamaGoster() {
        gezinme.clear();
        depolamaAc(getFilesDir());
    }

    private void depolamaAc(final File dizin) {
        final java.util.List<File> icerik = Depolama.icerik(dizin);
        final String[] satirlar = new String[icerik.size()];
        for (int i = 0; i < icerik.size(); i++) {
            File f = icerik.get(i);
            satirlar[i] = Depolama.etiket(f) + "   ·   " + Depolama.boyut(Depolama.toplam(f));
        }

        StringBuilder baslik = new StringBuilder("Depolama · ")
                .append(Depolama.boyut(Depolama.toplam(getFilesDir()) + Depolama.toplam(getCacheDir())));
        String onion = TorYonetici.onionOku(this);
        if (!onion.isEmpty()) {
            baslik.append("\nonion: ").append(onion);
        }
        baslik.append("\n").append(kisaYol(dizin));

        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(baslik.toString())
                .setNegativeButton("Kapat", null);

        if (satirlar.length == 0) {
            b.setMessage("Bu klasör boş.");
        } else {
            b.setItems(satirlar, (d, i) -> {
                File secilen = icerik.get(i);
                if (secilen.isDirectory()) {
                    gezinme.push(dizin);
                    depolamaAc(secilen);
                } else {
                    dosyaSor(secilen, dizin);
                }
            });
        }
        if (!gezinme.isEmpty()) {
            b.setPositiveButton("↑ Yukarı", (d, w) -> depolamaAc(gezinme.pop()));
        }
        b.setNeutralButton("Önbelleği boşalt", (d, w) -> {
            long silinen = Depolama.bosalt(getCacheDir());
            Toast.makeText(this, "Önbellek boşaltıldı: " + Depolama.boyut(silinen),
                    Toast.LENGTH_SHORT).show();
            depolamaAc(dizin);
        });
        b.show();
    }

    private void dosyaSor(final File dosya, final File dizin) {
        final boolean metin = Depolama.metinMi(dosya);
        String bilgi = "Yol: " + kisaYol(dosya) + "\n"
                + "Boyut: " + Depolama.boyut(Depolama.toplam(dosya))
                + (dosya.isFile() ? "\nDeğişti: " + new java.text.SimpleDateFormat(
                "dd.MM.yyyy HH:mm", java.util.Locale.getDefault())
                .format(new java.util.Date(dosya.lastModified())) : "");
        if (!metin && dosya.isFile()) {
            bilgi += "\n\nBu dosya metin olarak açılamıyor"
                    + (dosya.length() > Depolama.METIN_SINIR ? " (1 MB'tan büyük)." : " (ikili dosya).");
        }
        if (dosya.getName().endsWith(".onion") || dosya.getName().equals("hostname")) {
            bilgi += "\n\nBu dosya .onion kimliğinin adresidir; silinirse adres değişir.";
        }
        AlertDialog.Builder b = new AlertDialog.Builder(this)
                .setTitle(dosya.getName() + "  ·  " + Depolama.boyut(dosya.length()))
                .setMessage(bilgi)
                .setPositiveButton("Sil", (d, w) -> silSor(dosya, dizin))
                .setNegativeButton("Kapat", null);

        final boolean siteKodu = metin && dosya.getAbsolutePath()
                .startsWith(Depolama.siteDizini(this).getAbsolutePath());
        if (siteKodu) {
            // site kodu: burada düzenle ya da ana ekrandaki büyük editöre al
            b.setNeutralButton("Düzenle", (d, w) -> dosyaDuzenle(dosya, dizin));
            b.setItems(new String[]{"Önizle", "Düzenle", "Ana koda yükle", "Sil"},
                    (d, i) -> {
                        if (i == 0) {
                            onizle(dosya, dizin);
                        } else if (i == 1) {
                            dosyaDuzenle(dosya, dizin);
                        } else if (i == 2) {
                            kodaYukle(dosya);
                        } else {
                            silSor(dosya, dizin);
                        }
                    });
        } else if (metin) {
            b.setNeutralButton("Düzenle", (d, w) -> dosyaDuzenle(dosya, dizin));
            b.setItems(new String[]{"Önizle", "Düzenle", "Sil"},
                    (d, i) -> {
                        if (i == 0) {
                            onizle(dosya, dizin);
                        } else if (i == 1) {
                            dosyaDuzenle(dosya, dizin);
                        } else {
                            silSor(dosya, dizin);
                        }
                    });
        }
        b.show();
    }

    private void silSor(final File dosya, final File dizin) {
        new AlertDialog.Builder(this)
                .setTitle("Silinsin mi?")
                .setMessage(dosya.getName() + " kalıcı olarak silinecek. Geri alınamaz.")
                .setPositiveButton("Evet, sil", (d2, w2) -> {
                    long boy = Depolama.sil(dosya);
                    Toast.makeText(this, "Silindi: " + Depolama.boyut(boy),
                            Toast.LENGTH_SHORT).show();
                    depolamaAc(dizin);
                })
                .setNegativeButton("Vazgeç", null)
                .show();
    }

    /** Salt okunur önizleme (düzenlemeden bakmak için). */
    private void onizle(final File dosya, final File dizin) {
        String metin = Depolama.oku(dosya);
        if (metin == null) {
            Toast.makeText(this, "Okunamadı", Toast.LENGTH_SHORT).show();
            return;
        }
        android.widget.TextView tv = new android.widget.TextView(this);
        tv.setText(metin);
        tv.setTypeface(android.graphics.Typeface.MONOSPACE);
        tv.setTextSize(12f);
        tv.setTextIsSelectable(true);
        tv.setPadding(28, 20, 28, 20);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(tv);
        String baslik = dosya.getName() + "  ·  " + Depolama.boyut(dosya.length())
                + "  ·  " + metin.split("\n", -1).length + " satır";
        new AlertDialog.Builder(this)
                .setTitle(baslik)
                .setView(sv)
                .setPositiveButton("Kapat", null)
                .setNeutralButton("Düzenle", (d, w) -> dosyaDuzenle(dosya, dizin))
                .show();
    }

    /** Dosya içeriğini ana ekrandaki büyük editöre alır. */
    private void kodaYukle(File dosya) {
        String metin = Depolama.oku(dosya);
        if (metin == null) {
            Toast.makeText(this, "Okunamadı", Toast.LENGTH_SHORT).show();
            return;
        }
        kodKutusu.setText(metin);
        if (dosya.getName().endsWith(".py")) {
            turSecici.setSelection(0);   // otomatik: betik mi WSGI mi kendisi anlar
        } else {
            turSecici.setSelection(1);
        }
        kaydet();
        Toast.makeText(this, "Kod yüklendi — Yayınla ile yeniden başlatabilirsin",
                Toast.LENGTH_LONG).show();
    }

    // ------------------------------------------------------------ v2.3: dosya düzenleyici
    private void dosyaDuzenle(final File dosya, final File dizin) {
        final String icerik = Depolama.oku(dosya);
        if (icerik == null) {
            Toast.makeText(this, "Dosya okunamadı", Toast.LENGTH_LONG).show();
            return;
        }
        final EditText editor = new EditText(this);
        editor.setText(icerik);
        editor.setSelection(0);
        editor.setGravity(android.view.Gravity.TOP | android.view.Gravity.START);
        editor.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        editor.setTypeface(android.graphics.Typeface.MONOSPACE);
        editor.setTextSize(13f);
        editor.setPadding(28, 20, 28, 20);
        editor.setMinLines(8);
        editor.setHorizontallyScrolling(true);

        android.widget.ScrollView kaydirici = new android.widget.ScrollView(this);
        kaydirici.addView(editor, new android.widget.FrameLayout.LayoutParams(
                android.widget.FrameLayout.LayoutParams.MATCH_PARENT,
                android.widget.FrameLayout.LayoutParams.WRAP_CONTENT));

        String baslik = dosya.getName() + "  ·  " + Depolama.boyut(dosya.length());
        new AlertDialog.Builder(this)
                .setTitle(baslik)
                .setView(kaydirici)
                .setPositiveButton("Kaydet", (d, w) -> kaydet(dosya, editor.getText().toString(), dizin))
                .setNeutralButton("Kopyala", (d, w) -> {
                    ClipboardManager pano =
                            (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    pano.setPrimaryClip(ClipData.newPlainText(dosya.getName(), icerik));
                    Toast.makeText(this, "İçerik kopyalandı", Toast.LENGTH_SHORT).show();
                })
                .setNegativeButton("Vazgeç", null)
                .show();
    }

    private void kaydet(final File dosya, String yeni, final File dizin) {
        final String eski = Depolama.oku(dosya);
        if (eski != null && eski.equals(yeni)) {
            Toast.makeText(this, "Değişiklik yok", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!Depolama.yaz(dosya, yeni)) {
            Toast.makeText(this, "Yazılamadı (izin yok mu?)", Toast.LENGTH_LONG).show();
            return;
        }
        String ad = dosya.getName();
        boolean siteDosyasi = dosya.getAbsolutePath()
                .startsWith(Depolama.siteDizini(this).getAbsolutePath());
        boolean yayinda = Durum.sunucuCalisiyor;
        Toast.makeText(this, "Kaydedildi: " + Depolama.boyut((long) yeni.length()),
                Toast.LENGTH_SHORT).show();

        if (ad.equals("hostname")) {
            Toast.makeText(this, "Dikkat: hostname elle değiştirildi — geçersiz olabilir",
                    Toast.LENGTH_LONG).show();
        } else if (siteDosyasi && yayinda) {
            final String[] secenek = {"Yeniden başlat", "Olduğu gibi bırak"};
            new AlertDialog.Builder(this)
                    .setTitle("Yayın sürüyor")
                    .setMessage("Site kodu değişti. Değişikliğin geçerli olması için yayını "
                            + "yeniden başlatmak gerekir (betikler için şart, HTML için dosya "
                            + "yenilenince yeter).")
                    .setPositiveButton(secenek[0], (d, w) -> {
                        YayinServisi.baslat(this, Depolama.siteDizini(this).getAbsolutePath(),
                                turOku(), portOku(), yerelAgKutusu.isChecked(), Durum.torIstendi);
                        Toast.makeText(this, "Yeniden başlatılıyor…", Toast.LENGTH_SHORT).show();
                    })
                    .setNegativeButton(secenek[1], null)
                    .show();
        }
        if (dizin != null) {
            depolamaAc(dizin);
        }
    }

    /** Uzun yolları "…/site/app.py" gibi kısaltır. */
    private String kisaYol(File f) {
        String kok = getFilesDir().getAbsolutePath();
        String yol = f.getAbsolutePath();
        if (yol.startsWith(kok)) {
            yol = "…" + yol.substring(kok.length());
        }
        return yol;
    }

    // ------------------------------------------------------------ arayüz
    private void guncelle() {
        boolean calisiyor = Durum.sunucuCalisiyor;
        StringBuilder d = new StringBuilder();
        if (Durum.hata != null && !Durum.hata.isEmpty()) {
            d.append("Hata: ").append(Durum.hata);
        } else if (calisiyor) {
            d.append("Yayında · ").append("html".equals(Durum.tur) ? "HTML" : "Python")
                    .append(" · port ").append(Durum.port);
            if (Durum.torIstendi) {
                if (!Durum.onion.isEmpty()) {
                    d.append("\nTor: açık");
                } else {
                    d.append("\nTor: ").append(Durum.torDurumu.isEmpty() ? "başlıyor…" : Durum.torDurumu);
                }
            }
        } else {
            d.append("Sunucu kapalı");
        }
        durumYazisi.setText(d.toString());

        StringBuilder l = new StringBuilder();
        if (calisiyor) {
            l.append("Yerel:  ").append(Durum.yerelAdres()).append('\n');
            if (Durum.yerelAg) {
                String ip = YerelAg.ipv4(this);
                if (!ip.isEmpty()) {
                    l.append("Ağ:     http://").append(ip).append(':').append(Durum.port).append('\n');
                }
            }
            if (!Durum.onion.isEmpty()) {
                l.append("Onion:  ").append(Durum.onionAdres()).append('\n');
            }
        }
        String metin = l.toString().trim();
        linkYazisi.setText(metin);
        linkYazisi.setVisibility(metin.isEmpty() ? View.GONE : View.VISIBLE);

        kopyalaDugmesi.setEnabled(calisiyor);
        paylasDugmesi.setEnabled(calisiyor);
        durdurDugmesi.setEnabled(calisiyor);
        tarayiciDugmesi.setEnabled(calisiyor);
        yenionionDugmesi.setEnabled(calisiyor);
        torDugmesi.setEnabled(calisiyor && Durum.onion.isEmpty() && !Durum.torIstendi);
        yayinlaDugmesi.setText(calisiyor ? "Yeniden yayınla ▶" : "Yayınla ▶");
    }

    private void gunlukBaslat() {
        if (gunlukIplik != null) {
            return;
        }
        gunlukIplik = new Thread(() -> {
            while (etkin) {
                try {
                    Thread.sleep(2000);
                } catch (InterruptedException e) {
                    return;
                }
                if (!Durum.sunucuCalisiyor) {
                    continue;
                }
                String ham;
                try {
                    ham = Sunucu.gunluk(12);
                } catch (Throwable e) {
                    continue;
                }
                StringBuilder s = new StringBuilder();
                try {
                    JSONArray dizi = new JSONArray(ham);
                    for (int i = Math.max(0, dizi.length() - 8); i < dizi.length(); i++) {
                        s.append(dizi.optString(i)).append('\n');
                    }
                } catch (Throwable yoksay) {
                    // log yok
                }
                final String son = s.toString();
                ana.post(() -> gunlukYazisi.setText(son));
            }
        }, "gunluk");
        gunlukIplik.setDaemon(true);
        gunlukIplik.start();
    }

    // ------------------------------------------------------------ bildirim izni
    private void bildirimIzniIste() {
        if (Build.VERSION.SDK_INT < 33) {
            return;
        }
        if (checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 7);
        }
    }

    // ------------------------------------------------------------ örnekler
    private static final String ORNEK_HTML =
            "<!doctype html>\n<html lang=\"tr\">\n<head>\n<meta charset=\"utf-8\">\n"
                    + "<meta name=\"viewport\" content=\"width=device-width,initial-scale=1\">\n"
                    + "<title>Merhaba</title>\n</head>\n<body style=\"background:#0e1116;color:#d7dee7;"
                    + "font:16px system-ui;display:grid;place-items:center;height:100vh;margin:0\">\n"
                    + "  <main style=\"text-align:center\">\n"
                    + "    <h1>Merhaba 👋</h1>\n"
                    + "    <p>Bu sayfa telefonun içinde çalışıyor.</p>\n"
                    + "    <p id=\"saat\"></p>\n"
                    + "  </main>\n  <script>\n"
                    + "    document.getElementById('saat').textContent = new Date().toLocaleString('tr-TR');\n"
                    + "  </script>\n</body>\n</html>\n";

    private static final String ORNEK_PYTHON =
            "from flask import Flask\n\napp = Flask(__name__)\n\n"
                    + "@app.route(\"/\")\ndef ana():\n"
                    + "    return \"\"\"<html><body style='background:#0e1116;color:#d7dee7;\n"
                    + "    font:16px system-ui;padding:2rem'>\n"
                    + "    <h1>Python çalışıyor</h1>\n"
                    + "    <p>Bu bir Flask uygulaması.</p>\n"
                    + "    <p><a style='color:#58a6ff' href='/api'>/api</a></p></body></html>\"\"\"\n\n"
                    + "@app.route(\"/api\")\ndef api():\n    return {\"durum\": \"tamam\"}\n";

    private static final String ORNEK_BETIK =
            "# Kendi sunucusunu açan betik örneği.\n"
                    + "# Uygulama PORT/HOST ortam değişkenlerini verir, sen bunları oku.\n"
                    + "import os\nfrom http.server import BaseHTTPRequestHandler, ThreadingHTTPServer\n\n"
                    + "PORT = int(os.environ.get(\"PORT\", \"8080\"))\n"
                    + "HOST = os.environ.get(\"HOST\", \"0.0.0.0\")\n\n"
                    + "SAYFA = \"\"\"<!doctype html><html lang='tr'><head><meta charset='utf-8'>\n"
                    + "<meta name='viewport' content='width=device-width,initial-scale=1'>\n"
                    + "<title>Betik</title></head>\n"
                    + "<body style='background:#0e1116;color:#d7dee7;font:16px system-ui;padding:2rem'>\n"
                    + "<h1>Kendi sunucum</h1><p>Bu sayfa betiğin içinden geliyor.</p></body></html>\"\"\"\n\n"
                    + "class Isleyici(BaseHTTPRequestHandler):\n"
                    + "    def do_GET(self):\n"
                    + "        govde = SAYFA.encode()\n"
                    + "        self.send_response(200)\n"
                    + "        self.send_header(\"Content-Type\", \"text/html; charset=utf-8\")\n"
                    + "        self.send_header(\"Content-Length\", str(len(govde)))\n"
                    + "        self.end_headers()\n"
                    + "        self.wfile.write(govde)\n\n"
                    + "def main():\n"
                    + "    print(f\"sunucu http://{HOST}:{PORT}\")\n"
                    + "    ThreadingHTTPServer((HOST, PORT), Isleyici).serve_forever()\n\n"
                    + "if __name__ == \"__main__\":\n    main()\n";
}

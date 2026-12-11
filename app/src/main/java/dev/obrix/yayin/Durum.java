package dev.obrix.yayin;

import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Uygulama genelinde paylaşılan yayın durumu.
 * Servis yazar, arayüz okur.
 */
public final class Durum {

    public interface Dinleyici {
        void degisti();
    }

    public static volatile boolean sunucuCalisiyor = false;
    public static volatile String tur = "";
    public static volatile int port = 0;
    public static volatile boolean yerelAg = false;
    public static volatile String siteAdi = "";

    public static volatile boolean torIstendi = false;
    public static volatile String torDurumu = "";      // "başlıyor %45", "hazır", "hata: ..."
    public static volatile String onion = "";

    public static volatile String hata = "";
    public static volatile String gunluk = "";

    private static final CopyOnWriteArrayList<Dinleyici> dinleyiciler = new CopyOnWriteArrayList<>();

    private Durum() {
    }

    public static void ekle(Dinleyici d) {
        if (d != null && !dinleyiciler.contains(d)) {
            dinleyiciler.add(d);
        }
    }

    public static void cikar(Dinleyici d) {
        dinleyiciler.remove(d);
    }

    public static void degisti() {
        for (Dinleyici d : dinleyiciler) {
            try {
                d.degisti();
            } catch (Throwable yoksay) {
                // arayüz tarafındaki hata servisi durdurmasın
            }
        }
    }

    public static void sifirla() {
        sunucuCalisiyor = false;
        tur = "";
        port = 0;
        torIstendi = false;
        torDurumu = "";
        onion = "";
        hata = "";
        degisti();
    }

    public static String yerelAdres() {
        return port > 0 ? "http://127.0.0.1:" + port : "";
    }

    public static String onionAdres() {
        return (onion != null && onion.length() > 0) ? "http://" + onion : "";
    }
}

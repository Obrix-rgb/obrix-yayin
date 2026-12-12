package dev.obrix.yayin;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Cihazda tutulan dosyalar: listeleme, boyut hesaplama, silme. */
public final class Depolama {

    private Depolama() {
    }

    /** İnsan okunur boyut (1,2 MB gibi). */
    public static String boyut(long bayt) {
        if (bayt < 1024) {
            return bayt + " B";
        }
        double b = bayt / 1024.0;
        if (b < 1024) {
            return String.format(java.util.Locale.US, "%.1f KB", b);
        }
        b /= 1024.0;
        if (b < 1024) {
            return String.format(java.util.Locale.US, "%.1f MB", b);
        }
        return String.format(java.util.Locale.US, "%.2f GB", b / 1024.0);
    }

    /** Bir dosya/dizinin toplam boyutu. */
    public static long toplam(File f) {
        if (f == null || !f.exists()) {
            return 0;
        }
        if (f.isFile()) {
            return f.length();
        }
        long toplam = 0;
        File[] alt = f.listFiles();
        if (alt != null) {
            for (File a : alt) {
                toplam += toplam(a);
            }
        }
        return toplam;
    }

    /** Dizindeki girdiler: önce klasörler, sonra dosyalar; ada göre. */
    public static List<File> icerik(File dizin) {
        List<File> liste = new ArrayList<>();
        File[] alt = dizin == null ? null : dizin.listFiles();
        if (alt == null) {
            return liste;
        }
        Collections.addAll(liste, alt);
        liste.sort((a, b) -> {
            if (a.isDirectory() != b.isDirectory()) {
                return a.isDirectory() ? -1 : 1;
            }
            return a.getName().compareToIgnoreCase(b.getName());
        });
        return liste;
    }

    /** Kök klasörler: uygulama verileri + önbellek. */
    public static List<File> kokler(Context c) {
        List<File> liste = new ArrayList<>();
        liste.add(c.getFilesDir());
        File onbellek = c.getCacheDir();
        if (onbellek != null) {
            liste.add(onbellek);
        }
        return liste;
    }

    /** Site klasörü (kullanıcı kodunun yazıldığı yer). */
    public static File siteDizini(Context c) {
        return new File(c.getFilesDir(), "site");
    }

    /** Tor veri klasörü (gizli servis kimliği dâhil). */
    public static File torDizini(Context c) {
        return new File(c.getFilesDir(), "tor");
    }

    /**
     * Türkçe karakterleri bozmadan kısa etiket üretir.
     */
    public static String etiket(File f) {
        String ad = f.getName();
        if (ad.isEmpty()) {
            return f.getAbsolutePath();
        }
        return (f.isDirectory() ? "📁 " : "📄 ") + ad;
    }

    /**
     * Özyinelemeli silme. Dönüş: silinen bayt.
     */
    public static long sil(File f) {
        if (f == null || !f.exists()) {
            return 0;
        }
        long boy = toplam(f);
        if (f.isDirectory()) {
            File[] alt = f.listFiles();
            if (alt != null) {
                for (File a : alt) {
                    sil(a);
                }
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
        return boy;
    }

    /** Dizinin içeriğini siler, dizinin kendisini korur. */
    public static long bosalt(File dizin) {
        long toplam = 0;
        File[] alt = dizin == null ? null : dizin.listFiles();
        if (alt != null) {
            for (File a : alt) {
                toplam += sil(a);
            }
        }
        return toplam;
    }
}

package dev.obrix.yayin;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;

/**
 * Chaquopy köprüsü: Python sunucusunu başlatır/durdurur.
 * Tüm çağrılar arka plan iş parçacığından yapılmalıdır.
 */
public final class Sunucu {

    private static PyObject modul;

    private Sunucu() {
    }

    private static synchronized PyObject modul() {
        if (modul == null) {
            Python py = Python.getInstance();
            modul = py.getModule("yayin_sunucu");
        }
        return modul;
    }

    public static String baslat(String klasor, int port, boolean lan, String tur) {
        return modul().callAttr("baslat", klasor, port, lan, tur).toString();
    }

    public static String durdur() {
        try {
            return modul().callAttr("durdur").toString();
        } catch (Throwable e) {
            return "{\"ok\":false}";
        }
    }

    public static String durum() {
        try {
            return modul().callAttr("durum").toString();
        } catch (Throwable e) {
            return "{}";
        }
    }

    public static String gunluk(int satir) {
        try {
            return modul().callAttr("gunluk", satir).toString();
        } catch (Throwable e) {
            return "[]";
        }
    }

    public static boolean saglik(int port) {
        try {
            return "1".equals(modul().callAttr("saglik", port).toString());
        } catch (Throwable e) {
            return false;
        }
    }

    public static String pythonBilgi() {
        try {
            return modul().callAttr("python_bilgi").toString();
        } catch (Throwable e) {
            return "{}";
        }
    }
}

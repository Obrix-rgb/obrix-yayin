package dev.obrix.yayin;

import android.content.Context;

import com.chaquo.python.PyObject;
import com.chaquo.python.Python;
import com.chaquo.python.android.AndroidPlatform;

/**
 * Chaquopy köprüsü: Python sunucusunu başlatır/durdurur.
 * Tüm çağrılar arka plan iş parçacığından yapılmalıdır.
 */
public final class Sunucu {

    private static PyObject modul;

    private Sunucu() {
    }

    /**
     * Python çalışma zamanını garanti eder. Normalde YayinApp (PyApplication)
     * bunu açılışta yapar; servis uygulamadan bağımsız başlatılsa bile
     * "Cannot use GenericPlatform on Android" hatasına düşmeyelim diye
     * burada da kontrol edilir.
     */
    public static synchronized void hazirla(Context ctx) {
        if (!Python.isStarted()) {
            Python.start(new AndroidPlatform(ctx.getApplicationContext()));
        }
    }

    private static synchronized PyObject modul(Context ctx) {
        hazirla(ctx);
        if (modul == null) {
            modul = Python.getInstance().getModule("yayin_sunucu");
        }
        return modul;
    }

    public static String baslat(Context ctx, String klasor, int port, boolean lan, String tur) {
        return modul(ctx).callAttr("baslat", klasor, port, lan, tur).toString();
    }

    public static String durdur(Context ctx) {
        try {
            if (modul == null && Python.isStarted()) {
                modul = Python.getInstance().getModule("yayin_sunucu");
            }
            if (modul == null) {
                return "{\"ok\":true}";
            }
            return modul.callAttr("durdur").toString();
        } catch (Throwable e) {
            return "{\"ok\":false}";
        }
    }

    public static String durum() {
        try {
            if (modul == null) {
                return "{}";
            }
            return modul.callAttr("durum").toString();
        } catch (Throwable e) {
            return "{}";
        }
    }

    public static String gunluk(int satir) {
        try {
            if (modul == null) {
                return "[]";
            }
            return modul.callAttr("gunluk", satir).toString();
        } catch (Throwable e) {
            return "[]";
        }
    }

    public static boolean saglik(int port) {
        try {
            if (modul == null) {
                return false;
            }
            return "1".equals(modul.callAttr("saglik", port).toString());
        } catch (Throwable e) {
            return false;
        }
    }

    public static String pythonBilgi() {
        try {
            if (modul == null) {
                return "{}";
            }
            return modul.callAttr("python_bilgi").toString();
        } catch (Throwable e) {
            return "{}";
        }
    }
}

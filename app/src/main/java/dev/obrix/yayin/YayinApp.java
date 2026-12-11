package dev.obrix.yayin;

import com.chaquo.python.android.PyApplication;

/**
 * Uygulama girişi.
 *
 * Chaquopy, gömülü CPython'u kullanmadan önce bir "platform" nesnesi ister.
 * PyApplication bunu onCreate içinde kendisi yapar:
 *     Python.start(new AndroidPlatform(this))
 *
 * Bunu yapmazsak her Python çağrısı
 *     "Cannot use GenericPlatform on Android. Call Python.start(...)"
 * hatası verir.
 */
public class YayinApp extends PyApplication {

    @Override
    public void onCreate() {
        super.onCreate();   // Python.start(new AndroidPlatform(this))
    }
}

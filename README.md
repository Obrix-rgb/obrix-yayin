# Obrix Yayın

**Telefonunun içinde web sitesi barındır.** HTML ya da Python (Flask/WSGI) kodu yaz — uygulama
onu cihazında yayınlar, istersen **Tor ağında bir `.onion` adresi** üzerinden internete açar.

Hesap yok, sunucu yok, reklam yok. Kod cihazdan çıkmaz.

```
[ Yayınla ▶ ]  →  "Tor'da aç / Yalnız yerel / Vazgeç"
                →  http://127.0.0.1:8080
                   http://192.168.1.42:8080
                   http://k3j7…x2ad.onion      ← Tor'da aç dediysen
```

| | |
|---|---|
| Paket | `dev.obrix.yayin` |
| Sürüm | **2.3.0** (versionCode 6) |
| APK | ~26 MB, `arm64-v8a` + `armeabi-v7a` |
| minSdk / target | 24 (Android 7) / 34 (Android 14) |
| Python | CPython **3.11** gömülü (Chaquopy 17.2.0) + **Flask** |
| Tor | libtor **0.4.9.18** gömülü (Orbot ikilisi) |
| İmza | `keys/yayin.jks` — alias `yayin`, şifre `yayin2026` |

---

## Ne yapar

1. **Kod gir** — HTML sayfası, Python (Flask / WSGI `application`) ya da **kendi sunucusunu açan Python betiği**
   (`if __name__ == "__main__"`). Kutucuğa yaz, "Dosya seç" ile `.html`/`.py` yükle, ya da "Örnek" ile hazır kod al.
2. **Yayınla ▶** — uygulama **"Tor'da aç / Yalnız yerel / Vazgeç"** diye sorar.
3. Site cihazda açılır:
   - `127.0.0.1:PORT` — yalnız telefonun kendisi
   - `192.168.x.x:PORT` — aynı Wi-Fi'daki herkes ("Yerel ağa da aç" işaretliyse)
   - `xxxx…onion` — Tor'da aç dediysen, adresi bilen herkes
4. **Kopyala / Paylaş / Tarayıcıda aç / Durdur** ve sonradan **Tor'da aç** ya da
   **Yeni onion adresi** (kimliği sıfırlar).
5. Yayınladığın her kod **kayıtlı kodlar** listesine düşer (son 30), tek dokunuşla geri gelir.
6. **Depolama · tutulan dosyalar** ekranı cihazda ne varsa gösterir: site kodun (`site/`), tor kimliği
   ve `.onion` adresi (`tor/hs/`), loglar, önbellek — boyutlarıyla; klasörlere girilir, dosya silinir,
   önbellek tek dokunuşla boşaltılır. Metin dosyaları **önizlenir ve düzenlenir** (uygulama içi
   editör: Kaydet / Kopyala); site kodunu **ana koda yükle** ile büyük editöre alıp yeniden yayınlayabilirsin.

Site **ön plan servisi** olarak çalışır: uygulamayı arka plana atsan, ekranı kapatsan da yayın
sürer. Bildirimden "Durdur" ile kapatılır.

---

## Kurulum

1. `Releases` bölümünden `Obrix-Yayin-<sürüm>.apk` indir.
2. Kur (bilinmeyen kaynak izni gerekir).
3. İlk açılışta bildirim izni iste — yayının arka planda sürmesi için gerekli.

Yalnız **ARM** cihazlar (neredeyse tüm telefonlar). x86 emülatörde Python çalışmaz.

---

## Nasıl çalışıyor

| Bileşen | Görev |
|---|---|
| `MainActivity` | Tek ekran: kod girişi, tür seçimi, Tor sorusu, bağlantılar |
| `YayinServisi` | Ön plan servisi; Python sunucusunu ve tor'u ayakta tutar, bildirimi günceller |
| `Sunucu` | Chaquopy köprüsü (`yayin_sunucu.py`) |
| `TorYonetici` | `libtor.so` sürecini başlatır, kendi `torrc`'sini yazar, onion adresini bekler |
| `Durum` | Servisten arayüze paylaşılan durum (port, onion, hata, log) |
| `Kayitlar` | Kayıtlı kod parçacıkları (SharedPreferences, en fazla 30) |
| `Depolama` | Cihazda tutulan dosyalar: boyut hesabı, listeleme, silme, önbellek boşaltma, **metin okuma/yazma** |
| `YerelAg` | Wi-Fi IPv4 adresi |

### Python tarafı (`yayin_sunucu.py`)

Tek bir modül, yalnız standart kütüphane:

- **statik mod**: klasördeki dosyalar; `index.html` varsayılan, olmayan yol → `index.html`
  (SPA uyumlu), dizin istenirse liste; MIME tablosu; `Cache-Control: no-store`.
- **python modu**: klasördeki `.py` dosyaları sırayla denenir (`app.py` önce). `app`,
  `application`, `asgi_app`, `wsgi_app` nesneleri ya da `create_app()`/`make_app()` fabrikaları
  aranır. Bulunan nesne **WSGI** olarak çağrılır — Flask, Bottle, ham `application(environ,
  start_response)` hepsi aynı yoldan çalışır. Uygulama hata verirse tarayıcıda **tam traceback
  sayfası** gösterilir.
- **betik modu** (2.1): kod kendi HTTP sunucusunu açıyorsa (örn. `http.server`, `socketserver`)
  betik `__main__` olarak çalıştırılır. Uygulama `PORT` / `HOST` / `OBRIX_YAYIN_PORT` ortam
  değişkenlerini verir; betik bu portu yok sayıp kendi portuna bağlanırsa **gerçek port**
  (`socketserver.TCPServer.__init__` sarmalanarak) yakalanır ve bağlantılar o porta kurulur.
  "Durdur" betiğin kendi sunucusunu da kapatır. 25 sn içinde port açılmazsa anlaşılır hata +
  betiğin traceback'i gösterilir.

### Tor

- `libtor.so` APK'nın `nativeLibraryDir`'inden çalıştırılır (Android 10+ W^X kuralı başka
  yeri yürütmeye izin vermez).
- `files/tor/torrc` üretilir: `SocksPort 0`, `ControlPort 0`, `DataDirectory files/tor/data`,
  `HiddenServiceDir files/tor/hs`, `HiddenServicePort 80 127.0.0.1:<port>`.
- Adres `files/tor/hs/hostname` dosyasında. **Bu dosya silinmezse onion adresin kalıcı olur**;
  "Yeni onion adresi" düğmesi onu silip yenisini üretir.
- Tor gizli servisi **yalnızca** `127.0.0.1:<port>`'a bağlanır, yerel ağ adresine değil.

---

## Kendi APK'nı derle

Gereken: JDK 17+, Android SDK (platform 34, build-tools 34), Python **3.11** (Chaquopy
`buildPython` cihaz sürümüyle aynı olmak zorunda).

```bash
git clone https://github.com/Obrix-rgb/obrix-yayin.git
cd obrix-yayin

# libtor.so'ları Orbot APK'sından çıkar (repoda tutulmuyor)
tools/libtor-indir.sh

export ANDROID_HOME=/yol/android-sdk
export BUILD_PYTHON=/usr/bin/python3.11
gradle assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
```

`BUILD_PYTHON` 3.11 değilse Chaquopy derlemeyi reddeder:
`[...] is not a valid Python 3.11 command`.

---

## Sınırlar (dürüst liste)

- **Cihazsız test edilmedi**: bu sürüm derleme + Python modül birim testleriyle doğrulandı;
  `libtor.so`'nun çalışması ve Flask'ın cihazda yüklenmesi gerçek telefonda denenmedi.
- Tek site: aynı anda bir yayın çalışır (yeni yayın öncekini kapatır).
- `armeabi-v7a` desteği Python 3.11 ile sınırlı; 3.13+ yalnız 64-bit.
- ASGI/FastAPI yok — sunucu WSGI tabanlı (Flask, Bottle, ham WSGI çalışır; FastAPI çalışmaz).
- Geliştirme sunucusudur: HTTPS yok, kimlik doğrulama yok, süreç gözetimi yok.
- `.onion` açmak siteyi **herkese açık** yapar; yönetim paneli/kişisel veri yayınlama.
- Tor ilk bağlantı 10–60 saniye sürebilir (bazen daha uzun); "Yeni onion adresi" kimliği
  sıfırlar, eski adres ölür.

---

## Lisans

- Uygulama kodu: **MIT** — [LICENSE](LICENSE).
- Gömülen `libtor.so`: Tor Project, **BSD-3-Clause** — [LICENSE-TOR](LICENSE-TOR),
  kaynak: `https://github.com/guardianproject/orbot-android` sürümünden alınmıştır.
- Chaquopy: MIT (topluluk sürümü, ticari kullanım için lisans gerekir).
- CPython: PSF lisansı. Flask: BSD-3-Clause.

"""Obrix Yayın — cihaz içi yayın sunucusu.

Chaquopy ile uygulamanın sürecinde çalışır. Java tarafı `baslat()` çağırır,
sunucu arka plan iş parçacığında açılır ve JSON döner.

Desteklenen iki mod:
  * statik : klasördeki dosyaları servis eder (index.html varsayılan, SPA geri dönüşü)
  * python : klasördeki .py dosyasındaki WSGI/Flask uygulamasını servis eder

Yalnızca standart kütüphane kullanılır (Flask varsa onun nesnesi WSGI olarak çağrılır).
"""
import io
import json
import os
import sys
import threading
import traceback
import urllib.parse
from collections import deque
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from socketserver import ThreadingMixIn

SURUM = "1.0.0"

_durum = {
    "calisiyor": False,
    "port": 0,
    "tur": "",
    "uygulama": "",
    "istek": 0,
    "hata": None,
}
_log = deque(maxlen=300)
_sunucu = None
_iplik = None


# ---------------------------------------------------------------- loglar
def _kaydet(satir):
    _log.append(str(satir)[:300])


def gunluk(n=120):
    """Son n satır (JSON)."""
    return json.dumps(list(_log)[-n:], ensure_ascii=False)


def durum():
    return json.dumps(dict(_durum), ensure_ascii=False)


# ---------------------------------------------------------------- statik
def _statik_isleyici(klasor, spa):
    class Isleyici(BaseHTTPRequestHandler):
        server_version = "obrix-yayin/" + SURUM
        sys_version = ""

        def log_message(self, fmt, *args):
            _durum["istek"] += 1
            _kaydet("%s %s" % (self.address_string(), fmt % args))

        def end_headers(self):
            self.send_header("Cache-Control", "no-store")
            self.send_header("X-Content-Type-Options", "nosniff")
            super().end_headers()

        def translate_path(self, path):
            # SimpleHTTPRequestHandler davranışını taklit et (güvenli, klasör içinde)
            p = urllib.parse.urlparse(path).path
            p = urllib.parse.unquote(p)
            parcalar = [x for x in p.split("/") if x not in ("", ".", "..")]
            return os.path.join(klasor, *parcalar)

        def _dizin(self, yol):
            if os.path.isdir(yol):
                for ad in ("index.html", "index.htm"):
                    aday = os.path.join(yol, ad)
                    if os.path.isfile(aday):
                        return aday
                return None
            return yol if os.path.isfile(yol) else None

        def do_GET(self):
            yol = self.translate_path(self.path)
            hedef = self._dizin(yol)
            if hedef is None and os.path.isdir(yol):
                self._liste(yol)          # dizin listesi
                return
            if hedef is None:
                if spa:
                    hedef = os.path.join(klasor, "index.html")
                    if not os.path.isfile(hedef):
                        hedef = None
                if hedef is None:
                    self.send_error(404, "Bulunamadı")
                    return
            self._gonder(hedef)

        do_HEAD = do_GET

        def _gonder(self, dosya):
            try:
                with open(dosya, "rb") as f:
                    veri = f.read()
            except OSError:
                self.send_error(404, "Okunamadı")
                return
            self.send_response(200)
            tur = _mime(dosya)
            self.send_header("Content-Type", tur)
            self.send_header("Content-Length", str(len(veri)))
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(veri)

        def _liste(self, yol):
            try:
                adlar = sorted(os.listdir(yol))
            except OSError:
                self.send_error(403)
                return
            satirlar = []
            for ad in adlar:
                tam = os.path.join(yol, ad)
                etiket = ad + ("/" if os.path.isdir(tam) else "")
                href = urllib.parse.quote(ad + ("/" if os.path.isdir(tam) else ""))
                satirlar.append('<li><a href="%s">%s</a></li>' % (href, etiket))
            html = ("<!doctype html><meta charset=utf-8><title>Dizin</title>"
                    "<style>body{background:#0e1116;color:#d7dee7;font:16px system-ui;padding:2rem}"
                    "a{color:#58a6ff}li{margin:.3rem 0}</style><h3>Dizin</h3><ul>%s</ul>"
                    % "".join(satirlar)).encode("utf-8")
            self.send_response(200)
            self.send_header("Content-Type", "text/html; charset=utf-8")
            self.send_header("Content-Length", str(len(html)))
            self.end_headers()
            if self.command != "HEAD":
                self.wfile.write(html)

    return Isleyici


_MIME = {
    ".html": "text/html; charset=utf-8", ".htm": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8", ".js": "application/javascript; charset=utf-8",
    ".mjs": "application/javascript; charset=utf-8", ".json": "application/json; charset=utf-8",
    ".txt": "text/plain; charset=utf-8", ".md": "text/plain; charset=utf-8",
    ".png": "image/png", ".jpg": "image/jpeg", ".jpeg": "image/jpeg", ".gif": "image/gif",
    ".svg": "image/svg+xml", ".webp": "image/webp", ".ico": "image/x-icon",
    ".woff": "font/woff", ".woff2": "font/woff2", ".ttf": "font/ttf",
    ".mp3": "audio/mpeg", ".mp4": "video/mp4", ".webm": "video/webm",
    ".wasm": "application/wasm", ".xml": "application/xml", ".pdf": "application/pdf",
}


def _mime(dosya):
    return _MIME.get(os.path.splitext(dosya)[1].lower(), "application/octet-stream")


# ---------------------------------------------------------------- WSGI
class WsgiIsleyici(BaseHTTPRequestHandler):
    """Herhangi bir WSGI uygulamasını (Flask dâhil) servis eder."""
    server_version = "obrix-yayin/" + SURUM
    sys_version = ""
    uygulama = None
    modul_adi = ""

    def log_message(self, fmt, *args):
        _durum["istek"] += 1
        _kaydet("%s %s" % (self.address_string(), fmt % args))

    def do_GET(self):
        self._calistir()

    def do_HEAD(self):
        self._calistir()

    def do_POST(self):
        self._calistir()

    def do_PUT(self):
        self._calistir()

    def do_DELETE(self):
        self._calistir()

    def do_PATCH(self):
        self._calistir()

    def do_OPTIONS(self):
        self._calistir()

    # ------------------------------------------------------------
    def _ortam(self, govde):
        u = urllib.parse.urlsplit(self.path)
        basliklar = {}
        for ad, deger in self.headers.items():
            anahtar = ad.upper().replace("-", "_")
            if anahtar in ("CONTENT_TYPE", "CONTENT_LENGTH"):
                basliklar[anahtar] = deger
            else:
                basliklar["HTTP_" + anahtar] = deger
        ortam = {
            "REQUEST_METHOD": self.command,
            "SCRIPT_NAME": "",
            "PATH_INFO": urllib.parse.unquote(u.path) or "/",
            "QUERY_STRING": u.query,
            "SERVER_NAME": "127.0.0.1",
            "SERVER_PORT": str(self.server.server_address[1]),
            "SERVER_PROTOCOL": self.protocol_version,
            "SERVER_SOFTWARE": "obrix-yayin/" + SURUM,
            "REMOTE_ADDR": self.client_address[0],
            "wsgi.version": (1, 0),
            "wsgi.url_scheme": "http",
            "wsgi.input": io.BytesIO(govde),
            "wsgi.errors": sys.stderr,
            "wsgi.multithread": True,
            "wsgi.multiprocess": False,
            "wsgi.run_once": False,
        }
        ortam.update(basliklar)
        return ortam

    def _calistir(self):
        try:
            uzunluk = int(self.headers.get("Content-Length") or 0)
        except ValueError:
            uzunluk = 0
        govde = self.rfile.read(uzunluk) if uzunluk > 0 else b""
        ortam = self._ortam(govde)
        yanit = {"durum": "500 Internal Server Error", "basliklar": []}

        def start_response(durum, basliklar, exc_info=None):
            yanit["durum"] = durum
            yanit["basliklar"] = list(basliklar)
            return yanit.setdefault("yaz", []).append

        try:
            # Sınıf üzerinden çağır: örnek üzerinden çağrılırsa Python bunu bağlı
            # yöntem sanıp "self"i ilk argüman olarak geçirir (TypeError: 3 args).
            parcalar = type(self).uygulama(ortam, start_response)
            veri = b"".join(x if isinstance(x, bytes) else str(x).encode("utf-8") for x in parcalar)
            if hasattr(parcalar, "close"):
                parcalar.close()
        except Exception:  # noqa: BLE001
            ayrinti = traceback.format_exc()
            _kaydet("UYGULAMA HATASI: " + ayrinti.splitlines()[-1])
            veri = _hata_sayfasi(ayrinti)
            yanit["durum"] = "500 Internal Server Error"
            yanit["basliklar"] = [("Content-Type", "text/html; charset=utf-8")]

        kod = 200
        try:
            kod = int(str(yanit["durum"]).split()[0])
        except (ValueError, IndexError):
            pass
        self.send_response(kod)
        basliklar = yanit["basliklar"]
        uzunluk_var = False
        for ad, deger in basliklar:
            if ad.lower() == "content-length":
                uzunluk_var = True
            try:
                self.send_header(ad, deger)
            except Exception:  # noqa: BLE001
                pass
        if not uzunluk_var:
            self.send_header("Content-Length", str(len(veri)))
        self.end_headers()
        if self.command != "HEAD":
            try:
                self.wfile.write(veri)
            except OSError:
                pass


def _hata_sayfasi(ayrinti):
    kacis = (ayrinti.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"))
    return ("""<!doctype html><meta charset=utf-8><title>Uygulama hatası</title>
<style>body{background:#0e1116;color:#d7dee7;font:15px/1.5 system-ui;padding:1.5rem}
pre{background:#161b22;border:1px solid #26303b;border-radius:10px;padding:1rem;overflow:auto;
white-space:pre-wrap;font-size:12px;color:#ffb4a8}h1{font-size:1.1rem;color:#f85149}</style>
<h1>Python uygulaması hata verdi</h1><pre>%s</pre>""" % kacis).encode("utf-8")


# ---------------------------------------------------------------- uygulama bul
import importlib.util

NITELIKLER = ("app", "application", "asgi_app", "wsgi_app")
FABRIKA = ("create_app", "make_app", "get_app")


def _uygulama_yukle(klasor):
    """(uygulama, ad) döndürür; bulunamazsa (None, hata metni)."""
    if klasor not in sys.path:
        sys.path.insert(0, klasor)
    os.chdir(klasor)
    # bu klasördeki .py dosyaları (paket olmayanlar), app.py önce
    adaylar = sorted(
        (f for f in os.listdir(klasor) if f.endswith(".py")),
        key=lambda f: (f not in ("app.py", "main.py", "site.py", "server.py", "wsgi.py"), f),
    )
    hatalar = []
    for dosya in adaylar:
        ad = "yayin_" + os.path.splitext(dosya)[0].replace("-", "_")
        try:
            spec = importlib.util.spec_from_file_location(ad, os.path.join(klasor, dosya))
            mod = importlib.util.module_from_spec(spec)
            sys.modules[ad] = mod
            spec.loader.exec_module(mod)
        except Exception as e:  # noqa: BLE001
            hatalar.append("%s: %s: %s" % (dosya, type(e).__name__, e))
            _kaydet("import hatası: " + hatalar[-1])
            continue
        for nit in NITELIKLER:
            nesne = getattr(mod, nit, None)
            if callable(nesne):
                return nesne, dosya + ":" + nit
        for fab in FABRIKA:
            fn = getattr(mod, fab, None)
            if callable(fn):
                try:
                    nesne = fn()
                except Exception as e:  # noqa: BLE001
                    hatalar.append("%s() hatası: %s" % (fab, e))
                    continue
                if callable(nesne):
                    return nesne, dosya + ":" + fab + "()"
    return None, ("; ".join(hatalar) if hatalar else
                  "app / application / create_app bulunamadı")


# ---------------------------------------------------------------- dış arayüz
def _port_dene(baslangic, son=None, host="127.0.0.1"):
    import socket
    baslangic = int(baslangic or 8080)
    if son is None:
        son = baslangic + 50
    for p in range(baslangic, son + 1):
        s = socket.socket()
        try:
            s.bind((host, p))
            return p
        except OSError:
            continue
        finally:
            s.close()
    s = socket.socket()
    s.bind((host, 0))
    p = s.getsockname()[1]
    s.close()
    return p


def baslat(klasor, port, lan, tur):
    """Sunucuyu başlatır; JSON döndürür.

    klasor : site dosyalarının bulunduğu dizin
    port   : tercih edilen port (0 → otomatik)
    lan    : True ise 0.0.0.0 (yerel ağ), False ise 127.0.0.1
    tur    : "oto" | "html" | "python"
    """
    global _sunucu, _iplik
    durdur()
    try:
        klasor = os.path.abspath(klasor)
        if not os.path.isdir(klasor):
            return json.dumps({"ok": False, "hata": "Klasör yok: " + klasor})
        tur = (tur or "oto").lower()
        if tur == "oto":
            py = [f for f in os.listdir(klasor) if f.endswith(".py")]
            tur = "python" if py else "html"

        host = "0.0.0.0" if lan else "127.0.0.1"
        port = _port_dene(int(port or 8080), None, host)

        if tur == "python":
            uygulama, ad = _uygulama_yukle(klasor)
            if uygulama is None:
                return json.dumps({"ok": False, "hata": "Python uygulaması bulunamadı — " + ad})
            WsgiIsleyici.uygulama = uygulama
            WsgiIsleyici.modul_adi = ad
            isleyici = WsgiIsleyici
            modul = "python"
        else:
            isleyici = _statik_isleyici(klasor, spa=True)
            modul = "html"

        sinif = ThreadingHTTPServer
        sinif.daemon_threads = True
        sinif.allow_reuse_address = True
        _sunucu = sinif((host, port), isleyici)
        _iplik = threading.Thread(target=_sunucu.serve_forever, kwargs={"poll_interval": 0.3},
                                  daemon=True, name="obrix-yayin-sunucu")
        _iplik.start()
        _durum.update(calisiyor=True, port=port, tur=modul, hata=None,
                      uygulama=(ad if tur == "python" else klasor))
        _kaydet("sunucu açıldı: %s:%d (%s)" % (host, port, modul))
        return json.dumps({"ok": True, "port": port, "tur": modul,
                           "uygulama": _durum["uygulama"]}, ensure_ascii=False)
    except Exception as e:  # noqa: BLE001
        _durum["hata"] = "%s: %s" % (type(e).__name__, e)
        _kaydet("başlatma hatası: " + _durum["hata"])
        return json.dumps({"ok": False, "hata": _durum["hata"] + "\n" +
                           traceback.format_exc()[-800:]}, ensure_ascii=False)


def durdur():
    """Sunucuyu kapatır."""
    global _sunucu, _iplik
    try:
        if _sunucu is not None:
            _sunucu.shutdown()
            _sunucu.server_close()
    except Exception:  # noqa: BLE001
        pass
    _sunucu = None
    _iplik = None
    _durum.update(calisiyor=False, port=0)
    return json.dumps({"ok": True})


def saglik(port):
    """Port gerçekten dinliyor mu (Java tarafı kullanır)."""
    import socket
    try:
        with socket.create_connection(("127.0.0.1", int(port)), timeout=1.0):
            return "1"
    except OSError:
        return "0"


def python_bilgi():
    import platform
    return json.dumps({"surum": platform.python_version(), "uygulama": SURUM})

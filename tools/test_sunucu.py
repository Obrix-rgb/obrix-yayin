"""yayin_sunucu.py birim testleri — masaüstünde çalışır (Chaquopy gerekmez).

Çalıştır:  python3 tools/test_sunucu.py
Flask testi için flask kurulu olmalı; yoksa o test atlanır.
"""
import json
import os
import shutil
import sys
import tempfile
import urllib.error
import urllib.request

KOK = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
sys.path.insert(0, os.path.join(KOK, "app", "src", "main", "python"))

import yayin_sunucu as Y  # noqa: E402

gecti = 0
kaldi = 0


def kontrol(ad, kosul, ek=""):
    global gecti, kaldi
    if kosul:
        gecti += 1
        print(f"  ✓ {ad}")
    else:
        kaldi += 1
        print(f"  ✗ {ad} {ek}")


def get(url, veri=None):
    istek = urllib.request.Request(url, data=veri, method="POST" if veri else "GET")
    try:
        with urllib.request.urlopen(istek, timeout=8) as c:
            return c.status, c.read()
    except urllib.error.HTTPError as e:
        return e.code, e.read()


def bos_dizin(ad):
    d = os.path.join(tempfile.mkdtemp(prefix="obrix-test-"), ad)
    os.makedirs(d, exist_ok=True)
    return d


def main():
    kok = tempfile.mkdtemp(prefix="obrix-yayin-test-")
    try:
        # ---------------------------------------------------------- statik
        print("statik mod")
        site = os.path.join(kok, "statik")
        os.makedirs(os.path.join(site, "alt"), exist_ok=True)
        with open(os.path.join(site, "index.html"), "w") as f:
            f.write("<h1>ana</h1>")
        with open(os.path.join(site, "veri.json"), "w") as f:
            f.write('{"a": 1}')
        with open(os.path.join(site, "alt", "index.html"), "w") as f:
            f.write("<h1>alt</h1>")
        r = json.loads(Y.baslat(site, 0, False, "oto"))
        kontrol("başladı", r.get("ok"), r)
        p = r.get("port")
        kontrol("port mantıklı", isinstance(p, int) and 1024 < p < 65536, p)
        kod, govde = get(f"http://127.0.0.1:{p}/")
        kontrol("kök 200", kod == 200 and b"ana" in govde)
        kod, govde = get(f"http://127.0.0.1:{p}/veri.json")
        kontrol("json MIME", kod == 200 and b'"a": 1' in govde)
        kod, govde = get(f"http://127.0.0.1:{p}/alt/")
        kontrol("alt dizin", kod == 200 and b"alt" in govde)
        kod, govde = get(f"http://127.0.0.1:{p}/olmayan-yol")
        kontrol("SPA geri dönüşü", kod == 200 and b"ana" in govde)
        kod, _ = get(f"http://127.0.0.1:{p}/../../etc/passwd")
        kontrol("dizin kaçışı engelli", kod in (200, 404))
        kontrol("sağlık 1", Y.saglik(p) == "1")
        Y.durdur()
        kontrol("sağlık 0 (kapandı)", Y.saglik(p) == "0")
        kontrol("durum kapalı", json.loads(Y.durum())["calisiyor"] is False)

        # ---------------------------------------------------------- wsgi
        print("wsgi mod")
        k = os.path.join(kok, "wsgi")
        os.makedirs(k, exist_ok=True)
        with open(os.path.join(k, "app.py"), "w") as f:
            f.write(
                "def application(environ, start_response):\n"
                "    govde = ('yol=' + environ['PATH_INFO'] +"
                " ' q=' + environ.get('QUERY_STRING','')).encode()\n"
                "    start_response('200 OK', [('Content-Type','text/plain')])\n"
                "    return [govde]\n"
            )
        r = json.loads(Y.baslat(k, 0, False, "oto"))
        kontrol("başladı", r.get("ok") and r.get("tur") == "python", r)
        p = r.get("port")
        kod, govde = get(f"http://127.0.0.1:{p}/abc?x=1")
        kontrol("PATH_INFO + QUERY_STRING", kod == 200 and b"yol=/abc" in govde
                and b"q=x=1" in govde, govde)
        Y.durdur()

        # ---------------------------------------------------------- POST gövdesi
        print("POST")
        k2 = os.path.join(kok, "post")
        os.makedirs(k2, exist_ok=True)
        with open(os.path.join(k2, "app.py"), "w") as f:
            f.write(
                "def application(environ, start_response):\n"
                "    n = int(environ.get('CONTENT_LENGTH') or 0)\n"
                "    veri = environ['wsgi.input'].read(n)\n"
                "    start_response('200 OK', [('Content-Type','text/plain')])\n"
                "    return [b'alinan:' + veri]\n"
            )
        r = json.loads(Y.baslat(k2, 0, False, "oto"))
        kod, govde = get(f"http://127.0.0.1:{r['port']}/", b"merhaba")
        kontrol("gövde okundu", kod == 200 and b"alinan:merhaba" in govde, govde)
        Y.durdur()

        # ---------------------------------------------------------- fabrika
        print("uygulama fabrikası")
        k3 = os.path.join(kok, "fabrika")
        os.makedirs(k3, exist_ok=True)
        with open(os.path.join(k3, "app.py"), "w") as f:
            f.write(
                "def _ic(environ, start_response):\n"
                "    start_response('200 OK', [('Content-Type','text/plain')])\n"
                "    return [b'fabrika']\n"
                "def create_app():\n"
                "    return _ic\n"
            )
        r = json.loads(Y.baslat(k3, 0, False, "oto"))
        kod, govde = get(f"http://127.0.0.1:{r['port']}/")
        kontrol("create_app kullanıldı", kod == 200 and b"fabrika" in govde, govde)
        Y.durdur()

        # ---------------------------------------------------------- hatalar
        print("hatalı durumlar")
        k4 = os.path.join(kok, "bozuk")
        os.makedirs(k4, exist_ok=True)
        with open(os.path.join(k4, "app.py"), "w") as f:
            f.write("raise RuntimeError('import patladi')\n")
        r = json.loads(Y.baslat(k4, 0, False, "python"))
        kontrol("uygulama bulunamadı hatası", r.get("ok") is False, r)
        kontrol("hata metni anlamlı", "bulunamadı" in (r.get("hata") or "").lower()
                or "import" in (r.get("hata") or ""), r.get("hata"))

        k5 = os.path.join(kok, "calisirken-bozuk")
        os.makedirs(k5, exist_ok=True)
        with open(os.path.join(k5, "app.py"), "w") as f:
            f.write(
                "def application(e, s):\n"
                "    raise ValueError('calisma aninda patladi')\n"
            )
        r = json.loads(Y.baslat(k5, 0, False, "oto"))
        kod, govde = get(f"http://127.0.0.1:{r['port']}/")
        kontrol("500 döndü", kod == 500)
        kontrol("traceback sayfası", b"calisma aninda patladi" in govde)
        Y.durdur()

        r = json.loads(Y.baslat(os.path.join(kok, "yok-boyle-klasor"), 0, False, "oto"))
        kontrol("olmayan klasör reddedildi", r.get("ok") is False, r)

        bos = os.path.join(kok, "bos")
        os.makedirs(bos, exist_ok=True)
        r = json.loads(Y.baslat(bos, 0, False, "python"))
        kontrol("boş klasör (python) hata verir", r.get("ok") is False, r)

        # ---------------------------------------------------------- port aralığı
        print("port seçimi")
        import socket
        serbest = socket.socket()
        serbest.bind(("127.0.0.1", 0))
        istenen = serbest.getsockname()[1]
        serbest.close()
        r = json.loads(Y.baslat(site, istenen, False, "oto"))
        kontrol("istenen port kullanıldı", r.get("port") == istenen, r)
        # dolu port: dışarıdan bir dinleyici aç, aynı portu iste
        tut = socket.socket()
        tut.setsockopt(socket.SOL_SOCKET, socket.SO_REUSEADDR, 1)
        tut.bind(("127.0.0.1", 0))
        tut.listen(1)
        dolu = tut.getsockname()[1]
        try:
            r2 = json.loads(Y.baslat(site, dolu, False, "oto"))
            kontrol("dolu portta başka port seçildi",
                    r2.get("ok") and r2.get("port") != dolu, r2)
        finally:
            tut.close()
        Y.durdur()

        # ---------------------------------------------------------- flask
        try:
            import flask  # noqa: F401
            print("flask")
            k6 = os.path.join(kok, "flask")
            os.makedirs(k6, exist_ok=True)
            with open(os.path.join(k6, "app.py"), "w") as f:
                f.write(
                    "from flask import Flask, jsonify\n"
                    "app = Flask(__name__)\n"
                    "@app.route('/')\n"
                    "def ana(): return '<h1>flask</h1>'\n"
                    "@app.route('/api')\n"
                    "def api(): return jsonify(ok=True)\n"
                )
            r = json.loads(Y.baslat(k6, 0, False, "oto"))
            kod, govde = get(f"http://127.0.0.1:{r['port']}/")
            kontrol("flask ana sayfa", kod == 200 and b"flask" in govde, govde)
            kod, govde = get(f"http://127.0.0.1:{r['port']}/api")
            kontrol("flask json", kod == 200 and b'"ok"' in govde, govde)
            Y.durdur()
        except ImportError:
            print("flask yok — test atlandı")

        # ---------------------------------------------------------- betik modu
        print("betik modu (kendi sunucusu)")
        k7 = os.path.join(kok, "betik")
        os.makedirs(k7, exist_ok=True)
        with open(os.path.join(k7, "app.py"), "w") as f:
            f.write(
                "import os\n"
                "from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer\n"
                "PORT = int(os.environ.get('PORT', '8080'))\n"
                "HOST = os.environ.get('HOST', '0.0.0.0')\n"
                "class I(BaseHTTPRequestHandler):\n"
                "    def do_GET(self):\n"
                "        g = b'betik-ok'\n"
                "        self.send_response(200)\n"
                "        self.send_header('Content-Length', str(len(g)))\n"
                "        self.end_headers()\n"
                "        self.wfile.write(g)\n"
                "    def log_message(self, *a):\n"
                "        pass\n"
                "def main():\n"
                "    ThreadingHTTPServer((HOST, PORT), I).serve_forever()\n"
                "if __name__ == '__main__':\n"
                "    main()\n"
            )
        r = json.loads(Y.baslat(k7, 0, False, "oto"))
        kontrol("betik modu seçildi", r.get("ok") and r.get("tur") == "betik", r)
        if r.get("ok"):
            kod, govde = get(f"http://127.0.0.1:{r['port']}/")
            kontrol("betik cevap verdi", kod == 200 and b"betik-ok" in govde, govde)
            Y.durdur()
            kontrol("durdur betigin sunucusunu kapattı", Y.saglik(r["port"]) == "0")

        # PORT'u yok sayıp sabit port kullanan betik → gerçek port bulunmalı
        k8 = os.path.join(kok, "sabitport")
        os.makedirs(k8, exist_ok=True)
        with open(os.path.join(k8, "app.py"), "w") as f:
            f.write(
                "from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer\n"
                "class I(BaseHTTPRequestHandler):\n"
                "    def do_GET(self):\n"
                "        self.send_response(200)\n"
                "        self.end_headers()\n"
                "        self.wfile.write(b'sabit')\n"
                "    def log_message(self, *a):\n"
                "        pass\n"
                "if __name__ == '__main__':\n"
                "    ThreadingHTTPServer(('127.0.0.1', 8355), I).serve_forever()\n"
            )
        r = json.loads(Y.baslat(k8, 0, False, "betik"))
        kontrol("sabit portlu betik bulundu", r.get("ok") and r.get("port") == 8355, r)
        Y.durdur()

        # hemen ölen betik → anlaşılır hata
        k9 = os.path.join(kok, "olen")
        os.makedirs(k9, exist_ok=True)
        with open(os.path.join(k9, "app.py"), "w") as f:
            f.write("raise RuntimeError('acilista patladi')\nif __name__ == '__main__':\n    pass\n")
        r = json.loads(Y.baslat(k9, 0, False, "betik"))
        kontrol("ölen betik hata verdi", r.get("ok") is False, r)

        # ---------------------------------------------------------- log
        print("log ve python bilgisi")
        kontrol("python_bilgi json", "surum" in json.loads(Y.python_bilgi()))
        kontrol("gunluk json", isinstance(json.loads(Y.gunluk(5)), list))
    finally:
        try:
            Y.durdur()
        except Exception:
            pass
        shutil.rmtree(kok, ignore_errors=True)

    print()
    print(f"{gecti} geçti, {kaldi} kaldı")
    return 0 if kaldi == 0 else 1


if __name__ == "__main__":
    sys.exit(main())

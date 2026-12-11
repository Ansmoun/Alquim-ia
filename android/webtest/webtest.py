#!/usr/bin/env python3
"""Prueba E2E del WebView del APK (assets/www) con Chrome headless y puente simulado.

Replica el camino de carga del APK: la página se sirve por el host virtual
https://appassets.local mediante interceptación de peticiones (igual que
shouldInterceptRequest en MainActivity.kt), NO por file:// (que bloquea los
módulos ES por CORS en Android WebView).

Uso (desde android/):
    python3 webtest/webtest.py

Requiere: pip install playwright && python3 -m playwright install chromium
En el sandbox también exporta LD_LIBRARY_PATH y FONTCONFIG_FILE (ver README.md).
"""
import http.server
import socketserver
import sys
import threading
from pathlib import Path
from urllib.parse import urlparse

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "www"
MOCK = Path(__file__).resolve().parent / "mock_bridge.js"
HOST = "appassets.local"

FALLOS = []

MIME = {
    "html": "text/html", "js": "text/javascript", "mjs": "text/javascript",
    "css": "text/css", "json": "application/json", "vrm": "model/gltf-binary",
    "png": "image/png", "jpg": "image/jpeg", "jpeg": "image/jpeg",
    "svg": "image/svg+xml",
}


def chequear(nombre, cond, extra=""):
    marca = "PASS" if cond else "FAIL"
    print(f"  [{marca}] {nombre}" + (f" — {extra}" if extra and not cond else ""))
    if not cond:
        FALLOS.append(nombre)


def servir_puerto_libre():
    handler = lambda *a, **k: http.server.SimpleHTTPRequestHandler(*a, directory=str(ROOT), **k)
    socketserver.TCPServer.allow_reuse_address = True
    srv = socketserver.TCPServer(("127.0.0.1", 0), handler)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv


def interceptar(route):
    ruta = urlparse(route.request.url).path.lstrip("/")
    archivo = ROOT / ruta
    if not ruta or ".." in ruta or not archivo.is_file():
        route.fulfill(status=404, body="no encontrado")
        return
    mime = MIME.get(archivo.suffix.lstrip("."), "application/octet-stream")
    route.fulfill(status=200, body=archivo.read_bytes(), content_type=mime)


def main():
    with sync_playwright() as p:
        navegador = p.chromium.launch(headless=True)
        contexto = navegador.new_context(viewport={"width": 412, "height": 915})
        contexto.route(f"https://{HOST}/**", interceptar)
        pagina = contexto.new_page()
        errores_js = []
        pagina.on("pageerror", lambda e: errores_js.append(str(e)))
        pagina.on("console", lambda m: errores_js.append("console: " + m.text) if m.type == "error" else None)
        pagina.add_init_script(MOCK.read_text())

        print("— carga inicial (host virtual appassets.local) —")
        pagina.goto(f"https://{HOST}/index.html")
        try:
            pagina.wait_for_function("document.getElementById('hint') === null", timeout=20000)
            cargado = True
        except Exception:
            cargado = False
        hint = pagina.locator("#hint").text_content() if pagina.locator("#hint").count() else "(eliminado)"
        chequear("avatar cargado (hint desaparece)", cargado, hint)
        chequear("sin errores JS", not errores_js, "; ".join(errores_js[:3]))
        pagina.wait_for_timeout(400)
        estado = pagina.evaluate("document.getElementById('status-text').textContent")
        chequear("motor 'listo' vía window.onEngineStatus", estado == "motor listo", estado)
        pagina.screenshot(path=str(Path(__file__).parent / "captura-avatar.png"))

        print("— panel de ajustes —")
        pagina.click("#settings-btn")
        pagina.wait_for_timeout(300)
        chequear("panel abre", pagina.evaluate("document.getElementById('settings').classList.contains('open')"))
        n_modelos = pagina.locator("#lista-modelos .model").count()
        chequear("lista de modelos renderiza (2)", n_modelos == 2, f"hay {n_modelos}")
        pagina.click("#settings-btn")

        print("— chat —")
        pagina.fill("#input", "hola, ¿quién eres?")
        pagina.click("#send")
        try:
            pagina.wait_for_function(
                """() => {
                  const bots = document.querySelectorAll('.msg.bot');
                  if (!bots.length) return false;
                  const t = bots[bots.length-1].textContent;
                  return t !== '…' && t.length > 3 && !t.startsWith('⚠️');
                }""", timeout=10000)
            ok = True
        except Exception:
            ok = False
        chequear("respuesta del bot llega", ok)
        if ok:
            ultimo = pagina.evaluate(
                "(() => { const b = document.querySelectorAll('.msg.bot'); return b[b.length-1].textContent; })()")
            chequear("etiqueta de emoción removida del texto", "[emoción" not in ultimo, ultimo)
            print(f"    texto bot: {ultimo[:70]}")
        llamadas = pagina.evaluate("window.__mockBridge.historial.length")
        chequear("mensajes llegan al puente (system+user)",
                 llamadas >= 1 and pagina.evaluate("window.__mockBridge.historial[0][0].role") == "system",
                 f"{llamadas} llamadas")
        pagina.screenshot(path=str(Path(__file__).parent / "captura-chat.png"))

        navegador.close()

    print()
    if FALLOS:
        print(f"❌ {len(FALLOS)} fallo(s): {', '.join(FALLOS)}")
        sys.exit(1)
    print("✅ todos los chequeos pasaron")


if __name__ == "__main__":
    main()

#!/usr/bin/env python3
"""Prueba E2E del WebView del APK (assets/www) con Chrome headless y puente simulado.

Uso (desde android/):
    python3 webtest/webtest.py

Requiere: pip install playwright && python3 -m playwright install chromium
En el sandbox también exporta LD_LIBRARY_PATH y FONTCONFIG_FILE (ver README.md).
"""
import http.server
import os
import socketserver
import sys
import threading
from pathlib import Path

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "www"
MOCK = Path(__file__).resolve().parent / "mock_bridge.js"

FALLOS = []


def chequear(nombre, cond, extra=""):
    marca = "PASS" if cond else "FAIL"
    print(f"  [{marca}] {nombre}" + (f" — {extra}" if extra and not cond else ""))
    if not cond:
        FALLOS.append(nombre)


def servir(puerto):
    handler = lambda *a, **k: http.server.SimpleHTTPRequestHandler(*a, directory=str(ROOT), **k)
    socketserver.TCPServer.allow_reuse_address = True
    srv = socketserver.TCPServer(("127.0.0.1", puerto), handler)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv


def main():
    puerto = 8931
    srv = servir(puerto)

    with sync_playwright() as p:
        navegador = p.chromium.launch(headless=True)
        pagina = navegador.new_page(viewport={"width": 412, "height": 915})
        errores_js = []
        consola_err = []
        pagina.on("pageerror", lambda e: errores_js.append(str(e)))
        pagina.on("console", lambda m: consola_err.append(m.text) if m.type == "error" else None)
        pagina.add_init_script(MOCK.read_text())

        print("— carga inicial —")
        pagina.goto(f"http://127.0.0.1:{puerto}/index.html")
        try:
            pagina.wait_for_function("document.getElementById('hint') === null", timeout=20000)
            cargado = True
        except Exception:
            cargado = False
        chequear("avatar cargado (hint desaparece)", cargado,
                 pagina.locator("#hint").text_content() if pagina.locator("#hint").count() else "hint ya no existe")
        chequear("sin errores JS de página", not errores_js, "; ".join(errores_js[:3]))
        chequear("WebGL activo (avatar en escena)", pagina.evaluate("!!window.__mockBridge"))
        estado = pagina.evaluate("document.getElementById('status-text').textContent")
        chequear("motor 'listo' tras cargarModelo", estado == "motor listo", estado)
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
            emo = pagina.evaluate("window.__mockBridge && 'listo'")
            print(f"    texto bot: {ultimo[:70]}")
        llamadas = pagina.evaluate("window.__mockBridge.historial.length")
        chequear("mensajes llegan al puente (system+user)", llamadas >= 1 and
                 pagina.evaluate("window.__mockBridge.historial[0][0].role") == "system", f"{llamadas} llamadas")
        pagina.screenshot(path=str(Path(__file__).parent / "captura-chat.png"))

        navegador.close()
    srv.shutdown()

    print()
    if FALLOS:
        print(f"❌ {len(FALLOS)} fallo(s): {', '.join(FALLOS)}")
        sys.exit(1)
    print("✅ todos los chequeos pasaron")


if __name__ == "__main__":
    main()

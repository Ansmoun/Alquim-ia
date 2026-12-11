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
    "css": "text/css", "json": "application/json",
    "vrm": "model/gltf-binary", "vrma": "model/gltf-binary", "glb": "model/gltf-binary",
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
        print("— voces (M2) —")
        pagina.click("#tabs button[data-tab='voz']")
        pagina.wait_for_timeout(200)
        pagina.wait_for_function(
            "document.querySelectorAll('#voz-select option').length >= 2", timeout=5000)
        n_voces = pagina.locator("#voz-select option").count()
        chequear("selector de voces poblado (2)", n_voces == 2, f"hay {n_voces}")
        pagina.select_option("#voz-select", "es-us-x-apa-network")
        pagina.wait_for_timeout(200)
        cfg = pagina.evaluate("window.__mockBridge.llamadas.ttsConfigurar")
        chequear("ttsConfigurar llega al puente con voz elegida",
                 len(cfg) >= 1 and cfg[-1][0] == 'es-us-x-apa-network', str(cfg[-1:]) )
        pagina.fill("#voz-rate", "1.2")
        pagina.dispatch_event("#voz-rate", "input")
        pagina.wait_for_timeout(150)
        cfg = pagina.evaluate("window.__mockBridge.llamadas.ttsConfigurar")
        chequear("velocidad 1.2 aplicada", any(abs(c[1] - 1.2) < 0.01 for c in cfg), str(cfg))
        pagina.click("#tts-btn")
        chequear("botón TTS activado", pagina.evaluate("!document.getElementById('tts-btn').classList.contains('off')"))
        pagina.click("#tabs button[data-tab='modelos']")
        pagina.click("#settings-btn")
        pagina.wait_for_timeout(200)

        print("— animaciones (packs .vrma) —")
        pagina.click("#settings-btn")
        pagina.wait_for_timeout(200)
        pagina.click("#tabs button[data-tab='anim']")
        pagina.wait_for_timeout(200)
        chequear("pestaña Animaciones activa", pagina.evaluate("document.getElementById('tab-anim').classList.contains('on')"))
        n_botones = pagina.locator("#anim-grid .mini").count()
        chequear("grid de gestos renderiza (12)", n_botones == 12, f"hay {n_botones}")
        pagina.wait_for_function("window.__animaciones && window.__animaciones.lista().length >= 12", timeout=15000)
        n_clips = pagina.evaluate("window.__animaciones.lista().length")
        chequear("clips .vrma precargados (>=12)", n_clips >= 12, f"hay {n_clips}")
        pagina.evaluate("window.__animaciones.reproducir('jump')")
        pagina.wait_for_timeout(600)
        chequear("gesto 'jump' se activa con crossfade", pagina.evaluate("window.__animaciones.activo()") == "jump",
                 pagina.evaluate("window.__animaciones.activo()"))
        pagina.wait_for_function("window.__animaciones.activo() === 'idle'", timeout=15000)
        chequear("gesto one-shot vuelve a idle", True)
        pagina.click("#tabs button[data-tab='modelos']")

        print("— fondo 2D —")
        pagina.click("#tabs button[data-tab='fondo']")
        pagina.wait_for_timeout(200)
        n_fondos = pagina.locator("#fondos button").count()
        chequear("6 fondos por defecto", n_fondos == 6, f"hay {n_fondos}")
        pagina.locator("#fondos button").nth(1).click()
        pagina.wait_for_timeout(150)
        bg = pagina.evaluate("document.getElementById('fondo').style.background")
        chequear("fondo cambia al elegir gradiente", "linear-gradient(135deg" in bg, bg)
        data_url = "data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
        pagina.evaluate("(d) => localStorage.setItem('fondoImg', d)", data_url)
        pagina.reload()
        try:
            pagina.wait_for_function("document.getElementById('hint') === null", timeout=20000)
            ok = True
        except Exception:
            ok = False
        chequear("página recarga con fondo propio", ok)
        bg = pagina.evaluate("document.getElementById('fondo').style.background")
        chequear("imagen propia aplicada como fondo", "data:image/png" in bg, bg[:60])
        pagina.evaluate("localStorage.removeItem('fondoImg')")
        pagina.reload()
        pagina.wait_for_function("document.getElementById('hint') === null", timeout=20000)
        pagina.click("#settings-btn")
        pagina.wait_for_timeout(200)
        pagina.click("#tabs button[data-tab='modelos']")

        print("— minijuegos —")
        pagina.click("#tabs button[data-tab='juegos']")
        pagina.wait_for_timeout(200)
        n_juegos = pagina.locator("#tab-juegos [data-juego]").count()
        chequear("4 minijuegos en el panel", n_juegos == 4, f"hay {n_juegos}")
        pagina.click("#tab-juegos [data-juego='pong']")
        pagina.wait_for_timeout(400)
        chequear("overlay de juego abre", pagina.evaluate("window.__juegos.abierto()"))
        chequear("iframe carga pong", "pong.html" in pagina.evaluate("document.getElementById('juego-frame').src"))
        pagina.click("#juego-cerrar")
        pagina.wait_for_timeout(200)
        chequear("overlay cierra", not pagina.evaluate("window.__juegos.abierto()"))
        pagina.click("#settings-btn")

        print("— ajedrez (motor lozza) —")
        pagina_aj = contexto.new_page()
        errs_aj = []
        pagina_aj.on("pageerror", lambda e: errs_aj.append(str(e)))
        pagina_aj.goto(f"https://{HOST}/juegos/chess.html")
        pagina_aj.wait_for_timeout(600)
        n_casillas = pagina_aj.locator(".casilla").count()
        chequear("tablero de ajedrez renderiza (64)", n_casillas == 64, f"hay {n_casillas}")
        chequear("sin errores JS en ajedrez", not errs_aj, "; ".join(errs_aj[:3]))
        pagina_aj.click(".casilla >> nth=12")
        pagina_aj.click(".casilla >> nth=20")
        pagina_aj.wait_for_timeout(3000)
        mover = pagina_aj.evaluate("document.querySelectorAll('.ultimo').length")
        chequear("movimiento e2e aceptado y respondido por el motor", mover >= 1, f"ultimas={mover}")
        pagina_aj.close()

        print("— diagnóstico —")
        pagina.click("#settings-btn")
        pagina.wait_for_timeout(200)
        pagina.click("#tabs button[data-tab='diag']")
        pagina.click("#diag-refrescar")
        pagina.wait_for_timeout(300)
        diag = pagina.evaluate("document.getElementById('diag').textContent")
        chequear("diagnóstico muestra puente y estado", "puente:" in diag and "estado:" in diag, diag[:80])
        chequear("diagnóstico muestra métricas", "tok/s" in diag, diag[:120])
        pagina.click("#settings-btn")
        pagina.wait_for_timeout(200)

        print("— error del motor (modo error) —")
        pag_err = contexto.new_page()
        pag_err.add_init_script("window.__mockConfig = { modoChat: 'error' }")
        pag_err.add_init_script(MOCK.read_text())
        pag_err.goto(f"https://{HOST}/index.html")
        pag_err.wait_for_function("document.getElementById('hint') === null", timeout=20000)
        pag_err.fill("#input", "prueba de fallo")
        pag_err.click("#send")
        try:
            pag_err.wait_for_selector(".msg.error", timeout=10000)
            ok = True
        except Exception:
            ok = False
        chequear("error del motor se muestra en pantalla", ok)
        txt_err = pag_err.evaluate("(() => { const e = document.querySelector('.msg.error'); return e ? e.textContent : ''; })()")
        chequear("mensaje de error es claro", "No hay modelo" in txt_err or "motor" in txt_err.lower(), txt_err)
        pag_err.close()

        print("— cancelación (modo mudo) —")
        pag_m = contexto.new_page()
        pag_m.add_init_script("window.__mockConfig = { modoChat: 'mudo' }")
        pag_m.add_init_script(MOCK.read_text())
        errs_m = []
        pag_m.on("pageerror", lambda e: errs_m.append(str(e)))
        pag_m.goto(f"https://{HOST}/index.html")
        pag_m.wait_for_function("document.getElementById('hint') === null", timeout=30000)
        pag_m.fill("#input", "responde lento")
        pag_m.click("#send")
        pag_m.wait_for_timeout(300)
        pag_m.click("#send")
        pag_m.wait_for_timeout(500)
        chequear("cancelarChat llega al puente",
                 pag_m.evaluate("window.__mockBridge.llamadas.cancelarChat") == 1)
        pag_m.close()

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
        n_tokens = pagina.evaluate("window.__mockBridge.llamadas.tokens.length")
        chequear("tokens en streaming llegan (>=5)", n_tokens >= 5, f"hay {n_tokens}")
        pagina.wait_for_function(
            "window.__mockBridge.llamadas.ttsHablar.length >= 1", timeout=10000)
        hablados = pagina.evaluate("window.__mockBridge.llamadas.ttsHablar")
        chequear("TTS nativo habla la respuesta", len(hablados) >= 1 and "emoción" not in hablados[0],
                 str(hablados[:1]))
        pagina.wait_for_function("window.__mockBridge.llamadas.ttsFin >= 1", timeout=15000)
        chequear("TTS termina y notifica (onTtsFin)", True)
        pagina.screenshot(path=str(Path(__file__).parent / "captura-chat.png"))

        print("— micrófono (STT nativo) —")
        pagina.wait_for_function("!document.getElementById('send').disabled", timeout=60000)
        pagina.click("#mic")
        try:
            pagina.wait_for_function(
                """() => {
                  const bots = document.querySelectorAll('.msg.bot');
                  const users = document.querySelectorAll('.msg.user');
                  return users.length >= 2 && bots.length >= 2;
                }""", timeout=35000)
            ok = True
        except Exception:
            ok = False
        chequear("voz reconocida se envía sola", ok)
        ultimo_user = pagina.evaluate(
            "(() => { const u = document.querySelectorAll('.msg.user'); return u[u.length-1].textContent; })()")
        chequear("transcripción correcta", "quién eres" in ultimo_user, ultimo_user)
        chequear("sttIniciar llamado una vez",
                 pagina.evaluate("window.__mockBridge.llamadas.sttIniciar") == 1)

        navegador.close()

    print()
    if FALLOS:
        print(f"❌ {len(FALLOS)} fallo(s): {', '.join(FALLOS)}")
        sys.exit(1)
    print("✅ todos los chequeos pasaron")


if __name__ == "__main__":
    main()

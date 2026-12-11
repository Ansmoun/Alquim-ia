#!/usr/bin/env python3
"""Prueba E2E v4 del WebView del APK (assets/www) con Chrome headless y puente simulado.

Replica el camino de carga del APK: la página se sirve por el host virtual
http://127.0.0.1:<puerto del servidor simulado> mediante interceptación de peticiones (igual que
shouldInterceptRequest en MainActivity.kt), NO por file:// (que bloquea los
módulos ES por CORS en Android WebView).

Cubre la UI v4: navegación por vistas (chat/juegos/ajustes), vista de juego
fullscreen con chat lateral ("jugar con la IA"), fondo propio guardado en el
lado nativo (guardarFondo), los 4 minijuegos, diagnóstico, error de motor,
cancelación, chat con streaming, TTS y STT.

Uso (desde android/):
    python3 webtest/webtest.py

Requiere: pip install playwright && python3 -m playwright install chromium
En el sandbox también exporta LD_LIBRARY_PATH y FONTCONFIG_FILE (ver README.md).
"""
import base64
import http.server
import json
import socketserver
import sys
import tempfile
import threading
import time
from pathlib import Path
from urllib.parse import urlparse

from playwright.sync_api import sync_playwright

ROOT = Path(__file__).resolve().parent.parent / "app" / "src" / "main" / "assets" / "www"
MOCK = Path(__file__).resolve().parent / "mock_bridge.js"
HOST = "127.0.0.1"  # la página se sirve desde el origen del servidor (same-origin)
T = 30000  # timeout generoso: el Chrome headless del sandbox va throttled

PUERTO_CHAT = {"valor": 8741}
FALLOS = []

MIME = {
    "html": "text/html", "js": "text/javascript", "mjs": "text/javascript",
    "css": "text/css", "json": "application/json",
    "vrm": "model/gltf-binary", "vrma": "model/gltf-binary", "glb": "model/gltf-binary",
    "png": "image/png", "jpg": "image/jpeg", "jpeg": "image/jpeg",
    "svg": "image/svg+xml",
}

# PNG 4x4 azul (para probar la subida del fondo propio de punta a punta)
PNG_FONDO = base64.b64decode(
    "iVBORw0KGgoAAAANSUhEUgAAAAQAAAAECAYAAACp8Z5+AAAAE0lEQVR42mNk+M9Qz4ABGBgaGnoCANmsAdU/aYvpAAAAAElFTkSuQmCC"
)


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


# --- llama-server simulado: SSE real en 127.0.0.1:<puerto> -------------------
# La UI nueva habla con el motor por HTTP (fetch + SSE), así que la E2E prueba
# el transporte real contra este servidor, no un atajo del puente.
SOLICITUDES_CHAT = []
MODO_CHAT = {"valor": "ok"}  # ok | error | lento


class ManejadorChat(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.1"

    def log_message(self, *args):
        pass

    def do_GET(self):
        if self.path.startswith("/health"):
            cuerpo = b'{"status":"ok"}'
            self.send_response(200)
            self.send_header("Content-Type", "application/json")
            self.send_header("Content-Length", str(len(cuerpo)))
            self.end_headers()
            self.wfile.write(cuerpo)
        else:
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()

    def do_POST(self):
        if not self.path.startswith("/v1/chat/completions"):
            self.send_response(404)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        largo = int(self.headers.get("Content-Length", 0))
        SOLICITUDES_CHAT.append(json.loads(self.rfile.read(largo) or b"{}"))
        if MODO_CHAT["valor"] == "error":
            self.send_response(503)
            self.send_header("Content-Length", "0")
            self.end_headers()
            return
        self.send_response(200)
        self.send_header("Content-Type", "text/event-stream")
        self.send_header("Cache-Control", "no-store")
        self.send_header("Transfer-Encoding", "chunked")
        self.end_headers()

        piezas = (["[emoción: happy] ", "¡Hola! ", "Soy tu asistente ",
                   "local respondiendo ", "desde el servidor simulado."]
                  if MODO_CHAT["valor"] == "ok"
                  else (["Respuesta ", "lenta ", "para ", "probar ", "la ", "cancelación. "] * 8))
        pausa = 0.15 if MODO_CHAT["valor"] == "ok" else 1.2

        def sse(objeto):
            datos = ("data: " + json.dumps(objeto, ensure_ascii=False) + "\n\n").encode("utf-8")
            self.wfile.write(("%x\r\n" % len(datos)).encode() + datos + b"\r\n")
            self.wfile.flush()

        try:
            for pieza in piezas:
                sse({"choices": [{"delta": {"content": pieza}}]})
                time.sleep(pausa)
            sse({"choices": [{"delta": {}, "finish_reason": "stop"}],
                 "model": "LFM2.5-1.2B-Instruct-Q4_K_M",
                 "timings": {"predicted_n": 18, "predicted_ms": 1500.0,
                             "prompt_n": 42, "cache_n": 17}})
            fin = b"data: [DONE]\n\n"
            self.wfile.write(("%x\r\n" % len(fin)).encode() + fin + b"\r\n")
            self.wfile.write(b"0\r\n\r\n")
            self.wfile.flush()
        except (BrokenPipeError, ConnectionResetError):
            pass  # la UI canceló (AbortController): esperado


def servir_chat_mock():
    srv = http.server.ThreadingHTTPServer(("127.0.0.1", 0), ManejadorChat)
    threading.Thread(target=srv.serve_forever, daemon=True).start()
    return srv.server_address[1]


def interceptar(route):
    ruta = urlparse(route.request.url).path.lstrip("/")
    if ruta.startswith("v1/") or ruta == "health":
        route.continue_()  # el API pasa al servidor simulado (same-origin)
        return
    if ruta == "favicon.ico":
        route.fulfill(status=204, body="")
        return
    archivo = ROOT / ruta
    if not ruta or ".." in ruta or not archivo.is_file():
        route.fulfill(status=404, body="no encontrado")
        return
    mime = MIME.get(archivo.suffix.lstrip("."), "application/octet-stream")
    route.fulfill(status=200, body=archivo.read_bytes(), content_type=mime)


def esperar_avatar(pagina, timeout=T):
    pagina.wait_for_function("document.getElementById('hint') === null", timeout=timeout)


def abrir_pagina(contexto, errores_js=None, config=None):
    pag = contexto.new_page()
    if errores_js is not None:
        pag.on("pageerror", lambda e: errores_js.append(str(e)))
        pag.on("console", lambda m: errores_js.append("console: " + m.text)
               if m.type == "error" and "Failed to load resource" not in m.text else None)
    if config:
        pag.add_init_script(f"window.__mockConfig = {config}")
    pag.add_init_script(f"window.__mockPuerto = {PUERTO_CHAT['valor']}")
    pag.add_init_script(MOCK.read_text())
    return pag


def main():
    png_tmp = Path(tempfile.gettempdir()) / "webtest-fondo.png"
    png_tmp.write_bytes(PNG_FONDO)

    with sync_playwright() as p:
        navegador = p.chromium.launch(headless=True)
        contexto = navegador.new_context(viewport={"width": 412, "height": 915})
        contexto.route(f"http://{HOST}:**/**", interceptar)
        puerto_chat = servir_chat_mock()
        PUERTO_CHAT["valor"] = puerto_chat
        errores_js = []
        pagina = abrir_pagina(contexto, errores_js)

        print("— carga inicial (host virtual appassets.local) —")
        pagina.goto(f"http://{HOST}:{PUERTO_CHAT['valor']}/index.html")
        try:
            esperar_avatar(pagina)
            cargado = True
        except Exception:
            cargado = False
        hint = pagina.locator("#hint").text_content() if pagina.locator("#hint").count() else "(eliminado)"
        chequear("avatar cargado (hint desaparece)", cargado, hint)
        chequear("sin errores JS", not errores_js, "; ".join(errores_js[:3]))
        pagina.wait_for_timeout(400)
        estado = pagina.evaluate("document.getElementById('status-text').textContent")
        chequear("motor 'listo' vía window.onEngineStatus", estado == "motor listo", estado)
        chequear("puente mock es 5.0.0",
                 pagina.evaluate("Android.version()") == "5.0.0-mock",
                 pagina.evaluate("Android.version()"))
        pagina.screenshot(path=str(Path(__file__).parent / "captura-avatar.png"))

        print("— navegación por vistas (v4) —")
        chequear("vista inicial es chat", pagina.evaluate("window.__vistas.actual()") == "chat")
        pagina.click("#nav button[data-vista='juegos']")
        pagina.wait_for_timeout(400)
        chequear("vista juegos activa", pagina.evaluate("window.__vistas.actual()") == "juegos")
        chequear("clase 'on' puesta en la vista",
                 pagina.evaluate("document.getElementById('vista-juegos').classList.contains('on')"))
        n_tarjetas = pagina.locator("#vista-juegos .tarjeta-juego").count()
        chequear("4 tarjetas de juego", n_tarjetas == 4, f"hay {n_tarjetas}")
        pagina.click("#nav button[data-vista='chat']")
        pagina.wait_for_timeout(300)
        chequear("vuelta a chat", pagina.evaluate("window.__vistas.actual()") == "chat")

        print("— panel de ajustes (vista) —")
        pagina.click("#nav button[data-vista='ajustes']")
        pagina.wait_for_timeout(400)
        chequear("vista ajustes activa", pagina.evaluate("window.__vistas.actual()") == "ajustes")
        n_modelos = pagina.locator("#lista-modelos .model").count()
        chequear("lista de modelos renderiza (2)", n_modelos == 2, f"hay {n_modelos}")

        print("— voces (M2) —")
        pagina.click("#tabs button[data-tab='voz']")
        pagina.wait_for_timeout(300)
        pagina.wait_for_function(
            "document.querySelectorAll('#voz-select option').length >= 2", timeout=T)
        n_voces = pagina.locator("#voz-select option").count()
        chequear("selector de voces poblado (2)", n_voces == 2, f"hay {n_voces}")
        pagina.select_option("#voz-select", "es-us-x-apa-network")
        pagina.wait_for_timeout(200)
        cfg = pagina.evaluate("window.__mockBridge.llamadas.ttsConfigurar")
        chequear("ttsConfigurar llega al puente con voz elegida",
                 len(cfg) >= 1 and cfg[-1][0] == 'es-us-x-apa-network', str(cfg[-1:]))
        pagina.fill("#voz-rate", "1.2")
        pagina.dispatch_event("#voz-rate", "input")
        pagina.wait_for_timeout(150)
        cfg = pagina.evaluate("window.__mockBridge.llamadas.ttsConfigurar")
        chequear("velocidad 1.2 aplicada", any(abs(c[1] - 1.2) < 0.01 for c in cfg), str(cfg))
        pagina.click("#tts-btn")
        chequear("botón TTS activado",
                 pagina.evaluate("!document.getElementById('tts-btn').classList.contains('off')"))

        print("— animaciones (packs .vrma) —")
        pagina.click("#tabs button[data-tab='anim']")
        pagina.wait_for_timeout(300)
        chequear("pestaña Animaciones activa",
                 pagina.evaluate("document.getElementById('tab-anim').classList.contains('on')"))
        n_botones = pagina.locator("#anim-grid .mini").count()
        chequear("grid de gestos renderiza (11)", n_botones == 11, f"hay {n_botones}")
        pagina.wait_for_function(
            "window.__animaciones && window.__animaciones.lista().length >= 11", timeout=T)
        n_clips = pagina.evaluate("window.__animaciones.lista().length")
        chequear("clips .vrma precargados (>=11)", n_clips >= 11, f"hay {n_clips}")
        pagina.evaluate("window.__animaciones.reproducir('jump')")
        pagina.wait_for_timeout(600)
        chequear("gesto 'jump' se activa con crossfade",
                 pagina.evaluate("window.__animaciones.activo()") == "jump",
                 pagina.evaluate("window.__animaciones.activo()"))
        pagina.wait_for_function("window.__animaciones.activo() === 'idle'", timeout=T)
        chequear("gesto one-shot vuelve a idle", True)

        print("— fondo 2D —")
        pagina.click("#tabs button[data-tab='fondo']")
        pagina.wait_for_timeout(300)
        n_fondos = pagina.locator("#fondos button").count()
        chequear("6 fondos por defecto", n_fondos == 6, f"hay {n_fondos}")
        pagina.locator("#fondos button").nth(1).click()
        pagina.wait_for_timeout(200)
        bg = pagina.evaluate("document.getElementById('fondo').style.background")
        chequear("fondo cambia al elegir gradiente", "linear-gradient(135deg" in bg, bg)
        pagina.evaluate("window.__mockBridge.llamadas.guardarFondo = []; window.__mockBridge.llamadas.quitarFondo = 0")
        pagina.set_input_files("#fondo-img", str(png_tmp))
        try:
            pagina.wait_for_function(
                "window.__mockBridge.llamadas.guardarFondo.length >= 1", timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("guardarFondo llega al puente nativo", ok)
        url_fondo = pagina.evaluate("localStorage.getItem('fondoUrl')")
        chequear("fondoUrl apunta al archivo nativo", url_fondo == "/fondo-usuario.jpg",
                 str(url_fondo))
        bg = pagina.evaluate("document.getElementById('fondo').style.background")
        chequear("imagen propia aplicada como fondo", "/fondo-usuario.jpg" in bg, bg[:80])
        toast_on = pagina.evaluate("document.getElementById('toast').classList.contains('on')")
        chequear("toast de confirmación visible", toast_on)
        pagina.evaluate("localStorage.removeItem('fondoUrl')")
        pagina.evaluate("localStorage.setItem('fondo', 'grad1')")
        pagina.wait_for_timeout(100)

        print("— minijuegos: abrir con la IA (v4) —")
        pagina.click("#nav button[data-vista='juegos']")
        pagina.wait_for_timeout(400)
        pagina.click(".tarjeta-juego[data-juego='pong']")
        try:
            pagina.wait_for_function("window.__juegos.abierto()", timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("vista de juego abre (fullscreen)", ok)
        src_iframe = pagina.evaluate("document.getElementById('juego-frame').src")
        chequear("iframe carga pong", "pong.html" in src_iframe, src_iframe)
        try:
            pagina.wait_for_function("window.__juegos.eventos() >= 1", timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("juego emite evento 'inicio' al puente (postMessage)", ok,
                 f"eventos={pagina.evaluate('window.__juegos.eventos()')}")
        drawer = pagina.evaluate(
            "getComputedStyle(document.getElementById('juego-chat')).display")
        chequear("chat lateral del juego visible por defecto", drawer == "flex", drawer)

        print("— hablar con la IA durante el juego —")
        pagina.fill("#input-juego", "¿cómo vamos en la partida?")
        pagina.click("#send-juego")
        try:
            pagina.wait_for_function(
                """() => {
                  const bots = document.querySelectorAll('#mensajes-juego .msg.bot');
                  return bots.length >= 1 && bots[bots.length-1].textContent.length > 3;
                }""", timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("respuesta de la IA en el chat del juego", ok)
        n_ev = pagina.evaluate("window.__juegos.eventos()")
        chequear("eventos del juego contados (>=1)", n_ev >= 1, f"hay {n_ev}")
        pagina.click("#juego-volver")
        pagina.wait_for_timeout(600)
        chequear("vista de juego cierra", not pagina.evaluate("window.__juegos.abierto()"))
        iframe_src = pagina.evaluate("document.getElementById('juego-frame').src")
        chequear("iframe descargado al cerrar", iframe_src in ("about:blank", ""), iframe_src)

        print("— abrir los otros 3 juegos desde las tarjetas —")
        for juego, marca in [("ajedrez", "ajedrez.html"), ("poker", "poker.html"), ("ludo", "ludo.html")]:
            pagina.click(f".tarjeta-juego[data-juego='{juego}']")
            try:
                pagina.wait_for_function("window.__juegos.abierto()", timeout=T)
                ok = True
            except Exception:
                ok = False
            chequear(f"abre {juego}", ok)
            src = pagina.evaluate("document.getElementById('juego-frame').src")
            chequear(f"iframe de {juego} correcto", marca in src, src)
            pagina.click("#juego-volver")
            pagina.wait_for_timeout(500)
        chequear("sin errores JS tras recorrer juegos", not errores_js, "; ".join(errores_js[:3]))

        print("— diagnóstico —")
        pagina.click("#nav button[data-vista='ajustes']")
        pagina.wait_for_timeout(400)
        pagina.click("#tabs button[data-tab='diag']")
        pagina.click("#diag-refrescar")
        pagina.wait_for_timeout(400)
        diag = pagina.evaluate("document.getElementById('diag').textContent")
        chequear("diagnóstico muestra puente y estado", "puente:" in diag and "estado:" in diag, diag[:80])
        chequear("diagnóstico muestra métricas", "tok/s" in diag, diag[:120])

        print("— error del servidor (HTTP 503) —")
        errores_err = []
        MODO_CHAT["valor"] = "error"
        pag_err = abrir_pagina(contexto, errores_err)
        pag_err.goto(f"http://{HOST}:{PUERTO_CHAT['valor']}/index.html")
        esperar_avatar(pag_err)
        pag_err.fill("#input", "prueba de fallo")
        pag_err.click("#send")
        try:
            pag_err.wait_for_selector(".msg.error", timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("error del servidor se muestra en pantalla", ok)
        txt_err = pag_err.evaluate(
            "(() => { const e = document.querySelector('.msg.error'); return e ? e.textContent : ''; })()")
        chequear("mensaje de error es claro", "servidor" in txt_err.lower() or "error" in txt_err.lower(), txt_err)
        pag_err.close()
        MODO_CHAT["valor"] = "ok"

        print("— cancelación (respuesta lenta + AbortController) —")
        MODO_CHAT["valor"] = "lento"
        pag_m = abrir_pagina(contexto)
        pag_m.goto(f"http://{HOST}:{PUERTO_CHAT['valor']}/index.html")
        esperar_avatar(pag_m, timeout=T)
        pag_m.fill("#input", "responde lento")
        pag_m.click("#send")
        pag_m.wait_for_timeout(600)
        pag_m.click("#send")
        try:
            pag_m.wait_for_function(
                "document.getElementById('send').innerHTML.includes('<svg')", timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("segundo click cancela y la UI se recupera", ok)
        parcial = pag_m.evaluate(
            "(() => { const b = document.querySelectorAll('#messages .msg.bot');"
            "return b.length ? b[b.length-1].textContent : ''; })()")
        chequear("texto parcial conservado al cancelar", len(parcial) > 0, parcial[:60])
        pag_m.close()
        MODO_CHAT["valor"] = "ok"

        print("— chat —")
        pagina.click("#nav button[data-vista='chat']")
        pagina.wait_for_timeout(300)
        pagina.fill("#input", "hola, ¿quién eres?")
        pagina.click("#send")
        try:
            pagina.wait_for_function(
                """() => {
                  const bots = document.querySelectorAll('#messages .msg.bot');
                  if (!bots.length) return false;
                  const t = bots[bots.length-1].textContent;
                  return t !== '…' && t.length > 3 && !t.startsWith('⚠️');
                }""", timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("respuesta del bot llega", ok)
        if ok:
            ultimo = pagina.evaluate(
                "(() => { const b = document.querySelectorAll('#messages .msg.bot'); return b[b.length-1].textContent; })()")
            chequear("etiqueta de emoción removida del texto", "[emoción" not in ultimo, ultimo)
            print(f"    texto bot: {ultimo[:70]}")
        chequear("petición HTTP al servidor con system+user",
                 len(SOLICITUDES_CHAT) >= 1
                 and SOLICITUDES_CHAT[-1]["messages"][0]["role"] == "system",
                 f"{len(SOLICITUDES_CHAT)} peticiones")
        sistema = SOLICITUDES_CHAT[-1]["messages"][0]["content"]
        chequear("la fecha NO se inyecta si no se pregunta (fix coherencia)",
                 "Hoy es" not in sistema, sistema[:120])
        chequear("system prompt viene de la config (no hardcodeado)",
                 "Aria" in sistema, sistema[:80])
        n_metricas = pagina.evaluate("document.querySelectorAll('#messages .metricas').length")
        pagina.fill("#input", "¿qué día es hoy?")
        pagina.click("#send")
        try:
            pagina.wait_for_function(
                f"() => document.querySelectorAll('#messages .metricas').length >= {n_metricas + 1}",
                timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("segunda respuesta llega", ok)
        chequear("la fecha SÍ se inyecta cuando se pregunta",
                 len(SOLICITUDES_CHAT) >= 1
                 and "Hoy es" in SOLICITUDES_CHAT[-1]["messages"][0]["content"],
                 SOLICITUDES_CHAT[-1]["messages"][0]["content"][:120])
        chequear("métricas tok/s visibles bajo la respuesta",
                 pagina.evaluate(
                     "(() => { const m = document.querySelectorAll('#messages .metricas');"
                     "return m.length >= 1 && m[m.length-1].textContent.includes('tok/s'); })()"))
        pagina.wait_for_function(
            "window.__mockBridge.llamadas.ttsHablar.length >= 1", timeout=T)
        hablados = pagina.evaluate("window.__mockBridge.llamadas.ttsHablar")
        chequear("TTS nativo habla la respuesta",
                 len(hablados) >= 1 and "emoción" not in hablados[0], str(hablados[:1]))
        pagina.wait_for_function("window.__mockBridge.llamadas.ttsFin >= 1", timeout=T)
        chequear("TTS termina y notifica (onTtsFin)", True)
        pagina.screenshot(path=str(Path(__file__).parent / "captura-chat.png"))

        print("— micrófono (STT nativo) —")
        pagina.wait_for_function("!document.getElementById('send').disabled", timeout=60000)
        pagina.click("#mic")
        try:
            pagina.wait_for_function(
                """() => {
                  const bots = document.querySelectorAll('#messages .msg.bot');
                  const users = document.querySelectorAll('#messages .msg.user');
                  return users.length >= 2 && bots.length >= 2;
                }""", timeout=35000)
            ok = True
        except Exception:
            ok = False
        chequear("voz reconocida se envía sola", ok)
        ultimo_user = pagina.evaluate(
            "(() => { const u = document.querySelectorAll('#messages .msg.user'); return u[u.length-1].textContent; })()")
        chequear("transcripción correcta", "quién eres" in ultimo_user, ultimo_user)
        chequear("sttIniciar llamado una vez",
                 pagina.evaluate("window.__mockBridge.llamadas.sttIniciar") == 1)

        print("— ajedrez directo (lozza v9 en Worker) —")
        pagina_aj = contexto.new_page()
        errs_aj = []
        pagina_aj.on("pageerror", lambda e: errs_aj.append(str(e)))
        pagina_aj.goto(f"http://{HOST}:{PUERTO_CHAT['valor']}/juegos/ajedrez.html")
        pagina_aj.wait_for_timeout(800)
        n_casillas = pagina_aj.locator(".casilla").count()
        chequear("tablero de ajedrez renderiza (64)", n_casillas == 64, f"hay {n_casillas}")
        chequear("sin errores JS en ajedrez", not errs_aj, "; ".join(errs_aj[:3]))
        pagina_aj.click(".casilla >> nth=52")
        pagina_aj.click(".casilla >> nth=36")
        try:
            pagina_aj.wait_for_function(
                "typeof pensando !== 'undefined' && pensando === false && document.querySelectorAll('.ultimo').length >= 2",
                timeout=T)
            ok = True
        except Exception:
            ok = False
        chequear("movimiento e2e aceptado y respondido por lozza", ok)
        pagina_aj.close()

        print("— ludo directo —")
        pagina_ld = contexto.new_page()
        errs_ld = []
        pagina_ld.on("pageerror", lambda e: errs_ld.append(str(e)))
        pagina_ld.goto(f"http://{HOST}:{PUERTO_CHAT['valor']}/juegos/ludo.html")
        pagina_ld.wait_for_timeout(800)
        n_fichas = pagina_ld.locator(".ficha").count()
        chequear("8 fichas de ludo renderizan", n_fichas == 8, f"hay {n_fichas}")
        chequear("dado activo al empezar",
                 pagina_ld.evaluate("!document.getElementById('dado').disabled"))
        pagina_ld.click("#dado")
        pagina_ld.wait_for_timeout(800)
        estado_ld = pagina_ld.evaluate("document.getElementById('estado').textContent")
        chequear("tirada del dado procesada", len(estado_ld) > 5, estado_ld)
        chequear("sin errores JS en ludo", not errs_ld, "; ".join(errs_ld[:3]))
        pagina_ld.close()

        print("— poker directo —")
        pagina_pk = contexto.new_page()
        errs_pk = []
        pagina_pk.on("pageerror", lambda e: errs_pk.append(str(e)))
        pagina_pk.goto(f"http://{HOST}:{PUERTO_CHAT['valor']}/juegos/poker.html")
        pagina_pk.wait_for_timeout(600)
        pagina_pk.click("#b-repartir")
        pagina_pk.wait_for_timeout(600)
        n_cartas = pagina_pk.locator("#cartas-tu .carta").count()
        chequear("mano de 5 cartas repartida", n_cartas == 5, f"hay {n_cartas}")
        mano_txt = pagina_pk.evaluate("document.getElementById('mano-tu').textContent")
        botones = pagina_pk.evaluate(
            "['b-cambiar','b-pasar','b-subir','b-abandonar'].filter(i => document.getElementById(i).style.display !== 'none').length")
        chequear("botones de cambio/apuesta visibles tras repartir", botones >= 2, f"hay {botones}")
        pagina_pk.click("#b-pasar")
        pagina_pk.wait_for_timeout(700)
        mano_txt = pagina_pk.evaluate("document.getElementById('mano-tu').textContent")
        chequear("nombre de la mano visible tras el pase", len(mano_txt) > 3, mano_txt)
        botones2 = pagina_pk.evaluate(
            "['b-subir','b-igualar','b-abandonar','b-repartir'].filter(i => document.getElementById(i).style.display !== 'none').length")
        chequear("ronda de apuestas o showdown tras el pase", botones2 >= 1, f"hay {botones2}")
        chequear("sin errores JS en poker", not errs_pk, "; ".join(errs_pk[:3]))
        pagina_pk.close()

        print("— pong directo —")
        pagina_pg = contexto.new_page()
        errs_pg = []
        pagina_pg.on("pageerror", lambda e: errs_pg.append(str(e)))
        pagina_pg.goto(f"http://{HOST}:{PUERTO_CHAT['valor']}/juegos/pong.html")
        pagina_pg.wait_for_timeout(800)
        chequear("canvas de pong renderiza",
                 pagina_pg.evaluate("document.getElementById('c').width > 0"))
        w = pagina_pg.evaluate("document.getElementById('c').getBoundingClientRect().width")
        h = pagina_pg.evaluate("document.getElementById('c').getBoundingClientRect().height")
        chequear("orientación vertical (alto > ancho)", h > w, f"{w:.0f}x{h:.0f}")
        chequear("sin errores JS en pong", not errs_pg, "; ".join(errs_pg[:3]))
        pagina_pg.close()

        navegador.close()

    print()
    if FALLOS:
        print(f"❌ {len(FALLOS)} fallo(s): {', '.join(FALLOS)}")
        sys.exit(1)
    print("✅ todos los chequeos pasaron")


if __name__ == "__main__":
    main()

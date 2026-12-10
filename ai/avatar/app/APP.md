# 📱 App del avatar — IA local con cara

Aplicación web (WebView) que corre **en el propio teléfono**: avatar 3D VRM +
chat contra el motor llama.cpp en localhost. Sin servidores externos, sin nube.

## Qué hace

- Renderiza `AvatarSample_A.vrm` con animación idle (`idle.vrma`) a 60 fps (three.js + @pixiv/three-vrm).
- Chat en español contra el motor en `127.0.0.1:8080` (endpoint configurable).
- El modelo etiqueta emoción (`[emoción: happy]`) y la app la aplica al avatar con transición suave; también entiende las etiquetas en español (feliz, triste, enojado, relajado, sorprendido).
- Voz: TTS del sistema Android (`speechSynthesis`, es-ES) con labio-sync básico; entrada por micrófono si el navegador la soporta.
- Parpadeo automático y boca animada mientras habla.
- Configuración persistente (endpoint/modelo/TTS) en `localStorage`.

## Archivos necesarios (3, en la misma carpeta)

| Archivo | De dónde |
|---|---|
| `index.html` | Este repo (`ai/avatar/app/index.html`) |
| `AvatarSample_A.vrm` | Este repo (`ai/avatar/AvatarSample_A.vrm`, ~15 MB) |
| `idle.vrma` | Este repo (`ai/avatar/idle.vrma`) |

## Instalación en el teléfono (Termux)

```bash
mkdir -p ~/www
# copia los 3 archivos a ~/www/ (descárgalos del repo con el navegador
# y pásalos a ~/www con el truco que ya conoces:
#   su -c 'cat /data/media/0/Download/archivo' > ~/www/archivo )

# arranca el servidor de archivos estáticos:
cd ~/www && python -m http.server 8000
```

Con el motor en otro lado (o en la misma sesión de Termux):

```bash
llama-server -m <modelo>.gguf -c 8192 -t 4 -ngl 0 -nr --metrics --port 8080 &
termux-wake-lock
```

Abre **Chrome** en el teléfono: `http://127.0.0.1:8000`

- El punto de estado arriba a la izquierda debe ponerse verde ("motor conectado").
- ⚙ (arriba a la derecha): endpoint, modelo y TTS. Para multi-modelo: 8080 cerebro
  (Qwen3.5-4B), 8081 coordinador (LFM2.5), 8082 chat (Granite).

## Notas

- La página es HTTP y el motor también: sin problemas de contenido mixto, todo es localhost.
- Las librerías (three.js, three-vrm) se cargan de CDN la primera vez: la app
  necesita internet **solo para el primer arranque** (y se cachea después).
  Si quieres 100% offline desde el primer segundo, descarga los 3 módulos de
  jsdelivr a `~/www/lib/` y cambia el importmap a rutas locales.
- Piper (TTS local con labio-sync por RMS) queda como mejora posterior; el TTS
  del sistema funciona hoy y no consume RAM del motor.
- RAM: el avatar es liviano (~100 MB), pero recuerda no correr dos modelos
  grandes a la vez — regla de `ai/v2/README.md`.

## Empaquetar como APK (después)

Cuando la app esté a gusto, el mismo HTML se envuelve en un WebView APK mínimo
(iframe a `http://127.0.0.1:8000` o embebido) — con el root ya puedes mantener
`llama-server` vivo en segundo plano para que la app siempre tenga motor.

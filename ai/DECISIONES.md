# 🧾 DECISIONES.md — Registro de decisiones y fallos (app IA local, spes)

> Registro vivo de la construcción de la app agéntica local para el Redmi Note 11
> ("spes", SD680, crDroid 9.36 + microG, rooteado). Complementa `PRODUCTO.md`
> (visión de producto) y `DIARY.md` (bitácora root/ROM).
> Regla de trabajo permanente: **siempre en `main`, push directo, sin PRs**.

---

## 1. Decisiones tomadas (cronológico)

### D01 — Probar en Termux antes de la app (2026-12)
- llama.cpp v1.1.1 (paquete de Termux) como prueba de viabilidad del hardware.
- Modelo de referencia: **LFM2.5-1.2B-Instruct Q4_K_M** (0.73 GB).
- Flags validados en el teléfono: `llama-server -m <gguf> -c 4096 -t 4 -ngl 0 -nr --port 8080`
  (`-nr` = `--no-repack`, necesario en SD680 por no tener ARMv8.2; `-ngl 0` porque
  sin GPU utilizable).
- **Resultado medido**: ~12.2–12.5 tok/s de generación, ~16.8–17.5 tok/s de prompt.
  RAM del proceso: ~820 MB RES (14.5 % de 5.6 GB). El modelo es viable.

### D02 — Arquitectura: app Android nativa (Kotlin) + llama.cpp JNI + WebView (2026-12)
- **Kotlin** compilado a bytecode JVM/Dex como cualquier app Android; no es
  interpretado: el runtime ART (incluido en Android) hace JIT/AOT, sin JVM
  pesada aparte. La app completa pesa ~30 MB.
- **llama.cpp como librería JNI** (`libspes-llama.so`, arm64-v8a): el motor corre
  en el proceso de la app, sin depender de Termux.
- **WebView** para la UI con avatar VRM (three.js) porque el render 3D/gestos ya
  tiene ecosistema hecho; el puente nativo expone motor, voz y modelos por
  `@JavascriptInterface`.
- Assets servidos por host virtual `https://appassets.local`
  (interceptación en `shouldInterceptRequest`); **nunca `file://`** porque bloquea
  módulos ES por CORS.

### D03 — Restricción de RAM: un modelo grande a la vez (2026-12)
- ~5.8 GB RAM totales, ~1–1.5 GB realmente libres. Un solo modelo grande
  residente; un coordinador ligero podría convivir, pero se gestiona desde el
  registry (rol cerebro/chat/agente) con descarga del anterior antes de cargar.

### D04 — Modelos elegidos (2026-12)
- **LFM2.5-1.2B-Instruct Q4_K_M** (0.73 GB): chat principal. Elegido sobre
  Qwen3.5-4B porque ese necesita ~2.7 GB y queda sin margen; granite-4.1-3b
  Q4_K_M (2.1 GB) se importa como segunda opción para pruebas.
- Nota: el modelo no "sabe" la fecha actual; si pregunta "qué día es hoy",
  responde con su fecha de entrenamiento. Solución: inyectar la fecha en el
  system prompt (hecho en `construirPrompt`).
- **Visión (aprobado)**: **LFM2.5-VL-450M-GGUF**
  (https://huggingface.co/LiquidAI/LFM2.5-VL-450M-GGUF) — Q4_K_M 229 MB + `mmproj`
  ~130 MB (ambos obligatorios). Requiere integrar **mtmd** (API multimodal de
  llama.cpp) en el JNI. Alternativa mayor descartada por RAM: Qwen2.5-VL-3B (~2.1 GB).

### D05 — Agentismo y seguridad (2026-12)
- mini-agente ReAct en Termux (`ai/agent/mini-agent.py`) con herramientas
  read/ls/shell; **dry-run** para inspección. Pendiente de portar a la app con
  lista blanca de comandos y prohibiciones (rm -rf, dd, mkfs, chmod de sistema,
  etc.) para que no pueda dañar el sistema por accidente.

### D06 — Anti-caché del WebView (v3, 2026-12-11)
- **Causa raíz sospechada** de "veo la app vieja / no responde": las respuestas
  interceptadas no mandaban `Cache-Control` y el WebView cacheaba assets.
- v3: `LOAD_NO_CACHE`, cabecera `Cache-Control: no-store, no-cache, must-revalidate`,
  `loadUrl(...?v=$VERSION_PUENTE)` (bump de versión = invalidación forzada).
- MIME corregido: `.vrma/.vrm/.glb` → `model/gltf-binary` (antes caían a
  `application/octet-stream` y three.js no podía cargarlas).

### D07 — Streaming y cancelación token a token (v3)
- JNI reescrito: callback JNI estático (`LlamaEngine.reportToken`) reporta cada
  token; Kotlin lo puentea a JS (`window.onChatToken`); la UI pinta el texto
  mientras se genera y muestra botón ✕ de cancelación.
- Cancelación: `std::atomic<bool>` en C++ chequeada por token, expuesta como
  `LlamaEngine.cancelar()` y `Android.cancelarChat()` en JS.
- Métricas por respuesta (tokens, ms, tok/s) visibles en la pestaña Diag.

### D08 — Animaciones sin T-pose (v3)
- Causa: se intentaba `fadeOut/fadeIn` con un action de idle no creado
  (`idleAction` null → crash JS `Cannot read properties of null (reading 'reset')`).
- v3: `activarIdle()` crea `idleAction` si falta; fades estándar de three.js;
  `gestoTimer` (clip.duration + 700 ms) fuerza el retorno a idle;
  watchdog cada 2 s re-levanta el idle si su peso baja de 0.9.

### D09 — Carga perezosa de la librería nativa (v3)
- `System.loadLibrary("spes-llama")` en el `init` del object hacía que cualquier
  toque a `LlamaEngine` (ahora también en `onCreate`) reviente si la .so no
  está (p. ej. Robolectric en JVM). Ahora `LlamaEngine.cargar()` intenta la carga
  una vez, con catch; los tests unitarios vuelven a pasar sin tocar el teléfono.

### D12 — Causa raíz de "la IA nunca responde" (F20, 2026-12-11)
Investigación completa de la cadena JS → puente → JNI → callback para el síntoma
"3 puntos animados para siempre, sin respuesta ni error". Causas demostradas en
código:
1. **Bug JNI (crítico)**: `reportar_token` llamaba `CallStaticVoidMethod` con **un
   solo argumento** para `reportToken(String id, String pieza)`, que exige **dos**.
   JNI leía el `id` de un registro con basura → comportamiento indefinido: o los
   tokens llegaban sin `id` y `onChatToken` los descartaba todos
   (`streaming.id !== json.id`), o el callback moría a mitad de generación y el
   resultado final nunca volvía al WebView. **Este es el mecanismo exacto del
   síntoma: el texto se generaba pero nunca cruzaba al UI.**
2. **Plantilla de prompt equivocada**: se hardcodeaba ChatML (`<|im_start|>`) para
   todos los modelos. LFM2.5 usa su propio formato (`<|startoftext|>user\n…\nassistant`)   y Granite el suyo → texto degenerado o EOG inmediato.
3. **Sin diagnóstico de etapas ni techo**: si la generación se colgaba, el UI se
   quedaba en "escribiendo…" para siempre.

Correcciones:
- JNI: los 2 argumentos siempre; `ExceptionCheck` tras el callback.
- El prompt se construye ahora en C++ con `llama_chat_apply_template` usando la
  plantilla Jinja **embebida en el propio GGUF** (igual que llama-server), con
  fallback LFM2 (`<|startoftext|>`) y ChatML. La plantilla usada queda registrada
  en la respuesta (`"plantilla": modelo|lfm2|chatml`) y en el Diag.
- Watchdog nativo de 180 s → error claro en vez de puntos infinitos.
- Telemetría: `primer_ms` (latencia del primer token) en la respuesta y en Diag;
  si vuelve a fallar, Diag mostrará exactamente en qué etapa se detiene.
- Robolectric: contrato del callback de tokens (id+pieza) como test.

### D11 — v4: interfaz por vistas + "jugar con la IA" (2026-12-11)
- **Interfaz** (referencias Oshikoi/PocketPal): navegación inferior fija con 3
  vistas (Chat / Juegos / Ajustes) y transición lateral animada; la vista de
  juego es fullscreen con el iframe del juego y un **chat lateral plegable**
  para hablar con la IA durante la partida.
- **Jugar con la IA (F18)**: cada juego publica eventos (`inicio`, `punto_tu`,
  `captura_ia`, `ganaste`, …) por `postMessage` al padre; index.html los traduce
  a emoción + gesto + frase (plantilla local) o comentario generado por el LLM
  con el resumen de la partida (throttle 1,8 s para no saturar el modelo).
- **Fondo propio (F13)**: la imagen se reescala a 1080 px en el WebView (canvas
  → JPEG), se guarda **en el lado nativo** (`guardarFondo(dataUrl)` →
  `filesDir/fondo-usuario.jpg`, devuelta por el host virtual) y se recuerda en
  localStorage; botón para quitarla.
- **Ajedrez (F15)**: el motor lozza del repo era la **build dev** (sin pesos
  NNUE): llama `fs.readFileSync` al inicializar y crashea en cualquier navegador
  — esa era la causa real del error, no el Worker. Se reemplazó por la **release
  v9.0** (pesos embebidos, MIT) corriendo en un Web Worker clásico same-origin
  (`new Worker('./lozza.js')`, sin blob).
- **Pong (F17)**: vertical (paleta abajo, primera a 5), power-ups (paleta
  grande/pequeña, velocidad), marcador con Aria arriba.
- **Poker (F14)**: 5-cartas draw con descarte de la IA según su mano, apuestas
  (subir/igualar/retirarse), faroles ocasionales y showdown con nombres de mano.
- **Ludo (F16)**: tablero completo (cruce 15×15), 2 jugadores con 4 fichas,
  dado real, capturas, casa y meta; tirada y movimiento por toques.
- **Test**: webtest.py v4 (≈50 chequeos) cubre vistas, chat en juego, fondo
  nativo, los 4 juegos (directo e iframe), lozza respondiendo a e2→e4, error de
  motor, cancelación, streaming, TTS y STT.

### D10 — Memoria persistente (propuesta, pendiente de OK)
- **Rechazado**: carpeta con `.txt` planos (frágil, sin estructura, sin
  recuperación).
- **Propuesta (100 % offline, SQLite via Kotlin, sin dependencias)**:
  1. `perfil` — clave/valor con datos fijos del usuario (nombre, gustos,
     preferencias), editable desde la UI (pestaña Memoria).
  2. `episodios` — hechos y momentos de conversaciones con timestamp e
     importancia; la propia IA decide qué guardar tras cada chat (prompt
     extractor) y los condensa.
  3. Recuperación semántica local (mini-RAG): búsqueda por palabras clave/TF-IDF
     primero; opcionalmente un modelo de embeddings GGUF pequeño (bge-micro,
     ~30 MB) vía JNI para similitud vectorial. Los recuerdos relevantes se
     inyectan en el system prompt de cada conversación.

### D13 — Patrón de plantillas adoptado de las apps OSS (v4.2, 2026-12-11)

**Mandato del usuario**: dejar de intuir; analizar cómo lo resuelven las apps
Android de IA local de código abierto; eliminar el parser/fallbacks por modelo
(viola la condición data-driven de no recompilar al agregar modelos).

**Análisis del código real de los proyectos de referencia**:

1. **llama-server (llama.cpp)** — el camino contra el que se comparó todo:
   `common_chat_templates_init(model, "")` lee `tokenizer.chat_template` del GGUF
   y `common_chat_templates_apply(tmpls, inputs)` con `use_jinja = true` lo
   renderiza con el **motor Jinja real de llama.cpp** (`common/jinja`). Tokeniza
   el prompt renderizado con `common_tokenize(vocab, prompt, add_special=false,
   parse_special=true)` (tools/server/server-chat.cpp:820). Cero código por modelo.
2. **Ejemplo oficial llama.cpp/examples/llama.android** (JNI `ai_chat.cpp`):
   `common_chat_templates_init` + `common_chat_format_single`; loop de
   decodificación con caché de tokens UTF-8 partidos (`cached_token_chars` +
   `is_valid_utf8`) antes de crear el `jstring` — patrón que copiamos para el
   streaming.
3. **llama.rn (motor de PocketPal AI y ChatterUI)**, cpp/rn-llama.cpp:696 y 858:
   `templates = common_chat_templates_init(model, params.chat_template)` al cargar
   y `getFormattedChatWithJinja → common_chat_templates_apply(inputs.use_jinja=true)`
   para chatear. Es exactamente el mismo camino de llama-server.

**Decisión (v4.2)**: reemplazar `construir_prompt` en C++ por ese patrón exacto
(`cpp/prompt-builder.h`):
- `common_chat_templates_init(model, "")` → plantilla desde el GGUF; la que use
  cada modelo (LFM2 `<|startoftext|>`, Granite, ChatML, …) se renderiza sola.
- `common_chat_templates_apply(use_jinja=true, add_generation_prompt=true)` →
  prompt; tokenizado igual que llama-server.
- **Borrados** todos los fallbacks hardcodeados LFM2/ChatML de v4.1 (violación).
- Excepciones blindadas: `common_chat_templates_init` **lanza** con plantillas
  inválidas (verificado en test host) → se captura y devuelta como `error` JSON,
  nunca propaga al JNI.
- Contrato JNI sin cambios (roles/contenidos → completion) + `reportEstado` nuevo
  para telemetría de etapas en el UI (prompt N tokens, generando, tok/s).

**Prueba real en sandbox** (no solo compilar): `cpp/test/prompt-builder-test.cpp`
enlaza el `common` real de llama.cpp compilado para x86 y verifica: render de la
plantilla LFM2 (startoftext), render ChatML, error controlado con plantilla rota
(sin abortar), mensajes vacíos. 4/4 PASS. El motor Jinja es el mismo código que
corre en el teléfono, y es el mismo que produjo los 12.5 tok/s de llama-server
con LFM2.5 en ese teléfono (prueba F01–F03).

**Además**: la build nativa salía en **Debug (-O0)**: `libllama.so` pesaba 11.4 MB
y la inferencia corría varias veces más lenta que la de Termux (Release). Ahora
`-DCMAKE_BUILD_TYPE=Release` (libllama 4.7 MB, APK 31 MB). Robustez Kotlin: catch
`Throwable` en chat()/loadModel() + `finally { generando.set(false) }` +
`@Volatile engineHandle`, para que un error nativo nunca deje los "3 puntos"
colgados sin error.

### D14 — v4.3: velocidad (caché de prefijo KV), métricas visibles, idle real y multi-modelo por roles (2026-12-11)

**Reporte del teléfono**: la IA responde (D13 funciona) pero es lenta, el
indicador de tok/s no se ve, la imagen se corre a la izquierda al enviar, vuelve
a T-pose y no hay multi-modelo.

1. **Velocidad — caché de prefijo KV (lo que hacen los slots de llama-server y
   llama.rn)**: cada turno reprocesaba TODO el historial. Ahora el JNI guarda los
   tokens ya en el KV cache; en el turno siguiente calcula el prefijo común y
   decodifica solo lo nuevo (`llama_memory_seq_rm(mem, 0, prefijo, -1)` +
   `llama_batch_get_one(tokens + prefijo, …)`). Multi-turno = prompt casi gratis.
   Si la generación se cancela o falla, el cache se descarta (estado consistente).
   El aviso "reutilizando N tok del contexto" sale en el indicador.
2. **Métricas visibles**: bajo cada respuesta aparece una línea con tok/s, tokens
   generados, latencia del primer token, tokens reutilizados y modelo usado. Los
   avisos periódicos del indicador ahora muestran tok/s reales cada ~2 s (antes la
   condición de envío casi nunca se cumplía — por eso no se veía).
3. **Imagen corrida a la izquierda**: el manifest no tenía
   `android:windowSoftInputMode` → al abrirse el teclado Android **panea** la
   ventana y corta el canvas/fondo. Fix: `adjustResize` (la ventana se redimensiona
   y el listener de resize reencuadra la cámara).
4. **T-pose — causa raíz encontrada con evidencia**: el `idle.vrma` del pack
   tk256ailab solo anima **3 canales** (rightUpperArm + lookAt + expresión happy);
   los otros 49 huesos quedan en la pose bind del VRM = T-pose. Verificado
   parseando los GLB (idle: 3 canales vs. goodbye/thinking/relax: 52). Fix: el
   reposo base ahora es `relax.vrma` (52 canales, 3.93 s) en LoopRepeat infinito;
   todo gesto termina con crossfade a ese bucle → nunca T-pose.
5. **Multi-modelo por roles (agéntico, respetando D03)**: roles
   `coordinador` (rápido: juegos, reacciones, saludos) y `cerebro` (conversación
   compleja) asignables por modelo en ⚙ → Modelos (toggle). Reglas de selección:
   chat en juego y comentarios → coordinador; chat principal 'auto' → cerebro si
   el turno/historial es largo, si no coordinador; si ningún modelo tiene el rol
   se usa el activo (con 1 solo modelo importado no cambia nada). Si el rol pide
   otro modelo, se hace auto-swap con feedback ("cargando…", registrado en Diag).
   Recorte de historial a system + 14 mensajes para que el prompt quepa en 4096.
   Visión (mtmd) sigue en el backlog — requiere mtmd + LFM2.5-VL (D04).

Referencias: llama.cpp `common/chat.h` (common_chat_templates_init/apply),
`tools/server/server-chat.cpp:820`,
`examples/llama.android/lib/src/main/cpp/ai_chat.cpp`,
github.com/mybigday/llama.rn `cpp/rn-llama.cpp` (usado por PocketPal AI y ChatterUI).

---

## 2. Fallos encontrados y cómo se resolvieron

| # | Fallo | Causa | Fix |
|---|-------|-------|-----|
| F01 | `CANNOT LINK EXECUTABLE "llama-server": cannot locate symbol _ZNSt6__ndk113__hash_memoryEPKvm` en Termux | `libc++` faltante/desactualizado | `pkg install libc++` (actualiza a v30) |
| F02 | Archivos en `/storage/emulated/0/Download/` vistos como **0 bytes** desde Termux | Bug de FUSE de Termux sobre almacenamiento emulado; el archivo real vive en `/data/media/0/Download/` | Copiar con root: `su -c 'cat /data/media/0/Download/X' > ~/X` |
| F03 | mini-agent.py sin salida al ejecutarlo desde Download | F02 (0 bytes vistos por Termux) | Mismo fix; luego actualizar con la versión corregida (5677 bytes) |
| F04 | El agente "alucinaba" el resultado de una herramienta (decía "15.2 MB" sin ejecutar nada) | El dry-run devuelve respuestas simuladas; el modelo pequeño confunde el placeholder con un resultado real | Ya mitigado con instrucciones más estrictas; pendiente: validar contra ejecución real |
| F05 | La app arrancaba y se cerraba sola en el teléfono (`E/AndroidRuntime ... TtsManager.<init>(TtsManager.kt:13)`) | TTS sin motor tocaba el webView no inicializado en el arranque | init defensivo + test Robolectric `BootTest` que reproduce el crash (commit `9b639b9`) |
| F06 | `cat`/pegado de portapapeles falla en Termux | Bug conocido de Termux con el portapapeles | Crear el archivo en Download desde el gestor de archivos de Android y copiar con `su -c cat` |
| F07 | Avatar en **T-pose** con un brazo moviéndose; el usuario reporta que persiste tras animaciones | Animaciones propias mal hechas + `idleAction` nulo en fades | M3: pack real de 11 .vrma MIT (`tk256ailab/vrm-viewer`) + idle; v3: fades estándar, `gestoTimer`, watchdog (F17 pendiente de verificar en el teléfono) |
| F08 | Modelos importados no respondían ("..." infinito, 200+ s con LFM2.5) | Sin confirmar: hipótesis (a) caché del WebView sirviendo assets viejos, (b) carga del modelo sin feedback, (c) algo del JNI en ARM | v3: anti-caché (D06), logs y pestaña Diag, errores claros, streaming visible token a token (D07). **Pendiente de verificar en el teléfono** |
| F09 | `.vrma/.glb` no cargaban en el WebView | MIME `application/octet-stream` | `model/gltf-binary` (D06) |
| F10 | Robolectric `UnsatisfiedLinkError: no spes-llama` | `loadLibrary` en el `init` del object + nuevo acceso a `LlamaEngine` en `onCreate` | Carga perezosa con catch (D09) |
| F11 | `onRequestPermissionsResult` llamaba a `super.onActivityResult` | Error de plomería en la reescritura | Eliminada la llamada errónea |
| F12 | "La interfaz sigue igual" pese a M3/M4 | Caché del WebView (F08a) + rediseño superficial insuficiente | v3 rediseño glassmorphism + anti-caché; **rediseño Oshikoi/PocketPal con transiciones sigue pendiente** |
| F13 | Fondos (gradientes e imágenes del usuario) no renderizan en el teléfono | Sin confirmar (posible relación con caché o con CSS backdrop-filter en WebView viejo) | Pendiente de diagnóstico con la pestaña Diag de v3 |
| F14 | Poker "de la peor forma posible" pese a funcionar | Implementación mínima sin estrategia de IA real, apuestas ni UI de casino | Pendiente: reimplementación completa |
| F15 | Ajedrez da error directo en el teléfono | **Causa real (v4): lozza.js era la build dev sin pesos NNUE — llama `fs.readFileSync` al inicializar y crashea en navegador/WebView** (además, cargado también como script clásico, su `onmessage` global interceptaba los `postMessage` propios y rompía con objetos) | Reemplazado por lozza **v9.0 release** (pesos embebidos) en un Worker clásico same-origin; quitado el `<script src=lozza.js>` sobrante del HTML |
| F16 | Ludo "inexistente" (no carga) | Probable error JS al cargar | Pendiente: diagnosticar con Diag |
| F17 | Pong aburrido y horizontal en una app vertical | Orientación equivocada y sin gracia; además el canvas sin `width:100%` dentro de un flex `align-items:center` tomaba tamaño intrínseco | v4: vertical (paleta abajo) con power-ups y niveles; `width:100%` en el canvas |
| F18 | Minijuegos sin la IA | No se entendió la premisa: la IA debe ser oponente/participante, reaccionar a las jugadas (gesto, voz, frase) y poder conversarse durante la partida | v4: cada juego publica eventos al parent; index.html los traduce a gestos/TTS/frases generadas por el LLM con contexto de partida; chat lateral en la vista de juego |
| F19 | Descargas de GGUF fallidas con el Download Manager de Android | Download Manager no fiable en crDroid | Usuario cambió a 1DM |
| F20 | La IA nunca responde: "3 puntos" infinitos sin texto ni error (todos los modelos) | **Bug JNI**: `reportar_token` pasaba 1 argumento a un método de 2 (`reportToken(id, pieza)`) → UB: tokens descartados por `id` inválido y callback que moría a mitad de generación; agravado por plantilla ChatML hardcodeada (LFM2.5/Granite no la usan) y build nativa **Debug -O0** (varias veces más lenta que Termux) | v4.1: JNI con 2 argumentos + `ExceptionCheck`; watchdog 180 s; `primer_ms` en Diag. v4.2 (D13): prompt vía el motor Jinja real de llama.cpp con la plantilla del GGUF (mismo camino que llama-server/llama.rn), **fallbacks por modelo eliminados**, build nativa Release, catch Throwable + finally en chat(), `@Volatile engineHandle`, telemetría `onChatEstado` en el UI; test host 4/4 del render Jinja |

| F21 | Lento frente a Termux; sin indicador de tok/s; imagen se corre al enviar; T-pose tras gestos; un solo modelo | (1) cada turno reprocesaba todo el historial, (2) condición del aviso de estado casi nunca se cumplía, (3) sin `windowSoftInputMode` → paneo del teclado, (4) `idle.vrma` solo anima 3 canales (evidencia: parse GLB), (5) faltaba selección por roles | v4.3 (D14): caché de prefijo KV estilo llama-server; métricas por mensaje + avisos reales; `adjustResize`; idle base = relax.vrma (52 canales) en bucle; roles coordinador/cerebro con auto-swap |

---

## 3. Estado y siguiente orden acordado (2026-12-11)

- **v4.2 entregada (D13)**: patrón de plantillas de las apps OSS (llama-server /
  llama.android / llama.rn) en el JNI; sin código por modelo; build nativa
  Release; telemetría de etapas en el UI. Tests: host 4/4 (render Jinja),
  Robolectric 5/5, E2E ~50 PASS, APK 31 MB.
- **Pendiente crítico**: probar en el teléfono — si vuelve a fallar, la pestaña
  Diag ahora muestra la etapa exacta (`chat: enviando N mensajes`, plantilla
  usada, primer token) y el UI muestra estado real (`onChatEstado`) en vez de
  puntos mudos.
- **v4 entregada**: interfaz por vistas con transiciones (chat/juegos/ajustes),
  vista de juego fullscreen con chat lateral "hablar con Aria mientras juegas",
  los 4 minijuegos reimplementados (F14/F15/F16/F17), fondo propio guardado en
  el lado nativo, lozza v9 con Worker real. Tests E2E v4 (todos PASS) +
  Robolectric (3 tests PASS) + APK compilada.
- Orden siguiente:
  1. Verificación en el teléfono de la v4 (chat con streaming, juegos, fondo).
  2. Visión (mtmd + LFM2.5-VL-450M) y memoria persistente (D10, si da el OK).
  3. Segunda ola: personalidad editable, TTS neural (piper), wake word,
     acciones nativas (hora/alarmas/avisos con aparición de la IA), documentos.
- **Pendiente crítico**: verificación en el teléfono del chat (12.5 tok/s medidos
  en Termux deben verse en streaming dentro de la app), animaciones sin T-pose,
  fondos y juegos.

---

## D15 (2026-12-11) — v5: motor = llama-server embebido, transporte = HTTP local (reconstrucción sobre módulos OSS)

Decisión del usuario tras v4.3 ("las fallas vienen de programar desde 0... reemplázalo
por módulos ya hechos"): tirar el motor JNI propio y usar el servidor de llama.cpp tal
cual existe upstream. **Nada de inferencia propia queda en el repo.**

### Arquitectura nueva (patrón ChatterUI / micklab "LLM AI Server" / llama-server)

- **Motor**: `llama-server-impl` (target upstream de `tools/server`, "reusable by app")
  lanzado en un hilo del proceso vía JNI shim mínimo (`cpp/spes-server.cpp`, ~80 líneas):
  `arrancar(argv)` / `detener()` (SIGINT → apagado limpio, handlers upstream) / `viva()`.
  Flags CMake: `LLAMA_BUILD_TOOLS/SERVER=ON`, `LLAMA_BUILD_UI=OFF`,
  `LLAMA_USE_PREBUILT_UI=OFF` (sin descargas en build), `LLAMA_OPENSSL/CURL=OFF`.
- **Transporte**: la UI habla con el servidor por **HTTP en 127.0.0.1:8741** con
  **fetch + SSE** (`/v1/chat/completions`, `stream:true`). Cero código de streaming,
  plantillas, caché o sampling propio: todo es llama-server (el mismo binario que dio
  12.5 tok/s en Termux con este teléfono).
- **Same-origin**: el WebView carga `http://127.0.0.1:8741/index.html`; el interceptor
  sirve los assets locales para ese host y **deja pasar** `/v1/*`, `/health`, `/props`,
  `/slots/*`, `/metrics` al servidor real. Sin CORS, sin mixed content, sin el bloqueo
  Local-Network-Access de Chromium (verificado en E2E: fetch https→loopback se bloquea).
- **Coherencia (fix del "responde la fecha")**: el system prompt ya no está en código.
  Vive en `config.json` (filesDir), editable desde la nueva pestaña **Aria** de Ajustes
  (`getConfig`/`guardarConfig`); la etiqueta de emoción es opcional y la **fecha solo se
  inyecta si el usuario pregunta** (regex en el cliente, verificado en E2E con ambos casos).
- **Roles y heurísticas eliminados**: política sticky — el modelo cargado atiende todo;
  el cambio de modelo es manual (Ajustes → Modelos → Activar) y reinicia el servidor.
  Sin auto-swap por longitud de mensajes (causa de los 2 swaps/2min de F22).
- **Velocidad**: `GGML_LLAMAFILE=ON` (tinyBLAS, hipótesis 1) + `-mcpu=cortex-a73`
  (hipótesis 2) + APK con la nativa Release. El `-nr` se pasa por CLI como en Termux.
  Pendiente de medición A/B en el teléfono contra los 12.5 tok/s de Termux.
- **Cancelación**: `AbortController` en el fetch (segundo click en ✄ conserva el texto
  parcial); sin `cancelarChat` por puente.
- **Métricas**: `timings` del chunk final de llama-server → tok/s, tokens, primer token
  (medido de verdad: primer delta SSE), prompt tok, caché. tok/s también en vivo durante
  la generación ("generando · X tok/s").
- **maxTokens por defecto 512** (config) contra el corte de Granite a media frase.

### Tests

- Robolectric 6/6 (boot, puente JSON, config default, config guardar/leer, diag con
  `servidor_vivo`, sin-modelo no arranca servidor).
- E2E Playwright **todos PASS (~60)**: el chat ahora se prueba contra un
  **llama-server simulado real** (SSE chunked en 127.0.0.1, `webtest.py`) — transporte,
  streaming, métricas, error HTTP 503, cancelación con AbortController, fecha bajo
  demanda. Los juegos, fondo, voz y avatar siguen cubiertos.
- APK `android/app-debug.apk` 36 MB (incluye libllama-server-impl.so + deps).

### Riesgos abiertos

- El `libspes-server.so` requiere que las dependencias (`libllama-server-impl.so`,
  `libllama-common.so`, `libmtmd.so`, `libllama.so`, `libggml*.so`) estén en el APK:
  verificado con `readelf -d NEEDED` vs listing del APK.
- LNA/PNA de WebView en futuras versiones de Android: mitigado de raíz al ser same-origin.
- La primera carga de modelo dentro del servidor embebido puede tardar más que llama-cli;
  el health-polling da hasta 60 s y reporta en Diag.

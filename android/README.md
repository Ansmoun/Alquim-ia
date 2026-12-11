# 📱 Aplicación Android — IA local con avatar (M1)

APK nativo: **Kotlin + llama.cpp (JNI) + WebView del avatar**. Independiente de
Termux. Los modelos, avatares, animaciones y reglas se agregan/quitan desde la
propia app — **sin recompilar nunca** (ver `PRODUCTO.md`).

## Estructura

```
android/
├── setup.sh                  ← descarga llama.cpp v1.0.0 (una vez)
├── settings.gradle.kts / build.gradle.kts / gradle.properties
└── app/
    ├── build.gradle.kts      ← Kotlin 2.0, AGP 8.7, arm64-v8a, CMake
    └── src/main/
        ├── AndroidManifest.xml
        ├── cpp/
        │   ├── CMakeLists.txt      ← enlaza con llama.cpp (v1.0.0, API C estable)
        │   └── llama-jni.cpp       ← loadModel / completion (decode + samplers)
        ├── java/com/spes/ia/
        │   ├── MainActivity.kt     ← WebView + puente JS↔Kotlin + importador SAF
        │   ├── engine/LlamaEngine.kt    ← binding JNI
        │   ├── engine/ModelRegistry.kt  ← paquetes de modelo (data-driven)
        │   └── rules/RuleEngine.kt      ← reglas "cuando → entonces" (reglas.json)
        └── assets/www/index.html   ← avatar three-vrm + chat + panel de modelos
```

## Compilar (en el PC)

Requisitos: Android Studio (o SDK 35 + NDK 27 + CMake 3.22.1) y JDK 17.

```bash
cd android
./setup.sh                      # clona llama.cpp v1.0.0 en app/src/main/cpp/
gradle wrapper                  # si no tienes wrapper: genera con gradle local
./gradlew assembleDebug         # o abre la carpeta android/ en Android Studio y Run
adb install app/build/outputs/apk/debug/app-debug.apk
```

Primer build descarga y compila llama.cpp (10–20 min en un PC modesto; luego
va incremental).

## Modelos (sin recompilar)

1. Abre la app → ⚙ → **＋ Importar modelo (.gguf)** → elige el archivo
   (selector de archivos del sistema; sin permisos de almacenamiento).
2. El paquete queda en `files/modelos/<id>/` con su `manifest.json`
   (editable: nombre, roles, contexto).
3. **Activar** = cargar en el motor; **Quitar** = borrar paquete.

Copia del teléfono, alternativa manual: `adb push modelo.gguf
/storage/emulated/0/Android/data/com.spes.ia/files/modelos/<id>/`

## Avatar y assets

`assets/www/index.html` espera, junto a él (misma carpeta assets):
`AvatarSample_A.vrm` e `idle.vrma` (están en `ai/avatar/` de este repo —
cópalos a `android/app/src/main/assets/www/` antes de compilar, o sérvelos
desde un paquete de avatar en M4).

## Reglas

`files/reglas.json` — se crea con reglas por defecto y se edita (M1: JSON;
M4: editor visual). Formato:

```json
[ { "cuando": { "emocion": "happy" }, "entonces": { "anim": "saludo" } } ]
```

## Limitaciones M1 (conocidas, en roadmap)

- Plantilla de chat fija ChatML (`<|im_start|>`) — M2 usa las plantillas
  nativas de llama.cpp por modelo.
- Sin streaming de tokens (la respuesta llega completa al final).
- Un modelo activo a la vez (regla de RAM); multi-rol llega con M3/M4.

## M2 — Voz (implementado)

- **TTS nativo** (`voz/TtsManager.kt`): Android TextToSpeech con voces del
  sistema; callback `onRangeStart` por palabra para el labio-sync. La voz habla
  en cuanto llega la respuesta (no espera el tipeo).
- **Selector de voz** en ⚙: lista voces disponibles (idioma + nombre), control
  de velocidad y tono; todo persiste en localStorage.
- **STT nativo** (`voz/SttManager.kt`): SpeechRecognizer en es-ES con resultados
  parciales; el transcripto se envía solo. Pide permiso RECORD_AUDIO al primer
  uso. El RMS del micrófono anima la boca mientras escucha.
- Labio-sync: por palabra (`onTtsRango`) en TTS nativo; Web Speech queda como
  fallback solo fuera del APK.
- Pendiente (M3+): voces Piper como paquete descargable.
- La creación de TTS/STT es defensiva (try/catch, instancias nullable): un
  motor de voz ausente o un callback síncrono de error no tira la app.

## Pruebas

- `webtest/webtest.py`: E2E del WebView con Chrome headless y puente simulado.
- `app/src/test/java/com/spes/ia/BootTest.kt`: arranca MainActivity en la JVM
  con Robolectric y valida el puente — corre con
  `gradle testDebugUnitTest --no-daemon`; se ejecuta antes de cada APK nuevo.

## M3 — Animaciones y apariencia (implementado)

- **Animaciones reales**: 12 clips `.vrma` precargados en `www/anims/` (pack MIT de
  [tk256ailab/vrm-viewer](https://github.com/tk256ailab/vrm-viewer) + idle del proyecto).
  Reproducción con crossfade (`AnimationMixer`): el idle corre de base, los gestos son
  one-shot y vuelven a idle solos.
- **Emoción → gesto**: la IA elige gesto según la emoción de su respuesta
  (happy→aplaudos, sad→triste, angry→enojada, relaxed→relajada, surprised→sorprendida).
  Al esperar respuesta hace el gesto "pensando"; al abrir, saluda.
- **Pestañas en ⚙**: Modelos / Voz / Animaciones / Fondo / Juegos.
- **Fondo 2D**: 6 gradientes por defecto + carga de imagen propia (se guarda en
  localStorage y persiste entre sesiones).
- Licencias de assets: `www/anims/CREDITOS.md`.

## M4 — Minijuegos (implementado)

En ⚙ → Juegos, se abren a pantalla completa dentro de la app (sin salir):

- **Pong** — arrastra la paleta, IA con dificultad progresiva, a 7 puntos.
- **Ajedrez** — reglas con chess.js (BSD-2) e IA con lozza (MIT) en Web Worker,
  3 niveles. Botón "cargar motor…" para usar cualquier motor UCI en JS propio.
- **Poker** — 5-card draw contra la IA con apuestas, cambios de cartas y evaluador de manos.
- **Ludo** — tablero completo, tú (rojo) contra 3 IA, capturas, casillas seguras y meta.

Licencias: `www/juegos/CREDITOS.md`.

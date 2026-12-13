# 🧭 PRODUCTO.md — Visión y arquitectura de la app final

> Producto: asistente IA local con avatar, para Android (hardware móvil modesto).
> Principios: **offline-first · todo data-driven (paquetes, sin recompilar) · el modelo es un tool-caller · la UI es sustituible**.

---

## 1. Concepto central: 4 tipos de paquete

Todo lo que el usuario agrega/quita desde menús es un **paquete**: una carpeta
(o zip) con un `manifest.json` + assets. La app los escanea al arrancar.

### 1.1 Paquete de modelo
```json
{
  "tipo": "modelo",
  "id": "qwen35-4b",
  "nombre": "Qwen3.5-4B (cerebro)",
  "archivo": "modelos/Qwen3.5-4B-Q4_K_M.gguf",
  "roles": ["cerebro", "agente"],
  "contexto": 8192,
  "parametros": { "temp": 0.4, "hilos": 4 },
  "descarga": { "url": "https://...", "sha256": "...", "tamano_mb": 2740 }
}
```
- Registry de modelos en la UI: agregar (archivo local o URL+SHA256), quitar,
  activar/desactivar, asignar rol (cerebro/coordinador/chat).
- El motor (JNI llama.cpp) carga/descarga según el rol pedido. Regla de RAM
  respetada en el gestor: coordinador ligero residente + un grande a la vez,
  con aviso de swap.

### 1.2 Paquete de avatar
```json
{
  "tipo": "avatar",
  "id": "anime-a",
  "modelo": "AvatarSample_A.vrm",
  "idle": "idle.vrma",
  "fondos": ["fondo-a.png", "fondo-b.png"],
  "voces": ["es-fem-1"],
  "anims": { "saludo": "wave.vrma", "asentir": "nod.vrma" },
  "escala": 1.0, "camara": { "y": 1.15, "dist": 1.55 }
}
```
- Formato de animación: `.vrma` (clips de Mixamo retargeteados con Blender+VRM addon, según `ai/avatar/AVATAR.md`).
- Fondos y escala/cámara por avatar. Swap de avatar sin tocar código.

### 1.3 Paquete de personalidad
- System prompt, nombre, tono, emojis on/off, avatar por defecto, voz por defecto.
- Compatible con **character cards de SillyTavern** (PNG con metadata) para
  importar personajes de la comunidad existente.

### 1.4 Paquete de voces (TTS)
- Voz = carpeta con modelo Piper `.onnx` (offline, natural) + config
  (idioma, velocidad, pitch). Selector de voces instaladas en la UI.
- Fallback: TTS del sistema. STT: Android SpeechRecognizer y/o Vosk offline.

## 2. Motor de reglas (eventos → acciones)

El "usa X cuando te sientas Y":
```json
{
  "reglas": [
    { "cuando": { "emocion": "happy" }, "entonces": { "anim": "saludo" } },
    { "cuando": { "palabra": "hola" },  "entonces": { "anim": "asentir", "voz_pitch": 1.05 } },
    { "cuando": { "evento": "alarma" }, "entonces": { "mostrar": "overlay", "anim": "saludo" } },
    { "cuando": { "hora": "07:00" },    "entonces": { "skill": "rutina-mañana" } }
  ]
}
```
- Condiciones: emoción (tag del LLM), palabra clave, evento del sistema,
  hora/alarma, estado (modo nocturno, batería baja), skill que dispara.
- Acciones: animación, expresión, cambiar fondo/voz, mostrar overlay, invocar skill, TTS.
- Editable en la UI (reglas comunes) y como JSON crudo (usuarios avanzados).
- Importable/exportable: una regla o un pack completo = compartir configuración.

## 3. Framework de skills (integraciones)

Cada skill es un módulo con manifest (permisos que pide) + implementación:
- **Expuestas al LLM como tools** (function calling / formato TOOL: del harness):
  el modelo decide cuándo usarlas.
- Skills v1 (nativas Android, sin internet o con API libre):
  - `hora` (siempre local), `clima` (open-meteo, sin API key, con caché offline),
    `alarma` (intents AlarmClock: programar/listar) → **popup del avatar**,
    `recordatorios` (notificaciones programadas), `calendario` (lectura),
    `batería`, `wifi`.
- Skills v2: leer notificaciones (accesibilidad, resumir), llamada a números
  conocidos, Home Assistant/MQTT, música local.
- **Permisos por skill** en la UI: activar/desactivar cada integración.

## 4. Comportamiento proactivo (que "aparezca ella")

- Servicio en primer plano (Kotlin) que escucha alarmas/eventos.
- **Overlay** del avatar (permiso SYSTEM_ALERT_WINDOW): burbuja animada que
  habla ("tienes alarma en 10 min") sobre cualquier app, con botón de descartar.
- Config por evento: overlay / notificación normal / solo voz.
- Rutinas: "briefing de la mañana" (hora + clima + agenda) como skill compuesta.

## 5. Voz natural (offline)

- TTS: **Piper** on-device (español, ~20-60 MB por voz, calidad notablemente
  superior al TTS de sistema) — un paquete de voz por modelo .onnx.
- Labio-sync: RMS del audio de Piper → blendshape `aa` (ya diseñado en AVATAR.md).
- STT: SpeechRecognizer de Android (online) y **Vosk** pequeño (offline) para
  "hey" continuo opcional.

## 6. Minijuegos

- Los juegos también son **paquetes HTML5** cargados en el mismo WebView que el
  avatar (sin recompilar la app).
- Puente JS→Kotlin: el juego puede preguntar al LLM (trivias generadas por el
  modelo, adivinanzas, 20 preguntas) y el avatar reacciona a ganar/perder (reglas).
- Iniciales: trivia generada por el modelo, piedra-papel-tijera, adivina el número.

## 7. Memoria

- Corta: ventana de contexto (ya).
- Larga: notas en SQLite ("recuerda que...") que el LLM escribe con una tool
  `save_memory` y consulta con `search_memory` (búsqueda simple primero;
  embeddings con un modelo pequeño después).
- Export/import de memoria y conversaciones (JSON).

## 8. Integración con otras apps (enlaces)

- Intents de Android: abrir apps, compartir texto, enviar a mensajería.
- "Compartir con la IA" desde cualquier app (intent de texto compartido).
- Widget de pantalla de inicio con chat rápido.

## 9. Ideas adicionales propuestas (a votar/priorizar)

1. **Modo 2D del avatar** (PNGTuber con estados, o Inochi2D) para ahorrar RAM — ya investigado en AVATAR.md.
2. **Modo agente visible**: panel que muestra los pasos TOOL/RESULTADO en vivo (transparencia del agente).
3. **Perfiles de rendimiento**: "ahorro" (1.2B solo) / "normal" (coordinador+cerebro) / "máximo" (3 roles) — cambia qué modelos carga.
4. **Modo noche**: avatar atenuado, respuestas cortas, sin overlay.
5. **Estadísticas**: tokens/s históricos, RAM, qué skills se usan (todo local).
6. **Backup completo de configuración** como un solo archivo (modelos excluidos, por peso).
7. **Saludos por horario** (buenos días/noche) vía reglas de hora.
8. **Dictado largo** por voz con puntuación automática del modelo.

## 10. Fases de construcción

| Fase | Entregable | Contenido |
|---|---|---|
| **M1 — Núcleo data-driven** | APK base | Esqueleto Kotlin + motor llama.cpp JNI (examples/llama.android) + WebView avatar + registry de modelos + paquete de avatar + motor de reglas básico (emoción→anim) |
| **M2 — Voz** | Habla y escucha | Voces Piper + labio-sync RMS + STT + selector de voz |
| **M3 — Skills** | Utilidad real | Framework de skills + clima/hora/alarma/recordatorios + overlay de alarma |
| **M4 — Personalidad y memoria** | La sientes propia | Character cards + memoria persistente + perfiles de rendimiento |
| **M5 — Extras** | Ecosistema | Minijuegos HTML + widget + reglas avanzadas + export/import |

Cada fase termina en APK instalable y probado en el teléfono — nunca hay un
estado "no instalable".

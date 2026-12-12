# 🎭 Avatar 3D anime con expresiones — para tu IA local

Avatares oficiales de muestra de **VRoid (Pixiv)**, licencia libre de uso para VRM.

| Archivo | Qué es |
|---|---|
| `AvatarSample_A.vrm` (~15 MB) | Avatar anime, **expresiones faciales completas** |
| `AvatarSample_B.vrm` (~15 MB) | Avatar alternativo, mismo rig |
| `idle.vrma` | Animación de reposo (idle) en formato VRM Animation |

## Qué traen "de fábrica"

Los VRM incorporan por estándar estos **blendshapes** (controlables por código):

- Boca: `aa, ih, ou, ee, oh` (labio-sync: alimenta el volumen del audio de Piper a estas claves)
- Ojos: `blink`, `blinkLeft`, `blinkRight`
- Emociones: `happy`, `angry`, `sad`, `relaxed`, `surprised`

Es decir: **expresiones y gestos faciales vienen incluidos**; los gestos de
cuerpo se añaden como clips de animación (`.vrma`).

## Conexión con tu LLM local

1. Pide al modelo que etiquete emoción al inicio de cada respuesta:
   `Responde SIEMPRE empezando con [emoción: happy|sad|angry|relaxed|surprised|neutral]`.
2. Tu programa parsea el tag → aplica el blendshape con transición suave
   (lerp 0→1 en ~0.3 s, mantener ~2 s, volver a neutral).
3. Labio-sync simple: RMS del audio de Piper → peso de `aa`.

## Renderizado (three.js + @pixiv/three-vrm)

- Librería: `@pixiv/three-vrm` — carga `.vrm` y reproduce `.vrma` con
  `@pixiv/three-vrm-animation`.
- Corre en cualquier WebView: sirve el HTML con `python -m http.server`
  y corre el LLM al lado en `localhost:8080`.
- Ejemplos oficiales listos para copiar:
  github.com/pixiv/three-vrm/tree/dev/packages/three-vrm/examples
- Proyecto que ya une LLM+voz+avatar: **OpenLLM VTuber** (github).

## Más gestos de cuerpo (saludar, asentir, brazos cruzados…)

1. Descarga clips de **Mixamo** (gratis): Idle, Waving, Nodding…
2. En Blender + add-on **VRM Add-on for Blender**: importa el `.vrm`,
   retargetea el FBX, exporta como `.vrma`.
3. Dispara el clip según el tag del LLM (p. ej. `[accion: wave]`).

El avatar pesa ~15 MB: render fluido a 60 fps incluso en hardware modesto.

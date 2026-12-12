# Alquim-ia — Asistente de IA local con avatar para Android

Asistente IA 100% offline para Android: modelos GGUF sobre llama.cpp embebido,
avatar 3D VRM con emociones, voz (TTS/STT) y minijuegos. Todo es **data-driven**:
modelos, avatares, animaciones y reglas se agregan o quitan desde la propia app,
sin recompilar.

## Qué hay aquí

| Ruta | Qué es |
|---|---|
| `PRODUCTO.md` | Visión y arquitectura del producto (paquetes, reglas, skills, fases) |
| `ai/MODELS.md` | Modelos GGUF v1 (Qwen2.5) y cómo usarlos con llama.cpp |
| `ai/v2/` | Modelos IA v2 (Qwen3.5-4B, Granite 4.1-3B, LFM2.5-1.2B) + SHA256SUMS |
| `ai/agent/` | Mini-agente ReAct de referencia (habla con llama-server local) |
| `ai/avatar/` | Avatares VRM + `idle.vrma` + guía de pipeline (emociones, TTS, three-vrm) |
| `ai/avatar/app/` | App web del avatar: chat + emociones + TTS en el navegador/WebView |
| `ai/DECISIONES.md` | Registro de decisiones y fallos de la construcción |
| `android/` | **APK nativo**: Kotlin + llama.cpp JNI + avatar |

## La app Android

Kotlin + llama.cpp (llama-server embebido en un hilo del proceso vía JNI) +
WebView con three.js y @pixiv/three-vrm. Chat por HTTP local `127.0.0.1` con
streaming SSE, roles coordinador/cerebro/chat con auto-swap, TTS/STT nativos,
animaciones `.vrma` con crossfade y minijuegos (Pong, Ajedrez, Poker, Ludo).
Detalles de compilación y uso: `android/README.md`.

```bash
cd android
./setup.sh
./gradlew assembleDebug
```

## Modelos

GGUF Q4_K_M, descargables de Hugging Face (verificar contra `ai/v2/SHA256SUMS`):

- `unsloth/Qwen3.5-4B-GGUF` — cerebro (código, agentes, chat serio)
- `ibm-granite/granite-4.1-3b-GGUF` — chat/razonamiento con memoria larga
- `LiquidAI/LFM2.5-1.2B-Instruct-GGUF` — coordinador ultraligero

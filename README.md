# spes-booting — kit del Redmi Note 11 (spes) — LIMPIADO dic 2026

> Bootloader desbloqueado ✅ · crDroid 9.36 (Android 13) instalado ✅ · microG ✅
> Este repo quedó reducido de 11 GB a ~90 MB: solo guías, herramientas vivas y seguros de rescate.

## Qué hay aquí

| Ruta | Qué es |
|---|---|
| `SAFETY.md` | Guía anti-brick (reglas de oro, recuperación de bootloop, orden de operaciones) |
| `DIARY.md` | Bitácora del proceso (rama vibe, fusionada) |
| `tools/Magisk-v31.1.apk` | Para el root |
| `tools/scrcpy-rescue/` | Rescate por PC con pantalla rota (udev + autostart + guía) |
| `tools/wings3d/` | Wings 3D 2.4.1 Linux — modelado de avatares VRM en PC modesta (SHA256 en su guía) |
| `scripts/root-spes.sh` | Automatización guiada de flasheo (fases check/flash/root) |
| `ai/MODELS.md`, `ai/v2/README.md`, `ai/v2/SHA256SUMS` | Guía de los modelos IA v2 + hashes |
| `ai/agent/mini-agent.py` + `AGENT.md` | Harness ReAct de referencia (habla con llama-server local) |
| `ai/avatar/` | 2 avatares VRM + idle.vrma + guía de pipeline (emociones, TTS, three-vrm) |
| `ai/avatar/app/` + `APP.md` | **App del avatar**: WebView con chat + emociones + TTS, corre en el teléfono |
| `android/` + `android/README.md` | **APK nativo (M1)**: Kotlin + llama.cpp JNI + avatar — independiente de Termux |

## Rescates (copias LOCALES del usuario — no están en el repo)

- Imágenes HyperOS stock (boot/vendor_boot) y de crDroid (boot/vendor_boot/dtbo/vbmeta): en `/mnt/DATA/backups/output` del PC. Si se pierden, regenerar con `payload_dumper` desde el ZIP local de crDroid, o descargar el fastboot ROM de HyperOS.
- MD5 HyperOS boot/vendor_boot: `af957a76aa063f3163afc34a35ce2ab1` / `78f9ea4ead442596c0d6edfcd7362a60`

## Qué se eliminó y de dónde recuperar

- **Modelos GGUF (todas las versiones)** → descargarlos de Hugging Face directo:
  - `unsloth/Qwen3.5-4B-GGUF` (cerebro, Q4_K_M ≈ 2.74 GB)
  - `ibm-granite/granite-4.1-3b-GGUF` (chat/memoria, Q4_K_M ≈ 2.10 GB)
  - `LiquidAI/LFM2.5-1.2B-Instruct-GGUF` (coordinador, Q4_K_M ≈ 0.73 GB)
  - Verificar contra `ai/v2/SHA256SUMS`
- **crDroid 9.36 ZIP** → copia local en `/mnt/DATA/backups/` (SHA256 `6c7070d6...8dbae3`); fuente original: hilo de muralivijay en XDA
- **APKs microG/FakeStore/Aurora/F-Droid** → repo de microG en F-Droid (`https://microg.org/fdroid/repo`)
- **platform-tools / MiUnlockTool** → ya instalados (Void: `adb`/`fastboot` en `/usr/sbin`; MiUnlockTool en `/mnt/DATA/backups/MiUnlockTool-main`)

## Estado actual del teléfono

crDroid 9.36 corriendo · microG configurado · pendiente: root Magisk, Termux+llama.cpp, sistema de IA con avatar.

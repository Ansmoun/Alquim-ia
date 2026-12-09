# spes-booting — kit del Redmi Note 11 (spes) — LIMPIADO dic 2026

> Bootloader desbloqueado ✅ · crDroid 9.36 (Android 13) instalado ✅ · microG ✅
> Este repo quedó reducido de 11 GB a ~0.4 GB: solo guías, herramientas vivas y seguros de rescate.

## Qué hay aquí

| Ruta | Qué es |
|---|---|
| `SAFETY.md` | Guía anti-brick (reglas de oro, recuperación de bootloop, orden de operaciones) |
| `DIARY.md` | Bitácora del proceso (rama vibe, fusionada) |
| `boot.img` + `vendor_boot.img` (raíz) | HyperOS 1.0.3.0 TGCMIXM — **seguro de rescate** para volver a arrancar stock si crDroid falla (MD5 en README antiguo: `af957a76...` / `78f9ea4e...`) |
| `rom/crdroid-9.36/` | `vendor_boot.img`, `dtbo.img`, `vbmeta.img` de crDroid — para reflashear si un bootloop pide reparación (el `boot.img` de crDroid se regenera con `payload_dumper` desde el ZIP local) |
| `tools/Magisk-v31.1.apk` | Para el root |
| `tools/scrcpy-rescue/` | Rescate por PC con pantalla rota (udev + autostart + guía) |
| `tools/wings3d/` | Wings 3D 2.4.1 Linux — modelado de avatares VRM en PC modesta (SHA256 en su guía) |
| `scripts/root-spes.sh` | Automatización guiada de flasheo (fases check/flash/root) |
| `ai/MODELS.md`, `ai/v2/README.md`, `ai/v2/SHA256SUMS` | Guía de los modelos IA v2 + hashes |
| `ai/agent/mini-agent.py` + `AGENT.md` | Harness ReAct de referencia (habla con llama-server local) |
| `ai/avatar/` | 2 avatares VRM + idle.vrma + guía de pipeline (emociones, TTS, three-vrm) |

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

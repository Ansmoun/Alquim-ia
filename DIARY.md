# 📔 Bitácora — root y ROM del Redmi Note 11 (spes)

Registro cronológico del proceso. Cada entrada: fecha, qué se hizo, resultado y
siguiente paso. Antes de cada operación, repasá `SAFETY.md` (checklist §7).

---

## 2026-12-01 — Preparación completa

- Repo montado con todo lo necesario **antes** de tocar el teléfono:
  - `tools/`: Magisk v31.1, platform-tools (adb/fastboot), MiUnlockTool.
  - `boot.img` + `vendor_boot.img` oficiales HyperOS OS1.0.3.0.TGCMIXM (MD5 verificado, ver README).
  - `rom/crdroid-9.36/`: crDroid 9.36 Vanilla troceada + boot/vendor_boot/dtbo/vbmeta.
  - `microg/`: GmsCore, FakeStore, Aurora Store, F-Droid.
  - `tools/scrcpy-rescue/`: kit de rescate por si la pantalla muere (configurar ANTES, ver RESCUE.md).
  - `ai/`: IA local v1 (chat/coder/agent) y v2 (Qwen3.5-4B, Granite 4.1-3B, LFM2.5-1.2B), avatar VRM.
- Estado: todo descargado y documentado, teléfono intacto.

## 2026-12-04 — Esperando el plazo de desbloqueo

- Estado: cuenta Mi enlazada en el teléfono; en espera del **plazo de Xiaomi
  (168 h)** antes de que MiUnlockTool acepte desbloquear.
- Decisión: se avanza **sin la ROM Fastboot de HyperOS** (~6.4 GB). No hace
  falta para desbloquear ni para root: el boot.img de HyperOS ya está en la
  raíz del repo y el de crDroid en `rom/crdroid-9.36/`. La ROM Fastboot solo
  sería el "seguro de vida" para volver a stock (SAFETY.md §5) — si algún día
  hace falta, se descarga entonces con tiempo.
- Pendiente (cuando venza el plazo):
  - [ ] `sudo python3 MiUnlockTool/main.py` → desbloqueo (**borra todo**).
  - [ ] Seguir SAFETY.md §8: HyperOS setup mínimo → flashear crDroid → Format data → sideload.
  - [ ] Root con Magisk sobre `rom/crdroid-9.36/boot.img`.
  - [ ] Signature spoofing → microG + FakeStore + Aurora/F-Droid.
  - [ ] Configurar rescate scrcpy (Parte 1 de RESCUE.md) en cuanto crDroid arranque.

---

## Plantilla para nuevas entradas

```markdown
## AAAA-MM-DD — <título>

- Estado:
- Hecho:
- Resultado / problemas:
- Siguiente paso:
- Checklist SAFETY.md §7 antes de flashear: [ ] hashes  [ ] product=spes  [ ] batería ≥50 %  [ ] backup fuera del teléfono
```

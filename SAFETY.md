# 🛡️ Hoja de supervivencia — Redmi Note 11 (spes) · evita softlocks y bricks

> Léela COMPLETA antes de flashear nada. Guarda una copia en tu PC.
> Ante la duda: NO flashees y pregunta primero.

## 0. Reglas de oro (el 95 % de los bricks vienen de aquí)

1. **NUNCA re-bloquees el bootloader** (`fastboot oem lock`, `fastboot flashing lock`,
   `flash_all_lock.bat`, `flash_all_lock.sh`) con crDroid, Magisk o cualquier cosa
   que no sea la ROM HyperOS oficial completa y limpia. Re-bloquear con una ROM
   modificada = **hard brick casi seguro**.
2. **Nunca mezcles imágenes de ROMs distintas.** El `boot.img` de la raíz del repo
   es de **HyperOS 1.0.3.0**; el de `rom/crdroid-9.36/` es de **crDroid**.
   Flash siempre el conjunto de UNA ROM.
3. **Verifica SHA256/MD5 de TODO** antes de flashear (los hashes están en el README).
4. Batería **≥ 50 %** (ideal 80 %+) antes de cualquier operación. PC portátil con
   cargador conectado. Cable USB de datos en buen estado (los cables rotos causan
   flashes corruptos = brick).
5. **No desconectes ni apagues** durante `fastboot flash`, `adb sideload` ni una OTA.
   Si algo se congela 10+ minutos, es mejor esperar que interrumpir.
6. Haz SIEMPRE `fastboot getvar product` → debe decir **`spes`** antes de flashear
   (confirma que hablas con el teléfono correcto).
7. Copia de seguridad completa ANTES de desbloquear y ANTES de cada cambio de ROM.
   El desbloqueo y el "Format data" **borran todo** (incluida la SD interna).

## 1. Comandos básicos que debes conocer

```bash
adb devices                     # ¿ve el teléfono en Android?
adb reboot bootloader           # reinicia en fastboot
fastboot devices                # ¿ve el teléfono en fastboot?
fastboot getvar product         # confirma el codename (spes)
fastboot reboot recovery        # reinicia en recovery
fastboot reboot                 # reinicia normal
```

Modo recovery manual: **Power + Volumen Arriba** (con el teléfono apagado).
Modo fastboot manual: **Power + Volumen Abajo**.
Si el teléfono se cuelga total: mantén **Power + Volumen Abajo ~10 s** (reinicio forzado).

## 2. Escenario: BOOTLOOP tras flashear crDroid (lo más común)

Un bootloop después de cambiar de ROM casi siempre se arregla. No entres en pánico:

```bash
# 1) Entra a fastboot (Power + Vol- o deja que el bootloop llegue a recovery y usa "Reboot to bootloader")
fastboot flash boot boot.img              # el de rom/crdroid-9.36/
fastboot flash vendor_boot vendor_boot.img
fastboot flash dtbo dtbo.img
fastboot flash vbmeta vbmeta.img
fastboot reboot recovery
# 2) En recovery: Format data / Factory reset  →  Apply update → adb sideload <ROM>.zip
# 3) Reiniciar al sistema
```

**Causa típica:** viniste de HyperOS sin hacer *Format data* (los datos cifrados
viejos no son compatibles) → format data y reinstala. Tus datos se pierden, tu
teléfono no.

**Otra causa típica:** Magisk parcheó el boot.img equivocado (HyperOS vs crDroid).
Solución: flashea el `boot.img` limpio de la carpeta correcta (comandos de arriba).

## 3. Escenario: bootloop tras root con Magisk

```bash
fastboot flash boot boot.img     # boot.img LIMPIO de tu ROM actual (sin Magisk)
fastboot reboot
```
Volverás a arrancar sin root. Para reintentar: instala la APK de Magisk de nuevo,
parchea y flashea. **Consejo anti-panic:** antes de flashear `magisk_patched.img`,
instala la APK de Magisk; si el boot parcheado no arranca, Magisk ofrece
"Restore Images" desde la app. Además puedes flashear Magisk como `init_boot`… no en
spes (A11 no tiene init_boot): si falla, el boot limpio siempre salva.

## 4. Escenario: recovery roto / no arranca recovery

```bash
fastboot flash boot boot.img
fastboot flash vendor_boot vendor_boot.img
fastboot reboot recovery
```
El recovery de crDroid vive dentro de boot/vendor_boot. Con esos dos archivos
recuperas recovery en segundos.

## 5. Escenario: quiero volver a HyperOS (stock)

1. Descarga la ROM Fastboot oficial `spes_global_images_OS1.0.3.0.TGCMIXM_...tgz`
   (enlaces oficiales de Xiaomi en el README de xiaomirom.com; es ~6.4 GB —
   descárgala CON TIEMPO y tenla guardada en el PC como seguro de vida).
2. `unzip`/`tar` y ejecuta `./flash_all.sh` (Linux) desde la carpeta extraída.
   **NUNCA** uses `flash_all_lock.sh` ni `flash_all_lock.bat`.
3. Alternativa ligera sin ROM Fastboot: recovery + sideload de la ROM Recovery
   oficial de HyperOS (zip ~4 GB).

## 6. Qué NO se puede arreglar fácilmente (hard brick real)

- Flashear imágenes de OTRO dispositivo (por eso el check `fastboot getvar product`).
- Corromper las particiones `xbl`, `abl`, `modem`, `devcfg` ( bootloader Qualcomm).
  Solo se recuperan por **EDL (modo 9008) con test-point** y programa autorizado
  (prog_firehose). Es el único caso que requiere abrir el teléfono.
- Re-bloquear con ROM modificada (regla de oro #1).
- En EDL: `prog_firehose_lite.elf` está en la ROM Fastboot (carpeta `images/`),
  pero la firma requiere credenciales que Xiaomi no da libremente.

## 7. Checklist antes de CADA flasheo

- [ ] SHA256/MD5 verificado de cada archivo
- [ ] `fastboot getvar product` = spes
- [ ] Batería ≥ 50 %
- [ ] Copia de seguridad hecha y copiada FUERA del teléfono
- [ ] ¿Es el boot.img de la ROM que está instalada?
- [ ] ¿Estoy seguro de no querer re-bloquear nunca con esto?

## 8. Orden recomendado para TU caso (día del desbloqueo)

1. MiUnlockTool → desbloqueo (borra todo, es normal)
2. Arranca HyperOS, salta todo el setup, activa USB debugging
3. Verifica `fastboot getvar product` = spes
4. Flashea crDroid (boot, vendor_boot, dtbo, vbmeta) → recovery → **Format data** → sideload
5. Primer arranque de crDroid (puede tardar 5–10 min: es normal)
6. Instala Magisk APK → parchea `rom/crdroid-9.36/boot.img` → flash → root
7. Activa Signature Spoofing → microG + FakeStore + Aurora/F-Droid
8. Copia de seguridad NANDROID (TWRP opcional) o Swift Backup para adelante

#!/usr/bin/env bash
# root-spes.sh — automatización guiada del proceso de root del Redmi Note 11 (spes)
# Basada en README.md y SAFETY.md. Ejecutar desde la raíz del repo en Linux.
# Fases: check | unlock | flash | root | microg | all
#
#   ./scripts/root-spes.sh check
#   ./scripts/root-spes.sh flash
#   ./scripts/root-spes.sh all
#
# Nada de lo que borra datos se ejecuta sin confirmación explícita.
# Este script NUNCA re-bloquea el bootloader (regla de oro 1 de SAFETY.md).
set -euo pipefail

cd "$(dirname "$0")/.."

CRD_DIR="rom/crdroid-9.36"
ROM_ZIP="crDroidAndroid-13.0-20260510-spes-v9.36-Vanilla.zip"
ROM_SHA256="6c7070d684f03564fcbc38594572fbc67aa3cd33dbe1738dc5c88cbe868dbae3"
DTBO_SHA256=""   # si añades el SHA256 de dtbo.img, se verifica también

say()  { printf '\n\033[1;36m==> %s\033[0m\n' "$*"; }
warn() { printf '\033[1;33m⚠  %s\033[0m\n' "$*"; }
die()  { printf '\033[1;31m✗ %s\033[0m\n' "$*" >&2; exit 1; }

confirm() {
    read -r -p "¿Continuar? [y/N] " a
    [[ "$a" == "y" || "$a" == "Y" ]] || die "Cancelado por el usuario."
}

need_tools() {
    command -v adb >/dev/null      || die "adb no está en el PATH (unzip tools/platform-tools-linux.zip)."
    command -v fastboot >/dev/null || die "fastboot no está en el PATH."
    command -v sha256sum >/dev/null || die "sha256sum no disponible."
}

require_spes() {
    say "Verificando dispositivo en fastboot (checklist SAFETY.md §7)"
    fastboot devices | grep -q . || die "No hay ningún dispositivo en modo fastboot (Power + Vol-)."
    local prod
    prod=$(fastboot getvar product 2>&1 | grep -o 'spes' | head -1)
    [[ "$prod" == "spes" ]] || die "El dispositivo NO es spes: $(fastboot getvar product 2>&1 | head -1). ABORTADO."
    echo "   product = spes ✓"
}

verify_rom() {
    say "Reensamblando y verificando la ROM de crDroid"
    [[ -d "$CRD_DIR" ]] || die "No existe $CRD_DIR (clon incompleto)."
    cat "$CRD_DIR"/crDroid-9.36-Vanilla.zip.*.part > "/tmp/$ROM_ZIP"
    cat "$CRD_DIR"/boot.img.*.part > /tmp/crd-boot.img
    echo "$(sha256sum "/tmp/$ROM_ZIP")"
    echo -n "$ROM_SHA256  /tmp/$ROM_ZIP" | sha256sum -c - \
        || die "SHA256 de la ROM NO coincide. No flashees nada."
    [[ -n "$DTBO_SHA256" ]] && echo "$DTBO_SHA256  $CRD_DIR/dtbo.img" | sha256sum -c -
    echo "   ROM verificada ✓"
}

phase_check() {
    need_tools
    say "Comprobando archivos del repo"
    for f in "$CRD_DIR"/dtbo.img "$CRD_DIR"/vbmeta.img "$CRD_DIR"/vendor_boot.img \
             boot.img tools/Magisk-v31.1.apk tools/platform-tools-linux.zip; do
        [[ -f "$f" ]] || die "Falta $f"
        echo "   ✓ $f"
    done
    verify_rom
    say "Comprobando dispositivos conectados"
    adb devices
    echo "   (si aparece 'unauthorized', acepta el diálogo en el teléfono)"
    say "Entorno listo. Batería ≥ 50 % y backup hecho fuera del teléfono antes de seguir."
}

phase_unlock() {
    need_tools
    say "Fase 1: desbloqueo del bootloader"
    warn "Esto BORRA TODOS los datos del teléfono (SAFETY.md §0.7)."
    warn "Exige el plazo de Mi Unlock (168 h) ya cumplido y la cuenta Mi enlazada."
    confirm
    if [[ -d MiUnlockTool-main ]]; then
        sudo python3 MiUnlockTool-main/main.py
    else
        unzip -o tools/MiUnlockTool-main.zip
        pip3 install -r MiUnlockTool-main/requirements.txt
        sudo python3 MiUnlockTool-main/main.py
    fi
    say "Desbloqueado. Arranca HyperOS, salta el setup y activa USB debugging."
    echo "   Después ejecuta: ./scripts/root-spes.sh flash"
}

phase_flash() {
    need_tools
    say "Fase 2: flasheo de crDroid 9.36"
    warn "Viene de HyperOS: el primer arranque de recovery exige FORMAT DATA (borra todo)."
    confirm
    verify_rom
    adb reboot bootloader
    sleep 5
    require_spes
    fastboot flash boot /tmp/crd-boot.img
    fastboot flash vendor_boot "$CRD_DIR/vendor_boot.img"
    fastboot flash dtbo "$CRD_DIR/dtbo.img"
    fastboot flash vbmeta "$CRD_DIR/vbmeta.img"
    fastboot reboot recovery
    say "En el recovery del teléfono:"
    echo "   1) Format data / Factory reset"
    echo "   2) Apply update → adb sideload"
    confirm
    adb wait-for-device
    adb sideload "/tmp/$ROM_ZIP"
    say "Sideload terminado. Reinicia al sistema desde el recovery."
    warn "El primer arranque tarda 5–10 min: es normal, NO interrumpas (§0.5)."
}

phase_root() {
    need_tools
    say "Fase 3: root con Magisk"
    [[ -f "$CRD_DIR/boot.img" || -f /tmp/crd-boot.img ]] || die "No encuentro el boot.img de crDroid."
    local boot_src="/tmp/crd-boot.img"
    [[ -f "$boot_src" ]] || boot_src="$CRD_DIR/boot.img"
    warn "Se va a flashear un boot parcheado sobre crDroid. Si bootloopea, el fix está en SAFETY.md §3."
    confirm
    adb install tools/Magisk-v31.1.apk
    adb push "$boot_src" /sdcard/Download/boot-crdroid.img
    echo ""
    echo "   EN EL TELÉFONO, ahora:"
    echo "     1) Abre Magisk → Instalar → Seleccionar y parchear un archivo"
    echo "     2) Elige Download/boot-crdroid.img"
    echo "     3) Espera a que termine ('All done')"
    read -r -p "   Pulsa Enter cuando Magisk haya terminado..." _
    adb pull /sdcard/Download/ "$(mktemp -d magiskout-XXXX)" >/dev/null
    local patched
    patched=$(find magiskout-* -name 'magisk_patched-*.img' | head -1)
    [[ -n "$patched" ]] || die "No se encontró magisk_patched-*.img en Descargas."
    echo "   Imagen parcheada: $patched"
    adb reboot bootloader
    sleep 5
    require_spes
    fastboot flash boot "$patched"
    fastboot reboot
    say "Al arrancar, abre Magisk: debe decir 'Instalado'."
    echo "   Si bootloopea: fastboot flash boot $boot_src  (boot limpio, §3 SAFETY.md)"
}

phase_microg() {
    need_tools
    say "Fase 4: microG"
    echo "   1) En el teléfono: crDroid Settings → misc → Signature Spoofing: ON (manual)"
    confirm
    adb install microg/microG-GmsCore-com.android.vending-84022636-hw.apk
    adb install microg/FakeStore-com.android.vending-83700037.apk
    adb install microg/AuroraStore_76.apk
    adb install microg/F-Droid.apk || true
    say "microG instalado. Abre la app microG y completa su propio asistente de permisos."
}

main() {
    case "${1:-}" in
        check)  phase_check ;;
        unlock) phase_unlock ;;
        flash)  phase_flash ;;
        root)   phase_root ;;
        microg) phase_microg ;;
        all)
            phase_check
            phase_unlock
            phase_flash
            phase_root
            phase_microg
            ;;
        *) sed -n '2,8p' "$0"; exit 1 ;;
    esac
}

main "$@"

#!/usr/bin/env bash
# Rescate automático por USB: lanza scrcpy apenas el teléfono se conecta.
# Instalación (Linux, PC):
#   sudo cp scrcpy-usb-autostart.sh /usr/local/bin/ && sudo chmod +x /usr/local/bin/scrcpy-usb-autostart.sh
#   sudo cp 99-scrcpy.rules /etc/udev/rules.d/ && sudo udevadm control --reload
# Requisitos: adb y scrcpy en el PATH (o edita las rutas abajo).
set -u
ADB="${ADB:-adb}"
SCRCPY="${SCRCPY:-scrcpy}"
LOG=/tmp/scrcpy-autostart.log
echo "$(date) udev disparó rescate" >> "$LOG"

(
  sleep 2
  # Espera hasta 60 s a que adb vea el dispositivo (autorización RSA pre-guardada)
  for i in $(seq 1 60); do
    dev=$("$ADB" devices | awk 'NR==2 && $2=="device" {print $1}')
    [ -n "${dev:-}" ] && break
    # Si dice "unauthorized", la clave RSA de ESTE PC no está en el teléfono: revisa RESCUE.md
    sleep 1
  done
  [ -z "${dev:-}" ] && { echo "$(date) sin dispositivo autorizado" >> "$LOG"; exit 1; }

  # Modo rescate: no apagar pantalla al cerrar, mantener despierto mientras esté enchufado
  exec "$SCRCPY" --stay-awake --no-power-on --window-title "Rescate $dev" >> "$LOG" 2>&1
) &
disown

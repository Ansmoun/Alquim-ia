# 🆘 Rescate por scrcpy — usa el teléfono desde el PC si se rompe la pantalla

Escenario: pantalla rota (o táctil rota) pero el teléfono arranca. Con esta
configuración **preparada HOY**, mañana conectas el USB y el teléfono aparece
en tu PC con control total de ratón y teclado, sin tocar el teléfono.

> ⚠️ Esto solo funciona si lo configuras AHORA, con la pantalla funcionando.
> Con pantalla ya rota y sin ADB autorizado, no hay rescate por software.

## Parte 1 — En el teléfono (hazlo HOY, pantalla funcionando)

1. **Opciones de desarrollador → Depuración USB: ACTIVADA**
2. Conecta al PC → en el diálogo del teléfono marca
   **"Permitir siempre desde esta computadora"** → Aceptar.
   *(Esto guarda la clave RSA de tu PC dentro del teléfono: es la pieza clave
   del rescate. Sin ella, con pantalla rota no podrías autorizar.)*
3. Opciones de desarrollador → **Revocar autorizaciones USB: NO tocar**
   (nunca revocar).
4. (Opcional pero recomendado) Depuración inalámbrica activada también,
   por si el puerto USB fuera el dañado.

## Parte 2 — En el PC (Linux)

```bash
unzip -o tools/platform-tools-linux.zip      # adb
tar xzf tools/scrcpy-linux-x86_64-v5.0.1.tar.gz   # scrcpy
# pon adb y scrcpy en el PATH (p. ej. ~/.local/bin)
sudo cp tools/scrcpy-rescue/scrcpy-usb-autostart.sh /usr/local/bin/
sudo chmod +x /usr/local/bin/scrcpy-usb-autostart.sh
sudo cp tools/scrcpy-rescue/99-scrcpy.rules /etc/udev/rules.d/
sudo udevadm control --reload
```

Probación: conecta el teléfono → scrcpy debe abrir la ventana solo.

## Qué hace el autoarranque

- udev detecta la conexión USB del teléfono (vendors 18d1/2717)
- espera a que adb lo vea **autorizado** (tu PC ya está en su lista blanca)
- lanza `scrcpy --stay-awake --no-power-on`:
  - pantalla del teléfono encendida permanentemente mientras esté enchufado
  - tu ratón/teclado controlan el teléfono **aunque el táctil esté roto**
    (scrcpy inyecta los eventos por ADB, no por el táctil)

## Mejoras con root (después de desbloquear)

1. **ADB siempre encendido al arrancar**: crea un script Magisk
   (`/data/adb/service.d/adb-always.sh`):
   ```sh
   #!/system/bin/sh
   setprop persist.sys.usb.config adb,mtp
   resetprop persist.sys.usb.config adb,mtp
   ```
   Con esto ADB nace encendido aunque nadie haya desbloqueado la pantalla.
2. **Copia tu clave RSA autorizada**: respalda `/data/misc/adb/adb_keys` —
   si algún día haces factory reset, puedes restaurarla (necesitas recovery
   para copiarla, pero al menos la tienes).
3. `scrcpy --tcpip=IP` para control por WiFi (activa Depuración inalámbrica).

## Límites honestos

- **Pantalla rota pero teléfono arranca** → rescate 100 % con lo de arriba.
- **Teléfono no arranca (bootloop)** → fastboot/recovery funcionan sin pantalla:
  puedes reflashear (SAFETY.md §2) aunque no veas nada.
- **Pantalla rota Y depuración USB nunca activada/autorizada** → no hay rescate
  por software; solo EDL con test-point (SAFETY.md §6). Por eso se configura HOY.
- Si el **puerto USB** es lo roto: usa Depuración inalámbrica (WiFi).

# webtest — pruebas E2E del WebView en el sandbox

Prueba `assets/www/index.html` en Chrome headless con un puente `Android` simulado
(`mock_bridge.js`, fiel a `MainActivity.kt`). Sirve para validar cambios de UI sin
compilar ni instalar el APK.

## Requisitos

```
pip install playwright
python3 -m playwright install chromium
```

## Uso (desde `android/`)

```
python3 webtest/webtest.py
```

Chequea: carga del avatar VRM (hint desaparece), ausencia de errores JS, estado del
motor, panel de ajustes, lista de modelos, envío de mensaje, respuesta del bot y
llegada de mensajes al puente. Deja capturas `captura-avatar.png` y `captura-chat.png`.

## Sandbox sin librerías del sistema

Si faltan librerías del sistema, extráelas a un prefijo local:

```
apt-get -o Dir::State::Lists=$TMP/lists update
apt-get -o Dir::State::Lists=$TMP/lists download libglib2.0-0t64 libnss3 libnspr4 \
  libasound2t64 libatk1.0-0t64 libatk-bridge2.0-0t64 libatspi2.0-0t64 libdbus-1-3 \
  libgbm1 libx11-6 libxcb1 libxcomposite1 libxdamage1 libxext6 libxfixes3 \
  libxkbcommon0 libxrandr2 libdrm2 libxau6 libxdmcp6 libxi6 libxrender1 \
  fontconfig-config fonts-dejavu-core libfontconfig1
for f in *.deb; do dpkg-deb -x "$f" $PREFIX/root/; done
export LD_LIBRARY_PATH=$PREFIX/root/usr/lib/x86_64-linux-gnu
export FONTCONFIG_FILE=$PREFIX/fonts.conf   # <dir> apuntando a $PREFIX/root/usr/share/fonts
```

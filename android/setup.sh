#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

VERSION="${1:-v1.0.0}"
DEST="app/src/main/cpp/llama.cpp"

if [ ! -d "$DEST" ]; then
    git clone --depth 1 --branch "$VERSION" https://github.com/ggml-org/llama.cpp "$DEST"
    echo "llama.cpp $VERSION clonado en $DEST"
else
    echo "llama.cpp ya existe en $DEST (borra la carpeta para reclonar)."
fi

AVATARES="../ai/avatar"
WWW="app/src/main/assets/www"
for f in AvatarSample_A.vrm idle.vrma; do
    if [ -f "$AVATARES/$f" ] && [ ! -f "$WWW/$f" ]; then
        cp "$AVATARES/$f" "$WWW/"
        echo "copiado $f a $WWW/"
    fi
done

echo "Listo: gradle assembleDebug (o abre android/ en Android Studio)."

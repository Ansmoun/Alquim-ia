#!/usr/bin/env bash
set -euo pipefail
cd "$(dirname "$0")"

DEST="app/src/main/cpp/llama.cpp"
VERSION="${1:-v1.0.0}"

if [ -d "$DEST" ]; then
    echo "llama.cpp ya existe en $DEST (versión: $(git -C $DEST describe --tags 2>/dev/null || echo '?'))."
    echo "Para cambiar de versión: rm -rf $DEST && ./setup.sh <tag>"
    exit 0
fi

git clone --depth 1 --branch "$VERSION" https://github.com/ggml-org/llama.cpp "$DEST"
echo "llama.cpp $VERSION clonado en $DEST"

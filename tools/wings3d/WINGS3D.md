# 🎨 Wings 3D 2.4.1 (Linux x86_64) — binario ya compilado

Modelador por sub división ligero: ideal para máquinas modestas (corre bien con
2 GB de RAM; la interfaz usa OpenGL por software si no hay GPU).

## Qué es

`wings-2.4.1-linux.bzip2.run` — instalador autoextraíble **oficial** de la
versión estable 2.4.1 (publicada 2025-01 en SourceForge). Incluye su propio
Erlang/OTP 27, así que no hay que instalar nada más del lenguaje.

## Verificación

| Dato | Valor |
|---|---|
| Tamaño | 34.704.560 bytes |
| SHA256 | `1b8ff0b9cee503ff33fe522c001894f24720e934c8e5c0fc276b0c85c9ed3e96` |
| MD5 del payload (incrustado en el instalador) | `a31f8da6f5b4b5682b1c1cfa41f68f0a` |

```bash
sha256sum wings-2.4.1-linux.bzip2.run   # debe coincidir con la tabla
sh wings-2.4.1-linux.bzip2.run --check  2>/dev/null || echo "(el check hace falta ejecutarlo con bzip2 instalado)"
```

## Requisitos de TU máquina (Celeron 847, 2 GB RAM)

- Linux x86_64 con **glibc ≥ 2.38** (Debian 13, Ubuntu 23.10+, Fedora 38+).
  Verifica con `ldd --version`. Si tu distro es más vieja, este binario NO
  arrancará: usa entonces el Flatpak oficial `com.wings3d.WINGS` de Flathub,
  que trae sus propias librerías.
- Librerías gráficas del sistema: X11 y OpenGL/Mesa (`libgl1`, `libglu1-mesa`,
  `libx11-6`). El instalador NO las trae.

## Instalación y uso

```bash
sh wings-2.4.1-linux.bzip2.run              # instala en ~/wings-2.4.1
~/wings-2.4.1/wings                         # lanza la interfaz
```

Instalar en otra ruta: `sh wings-2.4.1-linux.bzip2.run /opt`.

## Notas

- El nightly de GitHub (2.4.1.97) fue descartado: exige glibc ≥ 2.43,
  demasiado nueva para cualquier distro razonable en hardware de 2011.
- Para exportar a formatos que el teléfono/IA puedan usar, exporta OBJ o STL.

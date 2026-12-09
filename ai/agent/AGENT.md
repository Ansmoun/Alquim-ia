# 🤖 IA agéntica local — cerebro 3B + agente funcional

Cerebro: **Qwen2.5-3B-Instruct Q4_K_M** (~1.93 GB) — el punto dulce para agentes
en el SD680: sigue herramientas/JSON mucho mejor que 1.5B y cabe entero en RAM
con contexto de 8k.

SHA256 del zip original verificado en descarga:
```
9c9f56a391a3abbd5b89d0245bf6106081bcc3173119d4229235dd9d23253f94
```

## 1. Reensamblar en tu PC

```bash
cd ai/agent
cat brain-3B-Q4_K_M.gguf.*.part > Qwen2.5-3B-Instruct-Q4_K_M.gguf
sha256sum Qwen2.5-3B-Instruct-Q4_K_M.gguf   # debe dar el hash de arriba
```

Cópialo al teléfono junto con `mini-agent.py`.

## 2. En Termux

```bash
pkg update && pkg install llama-cpp python -y
# si llama-cpp no está en tu repo: pkg install cmake clang git
#   git clone --depth 1 https://github.com/ggml-org/llama.cpp && cd llama.cpp
#   cmake -B build -DGGML_NATIVE=ON && cmake --build build -j4
pip install requests   # (mini-agent usa solo stdlib, requests por si extiendes)

llama-server -m /sdcard/Download/Qwen2.5-3B-Instruct-Q4_K_M.gguf \
  -c 8192 -t 4 --port 8080 &
```

## 3. Usar el agente

```bash
python mini-agent.py "revisa el espacio libre y los 5 procesos que más RAM consumen"
python mini-agent.py --dry-run "borra el caché de Termux"        # seguro: no ejecuta
python mini-agent.py --max-steps 20 "descarga con curl el título de example.com y resúmelo"
```

El agente razona paso a paso (bucle ReAct): elige herramienta → ejecuta → lee
resultado → repite hasta dar `FINAL:`. Herramientas: `run_shell`, `read_file`,
`write_file`. Filtro anti-comandos destructivos incluido (`rm -rf /`, `mkfs`, `dd`).

## Expectativas honestas

- **~2–3 tok/s** con el 3B en Q4 en el SD680: cada paso del agente tarda 10–40 s.
  Un objetivo de 6–10 pasos = **2–6 minutos**. Es lento pero REAL y offline.
- Si necesitas respuestas rápidas, usa el modelo 1.5B del chat como cerebro
  (misma mecánica, mitad de tiempo, peor seguimiento de herramientas).
- Contexto `-c 8192` permite sesiones de agente largas; bajar a 4096 si falta RAM.
- Para "agente con memoria persistente" anímale a que se autoescriba notas con
  `write_file` — funciona sorprendentemente bien con Qwen2.5-3B.

## ¿Por qué no 6B/7B?

La generación en CPU está limitada por el ancho de banda de la RAM (LPDDR4X
~6–8 GB/s efectivos): 7B Q4 (~4.3 GB) daría ~1 tok/s y, con KV-cache y el
sistema, entraría en swap → inusable. El 3B es el máximo práctico de
calidad/velocidad en este hardware.

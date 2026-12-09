# 🤖 IA local en tu Redmi Note 11 — modelos GGUF incluidos

Modelos cuantizados (Q4_K_M) optimizados para CPU (SD680) y 6 GB de RAM.
Fuente original: [bartowski en HuggingFace](https://huggingface.co/bartowski).

| Modelo | Carpeta | Uso | Tamaño |
|---|---|---|---|
| `Qwen2.5-Coder-1.5B-Q4_K_M` | `ai/coder/` | Programación (autocompletar, explicar código, bash/python) | ~986 MB |
| `Qwen2.5-1.5B-Chat-Q4_K_M` | `ai/chat/` | Chat general, razona bien en español | ~986 MB |

## Reensamblar en tu PC

```bash
cd ai/coder && cat coder-1.5B-Q4_K_M.gguf.*.part > Qwen2.5-Coder-1.5B-Q4_K_M.gguf
cd ../chat && cat chat-1.5B-Q4_K_M.gguf.*.part > Qwen2.5-1.5B-Chat-Q4_K_M.gguf

# Verificación (SHA256, deben coincidir exactamente)
sha256sum ../*.gguf
# chat:  1adf0b11065d8ad2e8123ea110d1ec956dab4ab038eab665614adba04b6c3370
# coder: f530705d447660a4336c329981af164b471b60b974b1d808d57e8ec9fe23b239
```

Cópialos al teléfono (USB/ADB) a `Download/` o donde quieras.

## Uso en Termux (sin root necesario, mejor con root)

```bash
pkg update && pkg install llama-cpp        # o compila: pkg install git cmake clang && git clone --depth 1 https://github.com/ggml-org/llama.cpp
```

Si `pkg install llama-cpp` no existe en tu repo, usa la app **ChatterUI** (F-Droid/GitHub):
interfaz gráfica para GGUF, carga el `.gguf` directamente, sin compilar nada.

### CLI (llama.cpp)

```bash
# Chat
llama-cli -m /sdcard/Download/Qwen2.5-1.5B-Chat-Q4_K_M.gguf -c 4096 -t 4 --temp 0.7

# Programación
llama-cli -m /sdcard/Download/Qwen2.5-Coder-1.5B-Q4_K_M.gguf -c 8192 -t 4 --temp 0.2

# Servidor OpenAI-compatible (usa cualquier app/cliente en localhost:8080)
llama-server -m /sdcard/Download/Qwen2.5-1.5B-Chat-Q4_K_M.gguf -c 4096 -t 4 --port 8080
```

### Consejos de rendimiento en el SD680

- `-t 4` (4 hilos A73): el punto dulce. `-t 8` suele ser PEOR (los A53 arrastran).
- `-c 4096`: contexto. Más contexto = más RAM y más lento. Para coder, 8192 va bien.
- Velocidad esperada: **~3–6 tokens/s** con 1.5B Q4. Suficiente para leer mientras
  escribe; no esperes velocidad de servidor.
- Deja **≥ 1.5 GB de RAM libres** además del modelo. Con crDroid vanilla+microG
  tienes de sobra. Cierra apps en segundo plano antes de sesiones largas.
- Sin GPU: NO uses `-ngl` con Vulkan en Adreno 610, es más lento que CPU.

### Ajuste fino de prompts

- Chat (español): "Eres un asistente que responde en español, conciso y directo."
- Coder: pide el lenguaje explícitamente ("en Python 3, con type hints") — mejora mucho.
- Temperatura: chat 0.7, código 0.2. Máx tokens: `-n 1024` para no esperar de más.

## Por qué estos modelos

- **Qwen2.5-Coder 1.5B**: el mejor modelo de código en su clase de tamaño (compite
  con modelos de 7B de hace 2 años); ideal para autocompletar y explicar.
- **Qwen2.5-1.5B Instruct**: excelente español para su tamaño, muy estable en Q4.
- Ambos caben en RAM con espacio de sobra incluso con microG corriendo.

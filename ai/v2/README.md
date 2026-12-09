# Modelos IA v2 — Estándar diciembre 2026 (relación peso/potencia óptima)

> Sustituye la generación v1 (`ai/coder`, `ai/chat`, `ai/agent`). Los modelos Qwen2.5 v1
> se conservan como respaldo probado, pero **esta es la generación a usar**.
> Todos los benchmarks citados son de la generación de modelos actual (2026), no datos viejos.

---

## 1. Los 3 roles y qué modelo cumple cada uno

| Rol | Modelo | Q4_K_M | Por qué es el mejor peso/potencia ahora |
|---|---|---|---|
| 🧠 **Cerebro** — código preciso + agente + chat serio | **Qwen3.5-4B** (unsloth) | 2.74 GB | 67.0 % BFCL V4 (benchmark on-device de Luxand, líder en score/GB), GPQA-Diamond 76.2, multimodal, contexto 262k. El 4B actual rinde más que varios 7B de 2025. |
| 💬 **Chat/Razonamiento + memoria larga** | **Granite 4.1-3B** (ibm-granite oficial) | 2.10 GB | Arquitectura híbrida Mamba2: decodifica rápido en CPU puro (sin GPU) y su contexto 128k cuesta muy poco de RAM (KV cache mínimo). Ideal para no "olvidar a las 3 interacciones". |
| 🎛️ **Coordinador ultraligero** | **LFM2.5-1.2B-Instruct** (LiquidAI oficial) | 0.73 GB | Diseñado edge-first: single-shot tool calls, ~2× más rápido que densos equivalentes en CPU. **Usar la variante Instruct** (la "Thinking" piensa siempre y mata la latencia). |

**Opcional no descargado (cuarto escalón rápido):** `Qwen3.5-0.8B Q4_K_M` (0.53 GB),
mismo repo unsloth. Dilo y lo subo.

**Visión (imágenes):** Qwen3.5-4B es multimodal, pero llama.cpp necesita el archivo
`mmproj` aparte (no descargado para ahorrar espacio). Si lo quieres, lo subo.

---

## 2. SHA256 — verifica tras reensamblar

```
00fe7986ff5f6b463e62455821146049db6f9313603938a70800d1fb69ef11a4  Qwen3.5-4B-Q4_K_M.gguf           (2.740.937.888 B, 30 partes)
662b0626cd58f443baea23559b469df6576a81d349649c59413b36a9fb32eb29  granite-4.1-3b-Q4_K_M.gguf      (2.099.501.664 B, 23 partes)
b1b3de114215d9507409a662a501a631095a479a419584e8a2ded6304b19b4f5  LFM2.5-1.2B-Instruct-Q4_K_M.gguf (730.895.168 B, 8 partes)
```

---

## 3. Reensamblado (en el teléfono o PC)

```bash
cd Qwen3.5-4B &&  cat q35-4b.gguf.*.part  > Qwen3.5-4B-Q4_K_M.gguf
cd granite     &&  cat granite-3b.gguf.*.part > granite-4.1-3b-Q4_K_M.gguf
cd lfm25       &&  cat lfm25-1.2b.gguf.*.part > LFM2.5-1.2B-Instruct-Q4_K_M.gguf
sha256sum -c ../SHA256SUMS   # (los valores están arriba)
```

⚠️ Con tu internet de 120 Kb/s: **descarga LFM2.5 primero** (0.73 GB = el más rápido de
tener funcionando y ya cumple el rol de coordinador), luego Granite, y el 4B al final
(2.74 GB ≈ 6–7 h a velocidad plena). Git calcula deltas por partes, así que puedes
retomar si se corta: lo descargado queda en el objeto ya recibido.

---

## 4. Servir cada modelo con llama.cpp (Termux)

Compila una vez: `pkg install git cmake clang && git clone --depth 1 https://github.com/ggml-org/llama.cpp && cd llama.cpp && cmake -B build -DGGML_NATIVE=ON && cmake --build build -j$(nproc) --target llama-server llama-cli`

```bash
# 🎛️ Coordinador (puerto 8081) — contexto corto = respuesta inmediata
llama-server -m LFM2.5-1.2B-Instruct-Q4_K_M.gguf -c 4096 --port 8081 -t 4 -ngl 0

# 💬 Chat/memoria (puerto 8082) — contexto grande BARATO gracias a Mamba2
llama-server -m granite-4.1-3b-Q4_K_M.gguf -c 32768 --port 8082 -t 4 -ngl 0

# 🧠 Cerebro (puerto 8080) — contexto moderado: la KV cache es lo caro aquí
llama-server -m Qwen3.5-4B-Q4_K_M.gguf -c 8192 --port 8080 -t 4 -ngl 0
```

Reglas de RAM (con ~4.5 GB libres tras crDroid+microG):
- **Nunca dos modelos grandes a la vez.** 4B (2.74 + ~0.5 KV) + coordinador (0.73) cabe;
  4B + Granite (2.1) va justo y provoca swap = congelamiento.
- La KV cache del 4B crece ~0.27 GB por cada 8k de contexto → `-c 8192` es el techo sano.
- Granite es la excepción: 32k de contexto le cuesta apenas unos cientos de MB.
- `--mlock` si quieres evitar que el kernel expulse pesos a swap.

---

## 5. Velocidad esperada en tu SD680 (Adreno 610 sin aceleración útil)

| Modelo | Decodificación | Primer token | Uso recomendado |
|---|---|---|---|
| LFM2.5-1.2B | ~6–9 tok/s | ~1–2 s | Coordinador, tool calls, respuestas cortas |
| Granite 4.1-3B | ~2.5–4 tok/s | ~2–4 s | Chat largo, memoria de sesión |
| Qwen3.5-4B | ~1.3–1.7 tok/s | ~4–6 s | Código, agentes, razonamiento duro (por fases) |

El límite es el ancho de banda de la LPDDR4X (~6–8 GB/s): velocidad ≈ ancho_banda / bytes_del_modelo.

---

## 6. Alternancia entre modelos (tu requisito 4)

Las tres IAs interoperan porque **las tres hablan el mismo protocolo OpenAI**
(`/v1/chat/completions`) y las tres tienen tool-calling nativo soportado por las
plantillas de chat de llama.cpp.

Dos patrones:

**A. Multi-puerto (simple, sin dependencias):** cada modelo en su puerto; tu programa
elige a qué puerto mandar cada paso. Coste de "alternar": 0, pero los pesos residentes
comen RAM → solo combina coordinador + 1 grande.

**B. llama-swap (transparente):** un proxy en un solo puerto; según el campo `"model"`
del request descarga el modelo activo y carga el pedido. Coste: 10–20 s de swap +
reprocesado del KV. Regla de oro: **agrupa por fases** (fase coordinador → fase cerebro
→ fase coordinador), no alterne en cada paso.

Para tu harness: `mini-agent.py` (en `ai/agent/`) ya sirve de referencia — solo cambia
la URL/puerto y el campo `"model"` por request. El coordinador LFM2.5 interpreta el
prompt del usuario, emite el `TOOL:`/`ARG:` o deriva al 4B, y el avatar lee las etiquetas
de emoción (`[emoción: feliz]`) que cualquiera de los tres puede emitir en su respuesta.

---

## 7. Fuentes de los benchmarks (estándar actual)

- Qwen3.5-4B: 67.0 % BFCL V4 — ranking on-device de Luxand (dic 2026), GPQA-D 76.2,
  contexto 262k — repos oficiales Qwen/unsloth (Apache 2.0).
- Granite 4.1-3B: híbrido Mamba2/transformer, ctx 128k — IBM Granite oficial.
- LFM2.5-1.2B: serie edge-first de LiquidAI, variante Instruct recomendada sobre Thinking
  para latencia — LiquidAI oficial.

Guía descartada por antigüedad: Llama 3.2, Phi-4-mini, SmolLM3 (inferiores en score/GB a los de arriba).

#!/usr/bin/env python3
"""
mini-agent.py — IA agéntica local para Termux (spes).
Habla con llama-server (llama.cpp) en localhost y ejecuta herramientas
en un bucle ReAct. Pensado para Qwen2.5-3B-Instruct.

Uso:
  1) Arranca el servidor:
     llama-server -m /sdcard/Download/Qwen2.5-3B-Instruct-Q4_K_M.gguf \
       -c 8192 -t 4 --port 8080 &
  2) pip install requests
  3) python mini-agent.py "revisa el espacio en disco y dime qué borrar"

Banderas:
  --dry-run    muestra los comandos que ejecutaría sin ejecutarlos
  --max-steps  límite de pasos (default 12)
"""
import argparse, json, re, shlex, subprocess, sys
import urllib.request

API = "http://127.0.0.1:8080/v1/chat/completions"
MODEL = "local"

TOOLS_PROMPT = """Eres un agente que opera en un teléfono Android con Termux.
Tienes estas herramientas, invócalas UNA por turno con esta sintaxis exacta:

TOOL: run_shell
ARG: {\"cmd\": \"...\"}          (comando sh)

TOOL: read_file
ARG: {\"path\": \"...\"}

TOOL: write_file
ARG: {\"path\": \"...\", \"text\": \"...\"}

Después de CADA herramienta recibirá RESULTADO. Cuando tengas la respuesta
final para el usuario, responde EXACTAMENTE:

FINAL: <tu respuesta en español, concisa>

Reglas:
- Un solo TOOL: por mensaje. Nunca escribas 'RESULTADO': esos mensajes
  solo los emite el sistema tras ejecutar tu herramienta. Nunca inventes
  datos ni avances si no recibiste RESULTADO real.
- Comandos peligrosos (rm -rf /, mkfs, dd) están PROHIBIDOS.
- Prefiere comandos disponibles en Termux: ls, df, ps, cat, grep, curl, pkg, uname.
"""

def call_model(messages, max_tokens=700, temp=0.3):
    body = json.dumps({"model": MODEL, "messages": messages,
                       "max_tokens": max_tokens, "temperature": temp}).encode()
    req = urllib.request.Request(API, data=body,
                                 headers={"Content-Type": "application/json"})
    with urllib.request.urlopen(req, timeout=600) as r:
        return json.loads(r.read())["choices"][0]["message"]["content"]

def tool_run_shell(arg, dry):
    cmd = arg.get("cmd", "")
    if dry:
        return f"[dry-run] no ejecutado: {cmd}"
    if re.search(r"rm\s+-rf\s+[/~]\s*$|mkfs|dd\s+if=", cmd):
        return "DENEGADO por seguridad"
    try:
        out = subprocess.run(cmd, shell=True, capture_output=True, text=True, timeout=60)
        return (out.stdout + out.stderr).strip()[:4000] or "(sin salida)"
    except Exception as e:
        return f"ERROR: {e!r}"

def tool_read_file(arg, dry):
    if dry:
        return "[dry-run]"
    try:
        return open(arg["path"], encoding="utf-8", errors="replace").read()[:4000]
    except Exception as e:
        return f"ERROR: {e!r}"

def tool_write_file(arg, dry):
    if dry:
        return f"[dry-run] escribiría {arg.get('path')}"
    try:
        with open(arg["path"], "w", encoding="utf-8") as f:
            f.write(arg.get("text", ""))
        return f"OK: escrito {arg.get('path')} ({len(arg.get('text',''))} bytes)"
    except Exception as e:
        return f"ERROR: {e!r}"

TOOLS = {"run_shell": tool_run_shell, "read_file": tool_read_file,
         "write_file": tool_write_file}

def parse_tool(text):
    m = re.search(r"TOOL:\s*(\w+)\s*\nARG:\s*(\{.*\})", text, re.S)
    if not m:
        return None, None
    try:
        return m.group(1), json.loads(m.group(2))
    except json.JSONDecodeError:
        return None, None

def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("objetivo", nargs="+")
    ap.add_argument("--dry-run", action="store_true")
    ap.add_argument("--max-steps", type=int, default=12)
    args = ap.parse_args()
    objetivo = " ".join(args.objetivo)

    messages = [{"role": "system", "content": TOOLS_PROMPT},
                {"role": "user", "content": "OBJETIVO: " + objetivo}]
    for step in range(1, args.max_steps + 1):
        print(f"\n── paso {step} ──────────────────────────")
        try:
            reply = call_model(messages)
        except Exception as e:
            print("ERROR de conexión con llama-server:", e)
            print("¿Está corriendo?  llama-server -m <modelo> -c 8192 -t 4 --port 8080 &")
            sys.exit(1)
        print(reply.strip()[:800])
        has_tool = "TOOL:" in reply
        has_final = "FINAL:" in reply
        invented = re.search(r"RESULTADO\s*[:\u003a]", reply) is not None
        if invented or (has_tool and has_final):
            messages.append({"role": "assistant", "content": reply})
            messages.append({"role": "user", "content":
                "Formato inválido: no puedes escribir RESULTADO ni combinar "
                "TOOL con FINAL. Los RESULTADO solo llegan tras ejecutar tu "
                "herramienta. Responde con UN tool call y ESPERA, o solo "
                "'FINAL: <respuesta>' si no necesitas herramientas. NO inventes datos."})
            continue
        if has_final:
            print("\n✅ RESULTADO:", reply.split("FINAL:", 1)[1].strip())
            return
        name, arg = parse_tool(reply)
        if not name:
            messages.append({"role": "assistant", "content": reply})
            messages.append({"role": "user", "content":
                "Formato inválido. Usa 'TOOL: <nombre>' + 'ARG: {json}' o 'FINAL: <respuesta>'."})
            continue
        result = TOOLS[name](arg, args.dry_run)
        print(f"→ [{name}] {str(result)[:300]}")
        messages.append({"role": "assistant", "content": reply})
        messages.append({"role": "user", "content": f"RESULTADO de {name}:\n{result}"})
    print("\n⚠️ límite de pasos alcanzado")

if __name__ == "__main__":
    main()

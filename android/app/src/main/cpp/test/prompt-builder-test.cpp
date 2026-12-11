// Prueba en host del patrón adoptado (D13): render Jinja del GGUF vía
// common_chat_templates_apply, el mismo código que corre en el teléfono.
#include "../prompt-builder.h"
#include <cstdio>
#include <cstring>
#include <string>
#include <vector>

static int fallos = 0;
#define CHECK(cond, msg) do { \
    if (cond) printf("  PASS: %s\n", msg); \
    else { printf("  FAIL: %s\n", msg); fallos++; } \
} while (0)

// Plantilla real de LFM2 (LiquidAI, publicada en el GGUF LFM2.5-1.2B-Instruct):
// <|startoftext|>role\ncontent\n\n ... <|startoftext|>assistant\n
static const char * LFM2 =
    "{% for message in messages %}"
    "<|startoftext|>{{ message['role'] }}\n"
    "{{ message['content'] }}"
    "{% if not loop.last %}\n\n{% endif %}"
    "{% endfor %}"
    "{% if add_generation_prompt %}<|startoftext|>assistant\n{% endif %}";

// ChatML (Qwen y muchos otros).
static const char * CHATML =
    "{% for message in messages %}"
    "<|im_start|>{{ message['role'] }}\n"
    "{{ message['content'] }}<|im_end|>\n"
    "{% endfor %}"
    "{% if add_generation_prompt %}<|im_start|>assistant\n{% endif %}";

// Plantilla con raise/except raro: debe fallar con mensaje, no colgar.
static const char * ROTA = "{% if messages %}{% endif ";

int main() {
    const std::vector<std::string> roles = { "system", "user" };
    const std::vector<std::string> contenidos = {
        "Eres una IA local amable.",
        "Hola, ¿cómo estás?",
    };

    printf("[1] Plantilla LFM2 (startoftext) — la que ningún parser soportaba\n");
    {
        auto t = common_chat_templates_init(nullptr, LFM2);
        PromptConstruido pc = aplicar_plantilla(t.get(), roles, contenidos);
        CHECK(pc.ok, "render ok");
        printf("---- prompt ----\n%s----------------\n", pc.prompt.c_str());
        CHECK(pc.prompt.find("<|startoftext|>system") != std::string::npos,
              "abre con <|startoftext|>system");
        CHECK(pc.prompt.find("Eres una IA local amable.") != std::string::npos,
              "contiene el system");
        CHECK(pc.prompt.find("Hola, ¿cómo estás?") != std::string::npos,
              "contiene el user (UTF-8 intacto)");
        CHECK(pc.prompt.find("assistant\n") != std::string::npos &&
              pc.prompt.rfind("<|startoftext|>assistant\n") ==
                  pc.prompt.size() - strlen("<|startoftext|>assistant\n"),
              "cierra con generation prompt de assistant");
    }

    printf("[2] Plantilla ChatML\n");
    {
        auto t = common_chat_templates_init(nullptr, CHATML);
        PromptConstruido pc = aplicar_plantilla(t.get(), roles, contenidos);
        CHECK(pc.ok, "render ok");
        printf("---- prompt ----\n%s----------------\n", pc.prompt.c_str());
        CHECK(pc.prompt.find("<|im_start|>system") != std::string::npos, "abre im_start system");
        CHECK(pc.prompt.find("<|im_start|>assistant\n") ==
                  pc.prompt.size() - strlen("<|im_start|>assistant\n"),
              "cierra con im_start assistant");
    }

    printf("[3] Plantilla rota — error controlado, sin colgarse\n");
    {
        // common_chat_templates_init lanza con plantillas inválidas (comportamiento
        // real verificado aquí); el JNI debe capturar, no propagar.
        bool capturada = false;
        try {
            auto t = common_chat_templates_init(nullptr, ROTA);
            PromptConstruido pc = aplicar_plantilla(t.get(), roles, contenidos);
            capturada = !pc.ok && !pc.error.empty();
            printf("  error: %s\n", pc.error.c_str());
        } catch (const std::exception & e) {
            capturada = true;
            printf("  excepción capturada en init: %s\n", e.what());
        }
        CHECK(capturada, "falla controlada sin abortar el proceso");
    }

    printf("[4] Mensajes inválidos\n");
    {
        auto t = common_chat_templates_init(nullptr, CHATML);
        PromptConstruido pc = aplicar_plantilla(t.get(), {}, {});
        CHECK(!pc.ok && pc.error == "sin mensajes", "sin mensajes → error claro");
    }

    if (fallos) { printf("\n%d FALLOS\n", fallos); return 1; }
    printf("\nTODO OK — el motor Jinja del GGUF renderiza cualquier plantilla sin código por modelo\n");
    return 0;
}

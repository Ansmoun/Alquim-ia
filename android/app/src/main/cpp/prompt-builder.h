// Construcción del prompt de chat ÚNICAMENTE con la plantilla Jinja embebida en
// el GGUF (tokenizer.chat_template), renderizada por el motor Jinja de llama.cpp
// (common/chat.cpp + common/jinja). Es el mismo camino que llama-server
// (tools/server/server-chat.cpp: common_apply_chat_template → common_tokenize)
// y que llama.rn (getFormattedChatWithJinja → common_chat_templates_apply),
// usado por PocketPal AI y ChatterUI. Cero lógica por modelo: cualquier GGUF
// con plantilla funciona sin recompilar.
#pragma once

#include <stdexcept>
#include <string>
#include <vector>

#include "llama.h"
#include "common.h"
#include "chat.h"

struct PromptConstruido {
    std::string prompt;      // texto renderizado por la plantilla del GGUF
    std::string plantilla;   // "gguf" (plantilla embebida) | "auto" (detección de llama.cpp)
    std::string error;       // vacío si ok
    bool ok = false;
};

// Renderiza la plantilla ya inicializada (testable en host con override sintético).
inline PromptConstruido aplicar_plantilla(const common_chat_templates * tmpls,
                                          const std::vector<std::string> & roles,
                                          const std::vector<std::string> & contenidos) {
    PromptConstruido out;
    const size_t n = roles.size() < contenidos.size() ? roles.size() : contenidos.size();
    if (n == 0) { out.error = "sin mensajes"; return out; }
    try {
        common_chat_templates_inputs inputs;
        inputs.use_jinja = true;
        inputs.add_generation_prompt = true;
        inputs.messages.reserve(n);
        for (size_t i = 0; i < n; i++) {
            common_chat_msg m;
            m.role = roles[i];
            m.content = contenidos[i];
            inputs.messages.push_back(std::move(m));
        }
        common_chat_params params = common_chat_templates_apply(tmpls, inputs);
        out.prompt = params.prompt.str();
    } catch (const std::exception & e) {
        out.error = std::string("plantilla del modelo: ") + e.what();
        return out;
    }
    if (out.prompt.empty()) { out.error = "plantilla produjo un prompt vacío"; return out; }
    out.ok = true;
    return out;
}

// En el dispositivo: la plantilla sale del GGUF (tokenizer.chat_template).
// common_chat_templates_init LANZA con plantillas inválidas (verificado en test
// host), así que se blinda aquí para nunca propagar una excepción al JNI.
inline PromptConstruido construir_prompt(const llama_model * model,
                                         const std::vector<std::string> & roles,
                                         const std::vector<std::string> & contenidos) {
    common_chat_templates_ptr tmpls;
    try {
        tmpls = common_chat_templates_init(model, "");
    } catch (const std::exception & e) {
        return { "", "", std::string("plantilla del GGUF inválida: ") + e.what(), false };
    }
    if (!tmpls) { return { "", "", "el modelo no tiene plantilla de chat", false }; }
    PromptConstruido out = aplicar_plantilla(tmpls.get(), roles, contenidos);
    out.plantilla = common_chat_templates_was_explicit(tmpls.get()) ? "gguf" : "auto";
    return out;
}

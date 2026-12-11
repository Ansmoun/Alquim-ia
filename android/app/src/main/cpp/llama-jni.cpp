#include <jni.h>
#include <algorithm>
#include <string>
#include <vector>
#include <atomic>
#include <chrono>
#include <cstdio>
#include <ctime>
#include "llama.h"

namespace {

struct Session {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    ~Session() {
        if (ctx) llama_free(ctx);
        if (model) llama_model_free(model);
    }
};

std::atomic<bool> g_cancelar{false};

jclass g_clase_engine = nullptr;
jmethodID g_mid_token = nullptr;

std::string to_std(JNIEnv * env, jstring s) {
    if (!s) return {};
    const char * p = env->GetStringUTFChars(s, nullptr);
    std::string out(p ? p : "");
    env->ReleaseStringUTFChars(s, p);
    return out;
}

// NewStringUTF exige UTF-8 modificado válido; CheckJNI aborta con bytes sueltos.
std::string utf8_sano(const std::string & entrada) {
    std::string out;
    out.reserve(entrada.size());
    for (size_t i = 0; i < entrada.size(); ) {
        unsigned char c = (unsigned char) entrada[i];
        size_t len = 0;
        if (c < 0x80) len = 1;
        else if ((c & 0xE0) == 0xC0) len = 2;
        else if ((c & 0xF0) == 0xE0) len = 3;
        else if ((c & 0xF8) == 0xF0) len = 4;
        if (len == 0 || i + len > entrada.size()) break;
        bool ok = true;
        for (size_t j = 1; j < len; j++) {
            if (((unsigned char) entrada[i + j] & 0xC0) != 0x80) { ok = false; break; }
        }
        if (!ok) break;
        out.append(entrada, i, len);
        i += len;
    }
    return out;
}

void reportar_token(JNIEnv * env, jstring jid, const std::string & pieza) {
    if (!env || !g_clase_engine || !g_mid_token) return;
    jstring jpieza = env->NewStringUTF(utf8_sano(pieza).c_str());
    if (!jpieza) return;
    // reportToken(id, pieza): SIEMPRE los 2 argumentos; faltaba el id y JNI leía
    // un registro con basura como jstring (tokens caídos / muerte del hilo).
    env->CallStaticVoidMethod(g_clase_engine, g_mid_token, jid, jpieza);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(jpieza);
}

// Lee un jobjectArray de jstrings.
std::vector<std::string> a_vector(JNIEnv * env, jobjectArray arr) {
    std::vector<std::string> out;
    if (!arr) return out;
    const jsize n = env->GetArrayLength(arr);
    out.reserve(n);
    for (jsize i = 0; i < n; i++) {
        jstring s = (jstring) env->GetObjectArrayElement(arr, i);
        out.push_back(to_std(env, s));
        if (s) env->DeleteLocalRef(s);
    }
    return out;
}

// Prompt con la plantilla Jinja embebida del GGUF (tokenizador.chat_template),
// como hace llama-server. Fallbacks: LFM2 (<|startoftext|>) y ChatML.
// nombre_plantilla queda en "modelo" | "lfm2" | "chatml" para diagnóstico.
std::string construir_prompt(const llama_model * model,
                             const std::vector<std::string> & roles,
                             const std::vector<std::string> & contenidos,
                             std::string & nombre_plantilla) {
    const size_t n = std::min(roles.size(), contenidos.size());
    std::vector<llama_chat_message> msgs;
    msgs.reserve(n);
    for (size_t i = 0; i < n; i++) {
        msgs.push_back({ roles[i].c_str(), contenidos[i].c_str() });
    }

    char tmpl_buf[16384];
    const int32_t tlen = llama_model_meta_val_str(
        model, "tokenizer.chat_template", tmpl_buf, sizeof(tmpl_buf));
    const std::string tmpl = (tlen > 0) ? std::string(tmpl_buf, strnlen(tmpl_buf, sizeof(tmpl_buf))) : "";

    if (!tmpl.empty()) {
        std::vector<char> buf(std::max<size_t>(4096, tmpl.size() * 4 + 512));
        int32_t escrito = llama_chat_apply_template(
            tmpl.c_str(), msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
        if (escrito > (int32_t) buf.size()) {
            buf.resize((size_t) escrito + 8);
            escrito = llama_chat_apply_template(
                tmpl.c_str(), msgs.data(), msgs.size(), true, buf.data(), (int32_t) buf.size());
        }
        if (escrito > 0) {
            nombre_plantilla = "modelo";
            return std::string(buf.data(), strnlen(buf.data(), buf.size()));
        }
    }

    // llama_chat_apply_template solo soporta una lista fija de plantillas y no
    // incluye la de LFM2: role\ncontenido\n\n, abierta con <|startoftext|>.
    if (tmpl.find("startoftext") != std::string::npos) {
        std::string p;
        bool primero = true;
        for (size_t i = 0; i < n; i++) {
            if (roles[i] == "system" && primero) {
                p += "<|startoftext|>" + contenidos[i] + "\n\n";
            } else {
                p += roles[i] + "\n" + contenidos[i] + "\n\n";
            }
            primero = false;
        }
        nombre_plantilla = "lfm2";
        return p + "assistant\n\n";
    }

    std::string p;
    for (size_t i = 0; i < n; i++) {
        p += "<|im_start|>" + roles[i] + "\n" + contenidos[i] + "<|im_end|>\n";
    }
    nombre_plantilla = "chatml";
    return p + "<|im_start|>assistant\n";
}

std::string json_escape(const std::string & s) {
    std::string out;
    out.reserve(s.size() + 16);
    for (unsigned char c : s) {
        switch (c) {
            case '"': out += "\\\""; break;
            case '\\': out += "\\\\"; break;
            case '\n': out += "\\n"; break;
            case '\r': out += "\\r"; break;
            case '\t': out += "\\t"; break;
            default:
                if (c < 0x20) { char b[8]; snprintf(b, sizeof(b), "\\u%04x", c); out += b; }
                else out += (char) c;
        }
    }
    return out;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_spes_ia_engine_LlamaEngine_loadModel(
        JNIEnv * env, jobject, jstring jpath, jint context_size, jint threads) {
    llama_backend_init();
    auto mparams = llama_model_default_params();
    mparams.n_gpu_layers = 0;
    llama_model * model = llama_model_load_from_file(to_std(env, jpath).c_str(), mparams);
    if (!model) return 0;
    auto cparams = llama_context_default_params();
    cparams.n_ctx = (uint32_t) context_size;
    cparams.n_threads = threads;
    cparams.n_threads_batch = threads;
    llama_context * ctx = llama_init_from_model(model, cparams);
    if (!ctx) {
        llama_model_free(model);
        return 0;
    }
    if (!g_clase_engine) {
        jclass local = env->FindClass("com/spes/ia/engine/LlamaEngine");
        if (local) {
            g_clase_engine = (jclass) env->NewGlobalRef(local);
            env->DeleteLocalRef(local);
            g_mid_token = env->GetStaticMethodID(
                g_clase_engine, "reportToken", "(Ljava/lang/String;Ljava/lang/String;)V");
        }
    }
    return reinterpret_cast<jlong>(new Session{model, ctx});
}

extern "C" JNIEXPORT void JNICALL
Java_com_spes_ia_engine_LlamaEngine_freeModel(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}

extern "C" JNIEXPORT void JNICALL
Java_com_spes_ia_engine_LlamaEngine_cancelar(JNIEnv *, jobject) {
    g_cancelar = true;
}

// Retorna JSON: {"texto":..., "tokens":N, "ms":M, "primer_ms":P} o {"error":...}
extern "C" JNIEXPORT jstring JNICALL
Java_com_spes_ia_engine_LlamaEngine_completion(
        JNIEnv * env, jobject, jlong handle, jstring jid,
        jobjectArray jroles, jobjectArray jcontenidos,
        jint max_tokens, jfloat temperature) {
    auto * session = reinterpret_cast<Session *>(handle);
    if (!session || !session->ctx)
        return env->NewStringUTF("{\"error\":\"sesion invalida\"}");
    const std::vector<std::string> roles = a_vector(env, jroles);
    const std::vector<std::string> contenidos = a_vector(env, jcontenidos);
    if (roles.empty() || roles.size() != contenidos.size())
        return env->NewStringUTF("{\"error\":\"mensajes invalidos\"}");
    std::string nombre_plantilla;
    const std::string prompt = construir_prompt(
        session->model, roles, contenidos, nombre_plantilla);
    g_cancelar = false;
    const auto t0 = std::chrono::steady_clock::now();
    const auto LIMITE = std::chrono::milliseconds(180000);

    const llama_vocab * vocab = llama_model_get_vocab(session->model);
    const int n_tokens = -llama_tokenize(
        vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (n_tokens <= 0)
        return env->NewStringUTF("{\"error\":\"prompt vacio\"}");
    std::vector<llama_token> tokens((size_t) n_tokens);
    if (llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                       tokens.data(), (int32_t) tokens.size(), true, true) < 0) {
        return env->NewStringUTF("{\"error\":\"tokenize\"}");
    }

    llama_memory_clear(llama_get_memory(session->ctx), 0);
    llama_batch batch = llama_batch_get_one(tokens.data(), (int32_t) tokens.size());

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_min_p(0.05f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.1f, 0.0f, 0.0f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist((uint32_t) time(nullptr)));

    std::string salida;
    int generados = 0;
    long primer_ms = -1;
    std::string error;
    std::string pendiente;
    for (int i = 0; i < max_tokens; i++) {
        if (g_cancelar) { error = "cancelado"; break; }
        const auto ahora = std::chrono::steady_clock::now();
        if (ahora - t0 > LIMITE) { error = "timeout del motor (180s)"; break; }
        if (llama_decode(session->ctx, batch) != 0) { error = "decode"; break; }
        llama_token tok = llama_sampler_sample(sampler, session->ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        char pieza[256];
        const int n = llama_token_to_piece(
            vocab, tok, pieza, sizeof(pieza), 0, true);
        if (n < 0) { error = "detokenize"; break; }
        salida.append(pieza, (size_t) n);
        generados++;
        pendiente.append(pieza, (size_t) n);
        if (primer_ms < 0) {
            primer_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                std::chrono::steady_clock::now() - t0).count();
        }
        // Reporta en frases/palabras para no ahogar el puente JS.
        if (pendiente.size() >= 24 || pendiente.find(' ') != std::string::npos ||
            pendiente.find('\n') != std::string::npos) {
            reportar_token(env, jid, pendiente);
            pendiente.clear();
        }
        batch = llama_batch_get_one(&tok, 1);
    }
    if (!pendiente.empty() && error.empty()) reportar_token(env, jid, pendiente);
    llama_sampler_free(sampler);

    const long ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - t0).count();

    std::string json = "{";
    if (salida.empty()) {
        json += "\"error\":\"" + json_escape(error.empty() ? std::string("sin texto") : error) + "\"";
    } else {
        json += "\"texto\":\"" + json_escape(utf8_sano(salida)) + "\",";
        json += "\"tokens\":" + std::to_string(generados) + ",";
        json += "\"ms\":" + std::to_string(ms) + ",";
        json += "\"primer_ms\":" + std::to_string(primer_ms < 0 ? ms : primer_ms) + ",";
        json += "\"plantilla\":\"" + nombre_plantilla + "\"";
    }
    json += "}";
    return env->NewStringUTF(json.c_str());
}

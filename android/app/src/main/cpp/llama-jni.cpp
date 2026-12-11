#include <jni.h>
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

void reportar_token(JNIEnv * env, const std::string & pieza) {
    if (!env || !g_clase_engine || !g_mid_token) return;
    jstring jpieza = env->NewStringUTF(utf8_sano(pieza).c_str());
    if (!jpieza) return;
    env->CallStaticVoidMethod(g_clase_engine, g_mid_token, jpieza);
    env->DeleteLocalRef(jpieza);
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

// Retorna JSON: {"texto":..., "tokens":N, "ms":M} o {"error":...}
extern "C" JNIEXPORT jstring JNICALL
Java_com_spes_ia_engine_LlamaEngine_completion(
        JNIEnv * env, jobject, jlong handle, jstring jprompt,
        jint max_tokens, jfloat temperature) {
    auto * session = reinterpret_cast<Session *>(handle);
    if (!session || !session->ctx)
        return env->NewStringUTF("{\"error\":\"sesion invalida\"}");
    const std::string prompt = to_std(env, jprompt);
    g_cancelar = false;
    const auto t0 = std::chrono::steady_clock::now();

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
    std::string error;
    std::string pendiente;
    for (int i = 0; i < max_tokens; i++) {
        if (g_cancelar) { error = "cancelado"; break; }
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
        // Reporta en frases/palabras para no ahogar el puente JS.
        if (pendiente.size() >= 24 || pendiente.find(' ') != std::string::npos ||
            pendiente.find('\n') != std::string::npos) {
            reportar_token(env, pendiente);
            pendiente.clear();
        }
        batch = llama_batch_get_one(&tok, 1);
    }
    if (!pendiente.empty() && error.empty()) reportar_token(env, pendiente);
    llama_sampler_free(sampler);

    const long ms = std::chrono::duration_cast<std::chrono::milliseconds>(
        std::chrono::steady_clock::now() - t0).count();

    std::string json = "{";
    if (salida.empty()) {
        json += "\"error\":\"" + json_escape(error.empty() ? std::string("sin texto") : error) + "\"";
    } else {
        json += "\"texto\":\"" + json_escape(utf8_sano(salida)) + "\",";
        json += "\"tokens\":" + std::to_string(generados) + ",";
        json += "\"ms\":" + std::to_string(ms);
    }
    json += "}";
    return env->NewStringUTF(json.c_str());
}

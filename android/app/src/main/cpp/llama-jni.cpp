#include <jni.h>
#include <string>
#include <vector>
#include <atomic>
#include <chrono>
#include <cstdio>
#include <ctime>
#include <mutex>
#include "llama.h"
#include "common.h"
#include "chat.h"
#include "prompt-builder.h"

namespace {

struct Session {
    llama_model * model = nullptr;
    llama_context * ctx = nullptr;
    // Tokens ya presentes en el KV cache (prefijo común del turno anterior),
    // como los slots de llama-server: el multi-turno no reprocesa el historial.
    std::vector<llama_token> cache;
    ~Session() {
        if (ctx) llama_free(ctx);
        if (model) llama_model_free(model);
    }
};

std::atomic<bool> g_cancelar{false};
std::once_flag g_backend_once;

jclass g_clase_engine = nullptr;
jmethodID g_mid_token = nullptr;
jmethodID g_mid_estado = nullptr;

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

// true si la cadena termina en frontera de carácter UTF-8 (los tokens partidos
// se acumulan y se emiten completos, como hace el ejemplo oficial llama.android).
bool utf8_completo(const std::string & s) {
    for (size_t i = s.size(); i > 0 && i + 4 > s.size(); i--) {
        unsigned char c = (unsigned char) s[i - 1];
        if ((c & 0xC0) == 0x80) continue;
        size_t len = (c < 0x80) ? 1 : ((c & 0xE0) == 0xC0) ? 2 : ((c & 0xF0) == 0xE0) ? 3 : 4;
        return (s.size() - (i - 1)) >= len;
    }
    return true;
}

void reportar_token(JNIEnv * env, jstring jid, const std::string & pieza) {
    if (!env || !g_clase_engine || !g_mid_token) return;
    jstring jpieza = env->NewStringUTF(utf8_sano(pieza).c_str());
    if (!jpieza) return;
    env->CallStaticVoidMethod(g_clase_engine, g_mid_token, jid, jpieza);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(jpieza);
}

void reportar_estado(JNIEnv * env, jstring jid, const std::string & estado) {
    if (!env || !g_clase_engine || !g_mid_estado) return;
    jstring jestado = env->NewStringUTF(estado.c_str());
    if (!jestado) return;
    env->CallStaticVoidMethod(g_clase_engine, g_mid_estado, jid, jestado);
    if (env->ExceptionCheck()) env->ExceptionClear();
    env->DeleteLocalRef(jestado);
}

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

void asegurar_callbacks(JNIEnv * env) {
    if (g_clase_engine) return;
    jclass local = env->FindClass("com/spes/ia/engine/LlamaEngine");
    if (!local) return;
    g_clase_engine = (jclass) env->NewGlobalRef(local);
    env->DeleteLocalRef(local);
    g_mid_token = env->GetStaticMethodID(
        g_clase_engine, "reportToken", "(Ljava/lang/String;Ljava/lang/String;)V");
    g_mid_estado = env->GetStaticMethodID(
        g_clase_engine, "reportEstado", "(Ljava/lang/String;Ljava/lang/String;)V");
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
    std::call_once(g_backend_once, [] { llama_backend_init(); });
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
    asegurar_callbacks(env);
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

// Retorna JSON: {"texto":..., "tokens":N, "ms":M, "primer_ms":P, "plantilla":...,
// "prompt_n":K} o {"error":...}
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

    const PromptConstruido pc = construir_prompt(session->model, roles, contenidos);
    if (!pc.ok)
        return env->NewStringUTF(
            ("{\"error\":\"" + json_escape(pc.error) + "\"}").c_str());

    g_cancelar = false;
    const auto t0 = std::chrono::steady_clock::now();
    const auto LIMITE = std::chrono::milliseconds(180000);

    const llama_vocab * vocab = llama_model_get_vocab(session->model);
    // Tokenización idéntica a llama-server (add_special=false, parse_special=true).
    std::vector<llama_token> tokens =
        common_tokenize(vocab, pc.prompt, false, true);
    if (tokens.empty())
        return env->NewStringUTF("{\"error\":\"prompt vacio\"}");
    const int prompt_n = (int) tokens.size();

    // Caché de prefijo (slots de llama-server): decodificar solo lo nuevo.
    size_t prefijo = 0;
    const size_t maxc = session->cache.size() < tokens.size()
        ? session->cache.size() : tokens.size();
    while (prefijo < maxc && session->cache[prefijo] == tokens[prefijo]) prefijo++;
    if (prefijo >= tokens.size()) prefijo = tokens.size() - 1; // dejar 1 token para logits
    if ((int) (tokens.size() - prefijo) + max_tokens + 16 > (int) llama_n_ctx(session->ctx)) {
        session->cache.clear();
        return env->NewStringUTF(
            "{\"error\":\"el prompt + respuesta no cabe en el contexto; reduce el historial\"}");
    }
    llama_memory_seq_rm(llama_get_memory(session->ctx), 0, (llama_pos) prefijo, -1);
    if (prefijo > 0) {
        reportar_estado(env, jid, "reutilizando " + std::to_string(prefijo) + " tok del contexto");
    }
    llama_batch batch = llama_batch_get_one(
        tokens.data() + prefijo, (int32_t) (tokens.size() - prefijo));

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.95f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_min_p(0.05f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_penalties(llama_vocab_n_tokens(vocab), 64, 1.1f, 0.0f, 0.0f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist((uint32_t) time(nullptr)));

    std::string salida;
    std::string pendiente;
    std::vector<llama_token> tokens_generados;
    int generados = 0;
    long primer_ms = -1;
    std::string error;
    auto ultimo_aviso = std::chrono::steady_clock::now();

    bool valido = true;
    for (int i = 0; i < max_tokens; i++) {
        if (g_cancelar) { error = "cancelado"; valido = false; break; }
        const auto ahora = std::chrono::steady_clock::now();
        if (ahora - t0 > LIMITE) { error = "timeout del motor (180s)"; valido = false; break; }
        if (llama_decode(session->ctx, batch) != 0) { error = "decode"; valido = false; break; }
        llama_token tok = llama_sampler_sample(sampler, session->ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        tokens_generados.push_back(tok);
        char pieza[256];
        const int n = llama_token_to_piece(
            vocab, tok, pieza, sizeof(pieza), 0, true);
        if (n < 0) { error = "detokenize"; break; }
        salida.append(pieza, (size_t) n);
        generados++;
        pendiente.append(pieza, (size_t) n);
        if (primer_ms < 0) {
            primer_ms = std::chrono::duration_cast<std::chrono::milliseconds>(
                ahora - t0).count();
            reportar_estado(env, jid, "generando");
        }
        // Aviso de vida cada ~2 s con tok/s reales.
        if (ahora - ultimo_aviso > std::chrono::seconds(2)) {
            const long ms_hasta_ahora = std::chrono::duration_cast<std::chrono::milliseconds>(
                ahora - t0).count();
            const double tps = ms_hasta_ahora > 0 ? generados * 1000.0 / ms_hasta_ahora : 0.0;
            char buf[64];
            snprintf(buf, sizeof(buf), "generando · %.1f tok/s", tps);
            reportar_estado(env, jid, buf);
            ultimo_aviso = ahora;
        }
        // Emite en fronteras de palabra/byte y solo si no hay token UTF-8 partido.
        if (pendiente.size() >= 24 || pendiente.find(' ') != std::string::npos ||
            pendiente.find('\n') != std::string::npos) {
            if (utf8_completo(pendiente)) {
                reportar_token(env, jid, pendiente);
                pendiente.clear();
            }
        }
        batch = llama_batch_get_one(&tok, 1);
    }
    if (!pendiente.empty() && error.empty()) reportar_token(env, jid, pendiente);
    llama_sampler_free(sampler);

    // El KV cache queda válido solo si la generación terminó bien; en otro caso
    // se descarta y el próximo turno reprocesa (estado consistente garantizado).
    if (valido) {
        session->cache = tokens;
        for (llama_token t : tokens_generados) session->cache.push_back(t);
    } else {
        session->cache.clear();
    }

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
        json += "\"prompt_n\":" + std::to_string(prompt_n) + ",";
        json += "\"cache_n\":" + std::to_string(prefijo) + ",";
        json += "\"plantilla\":\"" + pc.plantilla + "\"";
    }
    json += "}";
    return env->NewStringUTF(json.c_str());
}

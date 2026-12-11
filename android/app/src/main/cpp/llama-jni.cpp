#include <jni.h>
#include <string>
#include <vector>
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

std::string to_std(JNIEnv * env, jstring s) {
    if (!s) return {};
    const char * p = env->GetStringUTFChars(s, nullptr);
    std::string out(p ? p : "");
    env->ReleaseStringUTFChars(s, p);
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
    return reinterpret_cast<jlong>(new Session{model, ctx});
}

extern "C" JNIEXPORT void JNICALL
Java_com_spes_ia_engine_LlamaEngine_freeModel(JNIEnv *, jobject, jlong handle) {
    delete reinterpret_cast<Session *>(handle);
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_spes_ia_engine_LlamaEngine_completion(
        JNIEnv * env, jobject, jlong handle, jstring jprompt,
        jint max_tokens, jfloat temperature) {
    auto * session = reinterpret_cast<Session *>(handle);
    if (!session || !session->ctx) return env->NewStringUTF("");
    const std::string prompt = to_std(env, jprompt);

    const llama_vocab * vocab = llama_model_get_vocab(session->model);
    const int n_tokens = -llama_tokenize(
        vocab, prompt.c_str(), (int32_t) prompt.size(), nullptr, 0, true, true);
    if (n_tokens <= 0) return env->NewStringUTF("[error: prompt vacio]");
    std::vector<llama_token> tokens((size_t) n_tokens);
    if (llama_tokenize(vocab, prompt.c_str(), (int32_t) prompt.size(),
                       tokens.data(), (int32_t) tokens.size(), true, true) < 0) {
        return env->NewStringUTF("[error: tokenize]");
    }

    llama_memory_clear(llama_get_memory(session->ctx), 0);
    llama_batch batch = llama_batch_get_one(tokens.data(), (int32_t) tokens.size());

    llama_sampler * sampler = llama_sampler_chain_init(llama_sampler_chain_default_params());
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(temperature));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(1234));

    std::string salida;
    for (int i = 0; i < max_tokens; i++) {
        if (llama_decode(session->ctx, batch) != 0) break;
        llama_token tok = llama_sampler_sample(sampler, session->ctx, -1);
        if (llama_vocab_is_eog(vocab, tok)) break;
        char pieza[256];
        const int n = llama_token_to_piece(
            vocab, tok, pieza, sizeof(pieza), 0, true);
        if (n < 0) break;
        salida.append(pieza, (size_t) n);
        batch = llama_batch_get_one(&tok, 1);
    }
    llama_sampler_free(sampler);
    return env->NewStringUTF(salida.c_str());
}

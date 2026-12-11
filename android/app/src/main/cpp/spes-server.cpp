// spes-server.cpp — puente JNI mínimo hacia llama-server embebido (llama-server-impl).
// El servidor HTTP de llama.cpp corre en un hilo del proceso de la app, escuchando
// SOLO en 127.0.0.1. Toda la lógica de chat (plantillas Jinja del GGUF, streaming,
// slots, métricas, tool-calling) es la del servidor upstream, sin código propio.
#include <jni.h>
#include <csignal>
#include <atomic>
#include <memory>
#include <string>
#include <thread>
#include <vector>

// De llama-server-impl (tools/server): variante embebida usada también por llama-cli.
int llama_server(int argc, char ** argv);

namespace {

std::atomic<bool> g_corriendo{false};
std::atomic<bool> g_apagando{false};
std::thread g_hilo;

} // namespace

extern "C" JNIEXPORT jint JNICALL
Java_com_spes_ia_engine_LlamaServer_arrancar(JNIEnv* env, jclass, jobjectArray argumentos) {
    if (g_corriendo.load()) return -1; // ya hay un servidor vivo
    if (g_hilo.joinable()) g_hilo.join();

    const int n = env->GetArrayLength(argumentos);
    auto almacen = std::make_shared<std::vector<std::string>>();
    almacen->reserve(static_cast<size_t>(n) + 1);
    almacen->push_back("llama-server");
    for (int i = 0; i < n; i++) {
        jstring js = static_cast<jstring>(env->GetObjectArrayElement(argumentos, i));
        const char* c = env->GetStringUTFChars(js, nullptr);
        almacen->emplace_back(c ? c : "");
        env->ReleaseStringUTFChars(js, c);
        env->DeleteLocalRef(js);
    }

    g_apagando = false;
    g_corriendo = true;
    g_hilo = std::thread([almacen]() {
        std::vector<char*> argv;
        argv.reserve(almacen->size() + 1);
        for (std::string& s : *almacen) argv.push_back(s.data());
        argv.push_back(nullptr);
        llama_server(static_cast<int>(argv.size()) - 1, argv.data());
        g_corriendo = false;
    });
    return 0;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_spes_ia_engine_LlamaServer_detener(JNIEnv*, jclass) {
    if (!g_corriendo.load() || g_apagando.exchange(true)) return JNI_FALSE;
    // El servidor instala handlers de SIGINT/SIGTERM: primer SIGINT = apagado limpio.
    raise(SIGINT);
    return JNI_TRUE;
}

extern "C" JNIEXPORT jboolean JNICALL
Java_com_spes_ia_engine_LlamaServer_viva(JNIEnv*, jclass) {
    return g_corriendo.load() ? JNI_TRUE : JNI_FALSE;
}

package com.spes.ia.engine

/**
 * Puente hacia llama-server embebido (libspes-server.so).
 * El servidor llama.cpp corre en un hilo del proceso, escuchando solo en
 * 127.0.0.1; la UI le habla por HTTP (patrón ChatterUI/PocketPal con backend local).
 */
object LlamaServer {
    init {
        System.loadLibrary("spes-server")
    }

    /** Lanza llama-server con los argumentos dados. 0 = hilo lanzado; -1 = ya vivo. */
    @JvmStatic
    external fun arrancar(argumentos: Array<String>): Int

    /** Apagado limpio vía SIGINT (el servidor instala handlers). true si había servidor. */
    @JvmStatic
    external fun detener(): Boolean

    /** true mientras el hilo del servidor sigue vivo. */
    @JvmStatic
    external fun viva(): Boolean
}

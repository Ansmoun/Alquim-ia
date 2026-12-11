package com.spes.ia.engine

object LlamaEngine {
    @Volatile
    private var cargada = false

    @Volatile
    var escuchaTokens: ((String, String) -> Unit)? = null

    @Volatile
    var escuchaEstado: ((String, String) -> Unit)? = null

    fun cargar(): Boolean {
        if (cargada) return true
        return try {
            System.loadLibrary("spes-llama")
            cargada = true
            true
        } catch (_: Throwable) {
            false
        }
    }

    fun disponible(): Boolean = cargada

    external fun loadModel(path: String, contextSize: Int, threads: Int): Long
    external fun freeModel(handle: Long)
    external fun cancelar()
    external fun completion(
        handle: Long, id: String, roles: Array<String>, contenidos: Array<String>,
        maxTokens: Int, temperature: Float,
    ): String

    @JvmStatic
    fun reportToken(id: String, pieza: String) {
        escuchaTokens?.invoke(id, pieza)
    }

    @JvmStatic
    fun reportEstado(id: String, estado: String) {
        escuchaEstado?.invoke(id, estado)
    }
}

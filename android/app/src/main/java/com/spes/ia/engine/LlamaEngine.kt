package com.spes.ia.engine

object LlamaEngine {
    init {
        System.loadLibrary("spes-llama")
    }

    external fun loadModel(path: String, contextSize: Int, threads: Int): Long
    external fun freeModel(handle: Long)
    external fun completion(handle: Long, prompt: String, maxTokens: Int, temperature: Float): String
}

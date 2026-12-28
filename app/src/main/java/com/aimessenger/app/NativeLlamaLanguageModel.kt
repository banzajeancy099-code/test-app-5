package com.aimessenger.app

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * One shared llama.cpp runtime. The native bridge loads the GGUF for one request,
 * runs CPU-only mmap inference, then releases context and model before returning.
 */
class NativeLlamaLanguageModel(private val store: GgufModelStore) : LocalLanguageModel {
    override fun isModelReady(): Boolean = nativeAvailable && store.installedModel()?.isFile == true

    override suspend fun generate(prompt: String, maxTokens: Int): String = withContext(Dispatchers.IO) {
        generationMutex.withLock {
            val file = store.installedModel()
                ?: throw IllegalStateException("Importe d'abord un modèle GGUF.")
            if (!nativeAvailable) throw IllegalStateException("Le moteur natif llama.cpp n'est pas disponible sur cet appareil.")
            nativeGenerate(
                file.absolutePath,
                prompt,
                maxTokens.coerceIn(1, LowRamProfile.MAX_OUTPUT_TOKENS),
                LowRamProfile.CONTEXT_TOKENS,
                LowRamProfile.CPU_THREADS
            ).trim()
        }
    }

    private external fun nativeGenerate(
        modelPath: String,
        prompt: String,
        maxTokens: Int,
        contextTokens: Int,
        threads: Int
    ): String

    companion object {
        private val generationMutex = Mutex()
        private val nativeAvailable: Boolean = try {
            System.loadLibrary("aimessenger_llama")
            true
        } catch (_: UnsatisfiedLinkError) {
            false
        }
    }
}

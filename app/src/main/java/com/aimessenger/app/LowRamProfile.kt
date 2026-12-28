package com.aimessenger.app

/**
 * Conservative starting profile for Android devices with about 2 GB physical RAM.
 * These values are consumed by the native llama.cpp adapter when it is integrated.
 */
object LowRamProfile {
    const val CONTEXT_TOKENS = 1024
    const val BATCH_TOKENS = 32
    const val MICRO_BATCH_TOKENS = 32
    const val MAX_OUTPUT_TOKENS = 160
    const val CPU_THREADS = 2
    const val GPU_LAYERS = 0

    // Keep weights file-backed where the runtime supports mmap; never lock all
    // model pages in RAM and never load multiple model instances at once.
    const val USE_MEMORY_MAP = true
    const val LOCK_MODEL_IN_RAM = false
    const val KEEP_MODEL_LOADED_WHEN_IDLE = false

    const val MAX_PROMPT_CHARS = 4800
    const val RECENT_MESSAGES = 12
    const val RELEVANT_OLD_MESSAGES = 8
    const val IMPORTANT_FACTS = 20
}

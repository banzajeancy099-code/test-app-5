#include <jni.h>
#include <string>
#include <vector>
#include <algorithm>
#include <mutex>
#include "llama.h"

static std::once_flag backendInitFlag;

static std::string jstringToString(JNIEnv *env, jstring value) {
    if (!value) return {};
    const char *chars = env->GetStringUTFChars(value, nullptr);
    std::string result(chars ? chars : "");
    if (chars) env->ReleaseStringUTFChars(value, chars);
    return result;
}

extern "C" JNIEXPORT jstring JNICALL
Java_com_aimessenger_app_NativeLlamaLanguageModel_nativeGenerate(
        JNIEnv *env, jobject,
        jstring modelPathValue, jstring promptValue,
        jint maxTokensValue, jint contextTokensValue, jint threadsValue) {
    const std::string modelPath = jstringToString(env, modelPathValue);
    const std::string prompt = jstringToString(env, promptValue);
    if (modelPath.empty() || prompt.empty()) {
        return env->NewStringUTF("Le modèle ou le prompt est vide.");
    }

    std::call_once(backendInitFlag, []() { llama_backend_init(); });
    llama_model_params modelParams = llama_model_default_params();
    modelParams.n_gpu_layers = 0;
    modelParams.load_mode = LLAMA_LOAD_MODE_MMAP;
    llama_model *model = llama_model_load_from_file(modelPath.c_str(), modelParams);
    if (!model) {
        return env->NewStringUTF("Impossible de charger le modèle GGUF.");
    }

    llama_context_params contextParams = llama_context_default_params();
    contextParams.n_ctx = static_cast<uint32_t>(std::max(256, static_cast<int>(contextTokensValue)));
    contextParams.n_batch = 32;
    contextParams.n_ubatch = 32;
    contextParams.n_threads = std::max(1, static_cast<int>(threadsValue));
    contextParams.n_threads_batch = std::max(1, static_cast<int>(threadsValue));
    contextParams.offload_kqv = false;
    llama_context *ctx = llama_init_from_model(model, contextParams);
    if (!ctx) {
        llama_model_free(model);
        return env->NewStringUTF("Impossible d'initialiser le contexte du modèle.");
    }

    std::string output;
    const llama_vocab *vocab = llama_model_get_vocab(model);
    const int maxOutput = std::clamp(static_cast<int>(maxTokensValue), 1, 256);
    const int contextSize = static_cast<int>(llama_n_ctx(ctx));

    // Let the GGUF model's own chat template wrap the message when available.
    std::string inferencePrompt = prompt;
    std::vector<char> formatted(std::max<size_t>(4096, prompt.size() * 2 + 1024));
    llama_chat_message chatMessage = {"user", prompt.c_str()};
    int32_t formattedSize = llama_chat_apply_template(nullptr, &chatMessage, 1, true,
        formatted.data(), static_cast<int32_t>(formatted.size()));
    if (formattedSize > 0) {
        if (static_cast<size_t>(formattedSize) > formatted.size()) {
            formatted.resize(static_cast<size_t>(formattedSize) + 1);
            formattedSize = llama_chat_apply_template(nullptr, &chatMessage, 1, true,
                formatted.data(), static_cast<int32_t>(formatted.size()));
        }
        if (formattedSize > 0) inferencePrompt.assign(formatted.data(), static_cast<size_t>(formattedSize));
    }

    std::vector<llama_token> tokens(std::max<size_t>(static_cast<size_t>(contextSize) * 2, inferencePrompt.size() + 8));
    int32_t tokenCount = llama_tokenize(vocab, inferencePrompt.c_str(),
        static_cast<int32_t>(inferencePrompt.size()), tokens.data(),
        static_cast<int32_t>(tokens.size()), true, true);

    if (tokenCount < 0) {
        tokens.resize(static_cast<size_t>(-tokenCount));
        tokenCount = llama_tokenize(vocab, inferencePrompt.c_str(), static_cast<int32_t>(inferencePrompt.size()),
            tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    }
    if (tokenCount < 0) {
        output = "Le prompt ne peut pas être tokenisé.";
    } else {
        tokens.resize(static_cast<size_t>(tokenCount));
        const int allowedPrompt = std::max(1, contextSize - maxOutput);
        if (static_cast<int>(tokens.size()) > allowedPrompt) {
            const size_t keepHead = static_cast<size_t>(allowedPrompt / 4);
            const size_t keepTail = static_cast<size_t>(allowedPrompt) - keepHead;
            std::vector<llama_token> trimmed;
            trimmed.insert(trimmed.end(), tokens.begin(), tokens.begin() + keepHead);
            trimmed.insert(trimmed.end(), tokens.end() - keepTail, tokens.end());
            tokens.swap(trimmed);
        }

        bool failed = false;
        size_t offset = 0;
        while (offset < tokens.size()) {
            const size_t count = std::min<size_t>(32, tokens.size() - offset);
            llama_batch batch = llama_batch_get_one(tokens.data() + offset, static_cast<int32_t>(count));
            if (llama_decode(ctx, batch) != 0) { failed = true; break; }
            offset += count;
        }

        llama_sampler *sampler = llama_sampler_init_dist(LLAMA_DEFAULT_SEED);
        for (int i = 0; !failed && i < maxOutput; ++i) {
            const llama_token token = llama_sampler_sample(sampler, ctx, -1);
            if (llama_vocab_is_eog(vocab, token)) break;
            char piece[512];
            int32_t pieceSize = llama_token_to_piece(vocab, token, piece, sizeof(piece), 0, true);
            if (pieceSize < 0) {
                std::vector<char> large(static_cast<size_t>(-pieceSize));
                pieceSize = llama_token_to_piece(vocab, token, large.data(),
                    static_cast<int32_t>(large.size()), 0, true);
                if (pieceSize > 0) output.append(large.data(), static_cast<size_t>(pieceSize));
            } else if (pieceSize > 0) {
                output.append(piece, static_cast<size_t>(pieceSize));
            }
            llama_batch next = llama_batch_get_one(const_cast<llama_token *>(&token), 1);
            if (llama_decode(ctx, next) != 0) failed = true;
        }
        llama_sampler_free(sampler);
        if (failed) output = "La génération locale a échoué pendant le décodage.";
    }

    llama_free(ctx);
    llama_model_free(model);
    return env->NewStringUTF(output.c_str());
}

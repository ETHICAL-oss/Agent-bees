#include <jni.h>
#include <android/log.h>
#include <atomic>
#include <mutex>
#include <string>
#include <vector>
#include "llama.h"
#include "whisper.h"

#define TAG "AgentBeeNative"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

namespace {
    std::once_flag g_backend_once;
    std::mutex g_llama_mutex;
    llama_model* g_model = nullptr;
    llama_context* g_ctx = nullptr;
    std::atomic<bool> g_cancel_generation{false};

    std::mutex g_whisper_mutex;
    whisper_context* g_whisper_ctx = nullptr;

    void ensure_llama_backend() {
        std::call_once(g_backend_once, []() {
            llama_backend_init();
        });
    }

    // Returns the number of complete leading UTF-8 bytes so partial multi-byte
    // sequences from BPE tokenizers never trigger CheckJNI invalid Modified UTF-8 aborts.
    size_t complete_utf8_prefix_len(const std::string& buf) {
        size_t i = 0;
        const size_t n = buf.size();
        while (i < n) {
            const unsigned char c = static_cast<unsigned char>(buf[i]);
            size_t seq_len = 1;
            if ((c & 0x80) == 0) {
                seq_len = 1;
            } else if ((c & 0xE0) == 0xC0) {
                seq_len = 2;
            } else if ((c & 0xF0) == 0xE0) {
                seq_len = 3;
            } else if ((c & 0xF8) == 0xF0) {
                seq_len = 4;
            } else {
                // Invalid continuation/leading byte: consume safely
                i += 1;
                continue;
            }
            if (i + seq_len > n) {
                break;
            }
            i += seq_len;
        }
        return i;
    }

    jstring make_safe_jstring(JNIEnv* env, const std::string& utf8) {
        std::string sanitized;
        sanitized.reserve(utf8.size());
        for (unsigned char c : utf8) {
            // Strip embedded NULs and 4-byte UTF-8 if needed? Standard NewStringUTF handles
            // valid UTF-8 except embedded NULs; replace NUL with space just in case.
            if (c == 0) continue;
            sanitized.push_back(static_cast<char>(c));
        }
        return env->NewStringUTF(sanitized.c_str());
    }
}

extern "C" {

JNIEXPORT jboolean JNICALL
Java_com_agentbee_app_ai_local_LlamaBridge_nativeLoadModel(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jModelPath,
    jint nCtx,
    jint nThreads
) {
    if (jModelPath == nullptr) return JNI_FALSE;
    const char* rawPath = env->GetStringUTFChars(jModelPath, nullptr);
    if (rawPath == nullptr) return JNI_FALSE;
    std::string modelPath(rawPath);
    env->ReleaseStringUTFChars(jModelPath, rawPath);

    std::lock_guard<std::mutex> lock(g_llama_mutex);
    if (g_ctx != nullptr) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
    }

    ensure_llama_backend();

    llama_model_params mparams = llama_model_default_params();
    mparams.use_mmap = true;
    mparams.use_mlock = false;

    g_model = llama_model_load_from_file(modelPath.c_str(), mparams);
    if (g_model == nullptr) {
        LOGE("Failed to load GGUF model");
        return JNI_FALSE;
    }

    llama_context_params cparams = llama_context_default_params();
    cparams.n_ctx = static_cast<uint32_t>(nCtx > 256 ? nCtx : 2048);
    cparams.n_threads = static_cast<int32_t>(nThreads > 0 ? nThreads : 4);
    cparams.n_threads_batch = cparams.n_threads;

    g_ctx = llama_init_from_model(g_model, cparams);
    if (g_ctx == nullptr) {
        LOGE("Failed to allocate llama context");
        llama_model_free(g_model);
        g_model = nullptr;
        return JNI_FALSE;
    }

    LOGI("Loaded GGUF model successfully with n_ctx=%u", cparams.n_ctx);
    return JNI_TRUE;
}

JNIEXPORT void JNICALL
Java_com_agentbee_app_ai_local_LlamaBridge_nativeUnloadModel(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    g_cancel_generation.store(true);
    std::lock_guard<std::mutex> lock(g_llama_mutex);
    if (g_ctx != nullptr) {
        llama_free(g_ctx);
        g_ctx = nullptr;
    }
    if (g_model != nullptr) {
        llama_model_free(g_model);
        g_model = nullptr;
    }
    LOGI("Unloaded GGUF model and freed native heap");
}

JNIEXPORT void JNICALL
Java_com_agentbee_app_ai_local_LlamaBridge_nativeCancelGeneration(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    g_cancel_generation.store(true);
}

JNIEXPORT jint JNICALL
Java_com_agentbee_app_ai_local_LlamaBridge_nativeGenerateStream(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jPrompt,
    jint maxTokens,
    jobject callback
) {
    if (jPrompt == nullptr || callback == nullptr) {
        return -1;
    }

    std::lock_guard<std::mutex> lock(g_llama_mutex);
    if (g_model == nullptr || g_ctx == nullptr) {
        return -1;
    }

    g_cancel_generation.store(false);
    const char* promptChars = env->GetStringUTFChars(jPrompt, nullptr);
    if (promptChars == nullptr) {
        return -2;
    }
    std::string prompt(promptChars);
    env->ReleaseStringUTFChars(jPrompt, promptChars);

    const llama_vocab* vocab = llama_model_get_vocab(g_model);
    std::vector<llama_token> tokens(prompt.size() + 32);
    int n_tokens = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                                  tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    if (n_tokens < 0) {
        tokens.resize(static_cast<size_t>(-n_tokens));
        n_tokens = llama_tokenize(vocab, prompt.c_str(), static_cast<int32_t>(prompt.size()),
                                  tokens.data(), static_cast<int32_t>(tokens.size()), true, true);
    }
    if (n_tokens <= 0) {
        return -2;
    }
    tokens.resize(static_cast<size_t>(n_tokens));

    llama_kv_self_clear(g_ctx);
    llama_batch batch = llama_batch_get_one(tokens.data(), n_tokens);
    if (llama_decode(g_ctx, batch) != 0) {
        return -3;
    }

    jclass cbClass = env->GetObjectClass(callback);
    jmethodID onTokenMethod = cbClass ? env->GetMethodID(cbClass, "onToken", "(Ljava/lang/String;)V") : nullptr;
    if (cbClass == nullptr || onTokenMethod == nullptr) {
        return -4;
    }

    auto sparams = llama_sampler_chain_default_params();
    llama_sampler* sampler = llama_sampler_chain_init(sparams);
    llama_sampler_chain_add(sampler, llama_sampler_init_top_k(40));
    llama_sampler_chain_add(sampler, llama_sampler_init_top_p(0.9f, 1));
    llama_sampler_chain_add(sampler, llama_sampler_init_temp(0.7f));
    llama_sampler_chain_add(sampler, llama_sampler_init_dist(LLAMA_DEFAULT_SEED));

    int generated = 0;
    std::string pendingUtf8;
    while (generated < maxTokens && !g_cancel_generation.load()) {
        llama_token new_token = llama_sampler_sample(sampler, g_ctx, -1);
        llama_sampler_accept(sampler, new_token);
        if (llama_vocab_is_eog(vocab, new_token)) {
            break;
        }

        char buf[256];
        int piece_len = llama_token_to_piece(vocab, new_token, buf, sizeof(buf), 0, true);
        if (piece_len > 0) {
            pendingUtf8.append(buf, static_cast<size_t>(piece_len));
            const size_t ready_len = complete_utf8_prefix_len(pendingUtf8);
            if (ready_len > 0) {
                std::string chunk = pendingUtf8.substr(0, ready_len);
                pendingUtf8.erase(0, ready_len);
                jstring jPiece = make_safe_jstring(env, chunk);
                if (jPiece != nullptr) {
                    env->CallVoidMethod(callback, onTokenMethod, jPiece);
                    env->DeleteLocalRef(jPiece);
                    if (env->ExceptionCheck()) {
                        env->ExceptionClear();
                        break;
                    }
                }
            }
        }

        llama_batch next = llama_batch_get_one(&new_token, 1);
        if (llama_decode(g_ctx, next) != 0) {
            break;
        }
        generated++;
    }

    llama_sampler_free(sampler);
    return generated;
}

JNIEXPORT jboolean JNICALL
Java_com_agentbee_app_voice_WhisperBridge_nativeLoadWhisper(
    JNIEnv* env,
    jobject /* thiz */,
    jstring jModelPath
) {
    if (jModelPath == nullptr) return JNI_FALSE;
    const char* rawPath = env->GetStringUTFChars(jModelPath, nullptr);
    if (rawPath == nullptr) return JNI_FALSE;
    std::string path(rawPath);
    env->ReleaseStringUTFChars(jModelPath, rawPath);

    std::lock_guard<std::mutex> lock(g_whisper_mutex);
    if (g_whisper_ctx != nullptr) {
        whisper_free(g_whisper_ctx);
        g_whisper_ctx = nullptr;
    }
    whisper_context_params cparams = whisper_context_default_params();
    g_whisper_ctx = whisper_init_from_file_with_params(path.c_str(), cparams);
    return g_whisper_ctx != nullptr ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_agentbee_app_voice_WhisperBridge_nativeTranscribePcm(
    JNIEnv* env,
    jobject /* thiz */,
    jfloatArray jSamples
) {
    std::lock_guard<std::mutex> lock(g_whisper_mutex);
    if (g_whisper_ctx == nullptr || jSamples == nullptr) {
        return env->NewStringUTF("");
    }
    jsize len = env->GetArrayLength(jSamples);
    if (len <= 0) {
        return env->NewStringUTF("");
    }
    std::vector<float> pcm(static_cast<size_t>(len));
    env->GetFloatArrayRegion(jSamples, 0, len, pcm.data());

    whisper_full_params wparams = whisper_full_default_params(WHISPER_SAMPLING_GREEDY);
    wparams.n_threads = 4;
    wparams.language = "en";
    wparams.print_progress = false;
    wparams.print_realtime = false;

    if (whisper_full(g_whisper_ctx, wparams, pcm.data(), len) != 0) {
        return env->NewStringUTF("");
    }

    std::string transcript;
    int n_segments = whisper_full_n_segments(g_whisper_ctx);
    for (int i = 0; i < n_segments; ++i) {
        const char* text = whisper_full_get_segment_text(g_whisper_ctx, i);
        if (text != nullptr) {
            transcript += text;
        }
    }
    return make_safe_jstring(env, transcript);
}

JNIEXPORT void JNICALL
Java_com_agentbee_app_voice_WhisperBridge_nativeFreeWhisper(
    JNIEnv* /* env */,
    jobject /* thiz */
) {
    std::lock_guard<std::mutex> lock(g_whisper_mutex);
    if (g_whisper_ctx != nullptr) {
        whisper_free(g_whisper_ctx);
        g_whisper_ctx = nullptr;
    }
}

}


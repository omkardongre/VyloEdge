#include <jni.h>
#include <string>
#include <android/log.h>
#include <numeric>
#include "edge-impulse-sdk/classifier/ei_run_classifier.h"

#define LOG_TAG "EdgeImpulseClassifier" // MATCH KOTLIN TAG!
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

extern "C" {

/**
 * Get classifier label at index
 */
JNIEXPORT jstring JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseClassifier_nativeGetLabel(
        JNIEnv* env,
        jobject /* this */,
        jint index) {
    
    if (index >= 0 && index < EI_CLASSIFIER_LABEL_COUNT) {
        return env->NewStringUTF(ei_classifier_inferencing_categories[index]);
    }
    return env->NewStringUTF("");
}

/**
 * Get number of labels
 */
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseClassifier_nativeGetLabelCount(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_LABEL_COUNT;
}

// Helper context for copying floats to EI's signal callback
struct SliceCtx {
    float* p; size_t len;
};

// Global context (simplest approach for debugging/single-threaded service)
static SliceCtx* g_ctx = nullptr;

static int get_signal_data(size_t offset, size_t length, float *out_ptr) {
    // Log ALL calls to see if we are reading the full buffer
    LOGI("🔄 signal_get_data called: offset=%zu, length=%zu", offset, length);
    
    if (!g_ctx || !g_ctx->p) {
        LOGE("❌ Error: g_ctx is null in callback!");
        return -1;
    }
    
    if (offset + length > g_ctx->len) {
        LOGE("❌ Error: Request out of bounds! off=%zu, len=%zu, total=%zu", offset, length, g_ctx->len);
        return -1;
    }
    
    for (size_t i = 0; i < length; ++i) {
        out_ptr[i] = g_ctx->p[offset + i];
    }
    
    return 0; // EIDSP_OK
}

JNIEXPORT jfloatArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseClassifier_nativeClassify(
        JNIEnv* env,
        jobject /* this */,
        jfloatArray audioData) {
    
    // Get audio data from Java
    jsize audioLength = env->GetArrayLength(audioData);
    jfloat* audioSamples = env->GetFloatArrayElements(audioData, nullptr);
    
    LOGI("🚀 nativeClassify START [v4-SCALE-FIX] - Input samples: %d", audioLength);
    
    // Check if we have enough data
    if (audioLength < EI_CLASSIFIER_RAW_SAMPLE_COUNT) {
        LOGE("❌ Not enough audio data. Need %d samples, got %d", 
             EI_CLASSIFIER_RAW_SAMPLE_COUNT, audioLength);
        env->ReleaseFloatArrayElements(audioData, audioSamples, 0);
        return nullptr;
    }
    
    // Log first few samples to confirm data integrity
    LOGI("📊 Input Data Preview (Normalized): [%.4f, %.4f, %.4f, %.4f, %.4f]", 
         audioSamples[0], audioSamples[1], audioSamples[2], audioSamples[3], audioSamples[4]);

    // CRITICAL FIX: Scale normalized floats [-1.0, 1.0] back to PCM16 range [-32768, 32767]
    // The Edge Impulse SDK expects raw PCM values cast to float for quantized models
    for (size_t i = 0; i < audioLength; i++) {
        audioSamples[i] *= 32768.0f;
    }

    LOGI("📊 Input Data Preview (Scaled): [%.4f, %.4f, %.4f, %.4f, %.4f]", 
         audioSamples[0], audioSamples[1], audioSamples[2], audioSamples[3], audioSamples[4]);
    
    // Setup global context for callback
    SliceCtx ctx{ audioSamples, static_cast<size_t>(audioLength) };
    g_ctx = &ctx;
    
    // Prepare signal structure
    signal_t signal;
    signal.total_length = EI_CLASSIFIER_RAW_SAMPLE_COUNT;
    signal.get_data = &get_signal_data;
    
    // Run classifier (single-shot)
    ei_impulse_result_t result = { 0 };
    LOGI("🧠 Calling run_classifier()...");
    EI_IMPULSE_ERROR res = run_classifier(&signal, &result, false);
    
    // Cleanup global context immediately
    g_ctx = nullptr;
    
    if (res != EI_IMPULSE_OK) {
        LOGE("❌ Failed to run classifier: error %d", res);
        env->ReleaseFloatArrayElements(audioData, audioSamples, 0);
        return nullptr;
    }
    
    LOGI("✅ Classification successful. Predictions:");
    
    // Create output array
    jfloatArray predictions = env->NewFloatArray(EI_CLASSIFIER_LABEL_COUNT);
    if (predictions == nullptr) {
        env->ReleaseFloatArrayElements(audioData, audioSamples, 0);
        return nullptr;
    }
    
    // Copy predictions to output array
    jfloat scores[EI_CLASSIFIER_LABEL_COUNT];
    for (size_t i = 0; i < EI_CLASSIFIER_LABEL_COUNT; i++) {
        scores[i] = result.classification[i].value;
        LOGI("   👉 %s: %.2f%%", result.classification[i].label, scores[i] * 100.0f);
    }
    
    env->SetFloatArrayRegion(predictions, 0, EI_CLASSIFIER_LABEL_COUNT, scores);
    env->ReleaseFloatArrayElements(audioData, audioSamples, 0);
    
    return predictions;
}

/**
 * Get classifier frequency (sample rate)
 */
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseClassifier_nativeGetFrequency(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_FREQUENCY;
}

/**
 * Get required sample count
 */
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseClassifier_nativeGetSampleCount(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_RAW_SAMPLE_COUNT;
}

} // extern "C"

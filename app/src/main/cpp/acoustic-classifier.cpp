#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>

// Edge Impulse SDK includes for acoustic scene model
#include "acoustic-model/edge-impulse-sdk/classifier/ei_run_classifier.h"
#include "acoustic-model/edge-impulse-sdk/dsp/numpy.hpp"

#define LOG_TAG "EdgeImpulseAcoustic"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Global context for signal callback
struct AcousticSliceCtx {
    const float *p;
    size_t len;
};

static thread_local AcousticSliceCtx g_acoustic_ctx;

/**
 * Callback for Edge Impulse to fetch signal data
 */
static int get_acoustic_signal_data(size_t offset, size_t length, float *out_ptr) {
    if (!g_acoustic_ctx.p) {
        LOGE("❌ Error: g_acoustic_ctx.p is null in callback!");
        return -1;
    }

    if (offset + length > g_acoustic_ctx.len) {
        LOGE("❌ Error: Request out of bounds! off=%zu, len=%zu, total=%zu", 
             offset, length, g_acoustic_ctx.len);
        return -1;
    }

    // Copy data
    for (size_t i = 0; i < length; ++i) {
        out_ptr[i] = g_acoustic_ctx.p[offset + i];
    }

    return 0; // EIDSP_OK
}

extern "C"
JNIEXPORT jfloatArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseAcousticClassifier_nativeClassify(
        JNIEnv* env,
        jobject /* this */,
        jfloatArray audioData) {

    LOGI("[v1-ACOUSTIC] 🏠 Starting acoustic scene classification...");

    // Get audio data from Java
    jsize dataLen = env->GetArrayLength(audioData);
    LOGD("  Input size: %d floats", dataLen);

    // Get expected sample count (3 seconds @ 16kHz = 48000 samples)
    int expectedSize = EI_CLASSIFIER_RAW_SAMPLE_COUNT;
    
    if (dataLen != expectedSize) {
        LOGE("❌ Error: Expected %d samples, got %d", expectedSize, dataLen);
        return nullptr;
    }

    // Get Java float array
    jfloat* data = env->GetFloatArrayElements(audioData, nullptr);
    if (!data) {
        LOGE("❌ Error: Failed to get float array elements");
        return nullptr;
    }

    // CRITICAL: Scale normalized floats [-1.0, 1.0] back to PCM16 range [-32768, 32767]
    // The Edge Impulse SDK expects raw PCM values cast to float for quantized models
    std::vector<float> scaledData(dataLen);
    for (size_t i = 0; i < dataLen; i++) {
        scaledData[i] = data[i] * 32768.0f;
    }

    LOGD("📊 Input Data Preview (Scaled): [%.4f, %.4f, %.4f, %.4f, %.4f]", 
         scaledData[0], scaledData[1], scaledData[2], scaledData[3], scaledData[4]);

    // Set up global context for signal callback
    g_acoustic_ctx.p = scaledData.data();
    g_acoustic_ctx.len = static_cast<size_t>(dataLen);

    // Prepare signal structure
    signal_t signal;
    signal.total_length = dataLen;
    signal.get_data = &get_acoustic_signal_data;

    // Run classifier
    ei_impulse_result_t result = {0};
    EI_IMPULSE_ERROR res = run_classifier(&signal, &result, false);

    // Release Java array
    env->ReleaseFloatArrayElements(audioData, data, JNI_ABORT);
    g_acoustic_ctx.p = nullptr;

    if (res != EI_IMPULSE_OK) {
        LOGE("❌ Error: run_classifier failed (%d)", res);
        return nullptr;
    }

    LOGI("✅ Acoustic scene classification successful!");
    LOGD("  Timing: DSP=%d ms, Classification=%d ms, Anomaly=%d ms",
         result.timing.dsp, result.timing.classification, result.timing.anomaly);

    // Create result array
    int labelCount = EI_CLASSIFIER_LABEL_COUNT;
    jfloatArray jResult = env->NewFloatArray(labelCount);
    if (!jResult) {
        LOGE("❌ Error: Failed to create result array");
        return nullptr;
    }

    // Copy classification scores
    jfloat scores[labelCount];
    for (int i = 0; i < labelCount; i++) {
        scores[i] = result.classification[i].value;
        LOGD("  %s: %.2f%%", 
             result.classification[i].label, 
             scores[i] * 100.0f);
    }

    env->SetFloatArrayRegion(jResult, 0, labelCount, scores);

    return jResult;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseAcousticClassifier_getSampleCount(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_RAW_SAMPLE_COUNT;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseAcousticClassifier_getFrequency(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_FREQUENCY;
}

extern "C"
JNIEXPORT jobjectArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseAcousticClassifier_getLabels(
        JNIEnv* env,
        jobject /* this */) {
    
    int labelCount = EI_CLASSIFIER_LABEL_COUNT;
    jclass stringClass = env->FindClass("java/lang/String");
    jobjectArray labels = env->NewObjectArray(labelCount, stringClass, nullptr);

    for (int i = 0; i < labelCount; i++) {
        jstring label = env->NewStringUTF(ei_classifier_inferencing_categories[i]);
        env->SetObjectArrayElement(labels, i, label);
        env->DeleteLocalRef(label);
    }

    return labels;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseAcousticClassifier_getLabelCount(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_LABEL_COUNT;
}

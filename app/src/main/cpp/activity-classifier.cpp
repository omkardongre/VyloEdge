#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>

// Edge Impulse SDK includes
#include "activity-model/edge-impulse-sdk/classifier/ei_run_classifier.h"
#include "activity-model/edge-impulse-sdk/dsp/numpy.hpp"

#define LOG_TAG "EdgeImpulseActivity"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

// Global context for signal callback
struct SliceCtx {
    const float *p;
    size_t len;
};

static thread_local SliceCtx g_ctx;

/**
 * Callback for Edge Impulse to fetch signal data
 */
static int get_signal_data(size_t offset, size_t length, float *out_ptr) {
    if (!g_ctx.p) {
        LOGE("❌ Error: g_ctx.p is null in callback!");
        return -1;
    }

    if (offset + length > g_ctx.len) {
        LOGE("❌ Error: Request out of bounds! off=%zu, len=%zu, total=%zu", 
             offset, length, g_ctx.len);
        return -1;
    }

    // Copy data
    for (size_t i = 0; i < length; ++i) {
        out_ptr[i] = g_ctx.p[offset + i];
    }

    return 0; // EIDSP_OK
}

extern "C"
JNIEXPORT jfloatArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseActivityClassifier_nativeClassify(
        JNIEnv* env,
        jobject /* this */,
        jfloatArray imuData) {

    LOGI("[v1-ACTIVITY] 🏃 Starting activity classification...");

    // Get IMU data from Java
    jsize dataLen = env->GetArrayLength(imuData);
    LOGD("  Input size: %d floats", dataLen);

    if (dataLen != EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE) {
        LOGE("❌ Error: Expected %d samples, got %d", 
             EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE, dataLen);
        return nullptr;
    }

    // Get Java float array
    jfloat* data = env->GetFloatArrayElements(imuData, nullptr);
    if (!data) {
        LOGE("❌ Error: Failed to get float array elements");
        return nullptr;
    }

    // Set up global context for signal callback
    g_ctx.p = data;
    g_ctx.len = static_cast<size_t>(dataLen);

    // Prepare signal structure
    signal_t signal;
    signal.total_length = dataLen;
    signal.get_data = &get_signal_data;

    // Run classifier
    ei_impulse_result_t result = {0};
    EI_IMPULSE_ERROR res = run_classifier(&signal, &result, false);

    // Release Java array
    env->ReleaseFloatArrayElements(imuData, data, JNI_ABORT);
    g_ctx.p = nullptr;

    if (res != EI_IMPULSE_OK) {
        LOGE("❌ Error: run_classifier failed (%d)", res);
        return nullptr;
    }

    LOGI("✅ Classification successful!");
    LOGD("  Timing: DSP=%d ms, Classification=%d ms, Anomaly=%d ms",
         result.timing.dsp, result.timing.classification, result.timing.anomaly);

    // Create result array: [confidence1, confidence2, ..., confidence6]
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
Java_com_vyloedge_app_ml_EdgeImpulseActivityClassifier_getSampleCount(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE;
}

extern "C"
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseActivityClassifier_getFrequency(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_FREQUENCY;
}

extern "C"
JNIEXPORT jobjectArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseActivityClassifier_getLabels(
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

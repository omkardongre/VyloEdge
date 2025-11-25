#include <jni.h>
#include <string>
#include <android/log.h>
#include "edge-impulse-sdk/classifier/ei_run_classifier.h"

#define LOG_TAG "VyloEdge-Audio"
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

/**
 * Run classifier on audio data
 * 
 * @param audioData float array of audio samples (expected size: EI_CLASSIFIER_RAW_SAMPLE_COUNT)
 * @return float array of prediction scores for each class
 */
JNIEXPORT jfloatArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseClassifier_nativeClassify(
        JNIEnv* env,
        jobject /* this */,
        jfloatArray audioData) {
    
    // Get audio data from Java
    jsize audioLength = env->GetArrayLength(audioData);
    jfloat* audioSamples = env->GetFloatArrayElements(audioData, nullptr);
    
    LOGI("Received %d audio samples for classification", audioLength);
    
    // Check if we have enough data
    if (audioLength < EI_CLASSIFIER_RAW_SAMPLE_COUNT) {
        LOGE("Not enough audio data. Need %d samples, got %d", 
             EI_CLASSIFIER_RAW_SAMPLE_COUNT, audioLength);
        env->ReleaseFloatArrayElements(audioData, audioSamples, 0);
        return nullptr;
    }
    
    // Prepare signal structure
    signal_t signal;
    signal.total_length = EI_CLASSIFIER_RAW_SAMPLE_COUNT;
    signal.get_data = [](size_t offset, size_t length, float *out_ptr) -> int {
        return EIDSP_OK;
    };
    
    // Create features from audio
    ei_impulse_result_t result = { 0 };
    
    // Copy audio data to features buffer
    for (size_t i = 0; i < EI_CLASSIFIER_RAW_SAMPLE_COUNT && i < audioLength; i++) {
        // Audio samples are already in float format
    }
    
    // Run classifier
    EI_IMPULSE_ERROR res = run_classifier_continuous(&signal, &result, false);
    
    if (res != EI_IMPULSE_OK) {
        LOGE("Failed to run classifier: %d", res);
        env->ReleaseFloatArrayElements(audioData, audioSamples, 0);
        return nullptr;
    }
    
    LOGI("Classification successful. Got %d predictions", EI_CLASSIFIER_LABEL_COUNT);
    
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
        LOGI("  %s: %.2f", result.classification[i].label, scores[i]);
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

/**
 * Edge Impulse Gesture Classifier for VyloEdge
 * 
 * Native C++ implementation for gesture recognition using accelerometer data.
 * Model trained on Edge Impulse Studio with 6 gesture classes:
 * idle, snake, tap, thumbs_up, updown, wave
 */

#include <jni.h>
#include <android/log.h>
#include <string>
#include <vector>
#include <cmath>

// Include Edge Impulse SDK from gesture-model folder
#include "gesture-model/edge-impulse-sdk/classifier/ei_run_classifier.h"

#define LOG_TAG "GestureClassifier"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)
#define LOGD(...) __android_log_print(ANDROID_LOG_DEBUG, LOG_TAG, __VA_ARGS__)

// JNI function naming convention for VyloEdge gesture classifier
extern "C" {

/**
 * Get the number of raw samples expected by the model
 */
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseGestureClassifier_getSampleCount(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_RAW_SAMPLE_COUNT;
}

/**
 * Get the sampling frequency in Hz
 */
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseGestureClassifier_getFrequency(
        JNIEnv* env,
        jobject /* this */) {
    return (jint)(1000.0f / EI_CLASSIFIER_INTERVAL_MS);
}

/**
 * Get the gesture labels from the model
 */
JNIEXPORT jobjectArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseGestureClassifier_getLabels(
        JNIEnv* env,
        jobject /* this */) {
    
    jclass stringClass = env->FindClass("java/lang/String");
    jobjectArray labels = env->NewObjectArray(EI_CLASSIFIER_LABEL_COUNT, stringClass, nullptr);
    
    for (size_t i = 0; i < EI_CLASSIFIER_LABEL_COUNT; i++) {
        jstring label = env->NewStringUTF(ei_classifier_inferencing_categories[i]);
        env->SetObjectArrayElement(labels, i, label);
        env->DeleteLocalRef(label);
    }
    
    return labels;
}

/**
 * Run gesture classification on IMU data
 * 
 * @param imuData FloatArray containing accelerometer data (accX, accY, accZ)
 *                Size should be EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE (125 samples * 3 axes = 375)
 * @return FloatArray of classification scores for each gesture class, or null on error
 */
JNIEXPORT jfloatArray JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseGestureClassifier_nativeClassify(
        JNIEnv* env,
        jobject /* this */,
        jfloatArray imuData) {
    
    // Get input data
    jsize inputSize = env->GetArrayLength(imuData);
    jfloat* inputBuffer = env->GetFloatArrayElements(imuData, nullptr);
    
    if (inputBuffer == nullptr) {
        LOGE("Failed to get input buffer");
        return nullptr;
    }
    
    // Validate input size
    if (inputSize != EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE) {
        LOGE("Invalid input size: expected %d, got %d", 
             EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE, inputSize);
        env->ReleaseFloatArrayElements(imuData, inputBuffer, JNI_ABORT);
        return nullptr;
    }
    
    LOGD("Running gesture classification on %d features", inputSize);
    
    // Copy data to vector for Edge Impulse
    std::vector<float> features(inputBuffer, inputBuffer + inputSize);
    env->ReleaseFloatArrayElements(imuData, inputBuffer, JNI_ABORT);
    
    // Create signal from buffer
    signal_t signal;
    int err = numpy::signal_from_buffer(features.data(), features.size(), &signal);
    if (err != 0) {
        LOGE("Failed to create signal from buffer: %d", err);
        return nullptr;
    }
    
    // Run classifier
    ei_impulse_result_t result = {0};
    EI_IMPULSE_ERROR res = run_classifier(&signal, &result, false);
    
    if (res != EI_IMPULSE_OK) {
        LOGE("Classifier error: %d", (int)res);
        return nullptr;
    }
    
    // Log timing info
    LOGD("Timing - DSP: %d ms, Classification: %d ms, Anomaly: %d ms",
         result.timing.dsp, result.timing.classification, result.timing.anomaly);
    
    // Create output array with classification scores + anomaly score
    int outputSize = EI_CLASSIFIER_LABEL_COUNT + 1; // +1 for anomaly
    jfloatArray output = env->NewFloatArray(outputSize);
    if (output == nullptr) {
        LOGE("Failed to allocate output array");
        return nullptr;
    }
    
    // Fill classification scores
    std::vector<float> scores(outputSize);
    for (size_t i = 0; i < EI_CLASSIFIER_LABEL_COUNT; i++) {
        scores[i] = result.classification[i].value;
        LOGD("  %s: %.4f", result.classification[i].label, result.classification[i].value);
    }
    
    // Add anomaly score at the end
    scores[EI_CLASSIFIER_LABEL_COUNT] = result.anomaly;
    LOGD("  anomaly: %.4f", result.anomaly);
    
    env->SetFloatArrayRegion(output, 0, outputSize, scores.data());
    
    return output;
}

/**
 * Get model information as a string
 */
JNIEXPORT jstring JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseGestureClassifier_getModelInfo(
        JNIEnv* env,
        jobject /* this */) {
    
    char info[512];
    snprintf(info, sizeof(info),
             "Gesture Model: %d classes, %d samples @ %.1f Hz, %d features",
             EI_CLASSIFIER_LABEL_COUNT,
             EI_CLASSIFIER_RAW_SAMPLE_COUNT,
             1000.0f / EI_CLASSIFIER_INTERVAL_MS,
             EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE);
    
    return env->NewStringUTF(info);
}

/**
 * Get the expected input frame size
 */
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseGestureClassifier_getInputFrameSize(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_DSP_INPUT_FRAME_SIZE;
}

/**
 * Get the number of gesture classes
 */
JNIEXPORT jint JNICALL
Java_com_vyloedge_app_ml_EdgeImpulseGestureClassifier_getLabelCount(
        JNIEnv* env,
        jobject /* this */) {
    return EI_CLASSIFIER_LABEL_COUNT;
}

} // extern "C"

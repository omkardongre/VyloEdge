# Edge Impulse C++ Library for VyloEdge Audio Classification
cmake_minimum_required(VERSION 3.22.1)

project("vyloedge_audio_v2")

set(CMAKE_VERBOSE_MAKEFILE TRUE)
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -v -stdlib=libc++")

include(edge-impulse-sdk/cmake/utils.cmake)

set(CMAKE_CXX_STANDARD 17)
# Fix 16KB page size compatibility for Android 15+ devices
set(CMAKE_EXE_LINKER_FLAGS "${CMAKE_EXE_LINKER_FLAGS} -Wl,-z,max-page-size=16384")
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384")
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(EI_SDK_FOLDER edge-impulse-sdk)

# NOTE: Removed global add_definitions to prevent conflicts between audio and activity models
# Each target now has its own compile definitions

link_directories(${CMAKE_SOURCE_DIR}/tflite/android64)

# Create native library
add_library(${CMAKE_PROJECT_NAME} SHARED
        audio-classifier.cpp)

# Audio model specific compile definitions
target_compile_definitions(${CMAKE_PROJECT_NAME} PRIVATE
    -DEI_CLASSIFIER_ENABLE_DETECTION_POSTPROCESS_OP=1
    -DEI_CLASSIFIER_USE_FULL_TFLITE=1
    -DNDEBUG
)

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
        .
)

# Collect C source files from Edge Impulse SDK
file(GLOB EI_C_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/TransformFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/CommonTables/*.c"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/BasicMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/ComplexMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/FastMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/SupportFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/MatrixFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/CMSIS/DSP/Source/StatisticsFunctions/*.c"
)

# Collect C++ source files from Edge Impulse SDK and model
file(GLOB EI_CPP_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/tflite-model/*.cpp"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/dsp/kissfft/*.cpp"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/dsp/dct/*.cpp"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/dsp/memory.cpp"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/porting/posix/*.c*"
        "${CMAKE_SOURCE_DIR}/edge-impulse-sdk/porting/mingw32/*.c*"
)

LIST(APPEND EI_CPP_SOURCE_FILES "${EI_SDK_FOLDER}/tensorflow/lite/c/common.c")

target_sources(${CMAKE_PROJECT_NAME} PRIVATE ${EI_C_SOURCE_FILES} ${EI_CPP_SOURCE_FILES})

# Link TensorFlow Lite and dependencies
target_link_libraries(${CMAKE_PROJECT_NAME}
        android
        log
        tensorflow-lite
        farmhash
        fft2d_fftsg
        fft2d_fftsg2d
        ruy
        XNNPACK
        cpuinfo
        pthreadpool)

# =============================================================================
# ACTIVITY RECOGNITION LIBRARY
# =============================================================================

project("vyloedge_activity")

set(ACTIVITY_SDK_FOLDER activity-model/edge-impulse-sdk)

link_directories(${CMAKE_SOURCE_DIR}/tflite/android64)

# Create activity classifier library
add_library(vyloedge_activity SHARED
        activity-classifier.cpp)

# Activity model specific compile definitions (isolated from audio model)
target_compile_definitions(vyloedge_activity PRIVATE
    -DEI_CLASSIFIER_ENABLE_DETECTION_POSTPROCESS_OP=1
    -DEI_CLASSIFIER_USE_FULL_TFLITE=1
    -DNDEBUG
)

target_include_directories(vyloedge_activity PRIVATE
        activity-model
        .
)

# Collect C source files from Activity Model SDK
file(GLOB ACTIVITY_C_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/TransformFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/CommonTables/*.c"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/BasicMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/ComplexMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/FastMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/SupportFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/MatrixFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/CMSIS/DSP/Source/StatisticsFunctions/*.c"
)

# Collect C++ source files from Activity Model SDK
file(GLOB ACTIVITY_CPP_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/activity-model/tflite-model/*.cpp"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/dsp/kissfft/*.cpp"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/dsp/dct/*.cpp"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/dsp/memory.cpp"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/porting/posix/*.c*"
        "${CMAKE_SOURCE_DIR}/activity-model/edge-impulse-sdk/porting/mingw32/*.c*"
)

LIST(APPEND ACTIVITY_CPP_SOURCE_FILES "${ACTIVITY_SDK_FOLDER}/tensorflow/lite/c/common.c")

target_sources(vyloedge_activity PRIVATE ${ACTIVITY_C_SOURCE_FILES} ${ACTIVITY_CPP_SOURCE_FILES})

# Link TensorFlow Lite for activity classifier
target_link_libraries(vyloedge_activity
        android
        log
        tensorflow-lite
        farmhash
        fft2d_fftsg
        fft2d_fftsg2d
        ruy
        XNNPACK
        cpuinfo
        pthreadpool)

# =============================================================================
# ACOUSTIC SCENE CLASSIFICATION LIBRARY (Model 3)
# =============================================================================

project("vyloedge_acoustic")

set(ACOUSTIC_SDK_FOLDER acoustic-model/edge-impulse-sdk)

link_directories(${CMAKE_SOURCE_DIR}/tflite/android64)

# Create acoustic scene classifier library
add_library(vyloedge_acoustic SHARED
        acoustic-classifier.cpp)

# Acoustic model specific compile definitions (isolated from other models)
target_compile_definitions(vyloedge_acoustic PRIVATE
    -DEI_CLASSIFIER_ENABLE_DETECTION_POSTPROCESS_OP=1
    -DEI_CLASSIFIER_USE_FULL_TFLITE=1
    -DNDEBUG
)

target_include_directories(vyloedge_acoustic PRIVATE
        acoustic-model
        .
)

# Collect C source files from Acoustic Model SDK
file(GLOB ACOUSTIC_C_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/TransformFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/CommonTables/*.c"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/BasicMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/ComplexMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/FastMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/SupportFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/MatrixFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/CMSIS/DSP/Source/StatisticsFunctions/*.c"
)

# Collect C++ source files from Acoustic Model SDK
file(GLOB ACOUSTIC_CPP_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/acoustic-model/tflite-model/*.cpp"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/dsp/kissfft/*.cpp"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/dsp/dct/*.cpp"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/dsp/memory.cpp"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/porting/posix/*.c*"
        "${CMAKE_SOURCE_DIR}/acoustic-model/edge-impulse-sdk/porting/mingw32/*.c*"
)

LIST(APPEND ACOUSTIC_CPP_SOURCE_FILES "${ACOUSTIC_SDK_FOLDER}/tensorflow/lite/c/common.c")

target_sources(vyloedge_acoustic PRIVATE ${ACOUSTIC_C_SOURCE_FILES} ${ACOUSTIC_CPP_SOURCE_FILES})

# Link TensorFlow Lite for acoustic classifier
target_link_libraries(vyloedge_acoustic
        android
        log
        tensorflow-lite
        farmhash
        fft2d_fftsg
        fft2d_fftsg2d
        ruy
        XNNPACK
        cpuinfo
        pthreadpool)

# =============================================================================
# GESTURE RECOGNITION LIBRARY (Model 4)
# =============================================================================

project("vyloedge_gesture")

set(GESTURE_SDK_FOLDER gesture-model/edge-impulse-sdk)

link_directories(${CMAKE_SOURCE_DIR}/tflite/android64)

# Create gesture classifier library
add_library(vyloedge_gesture SHARED
        gesture-classifier.cpp)

# Gesture model specific compile definitions (isolated from other models)
target_compile_definitions(vyloedge_gesture PRIVATE
    -DEI_CLASSIFIER_ENABLE_DETECTION_POSTPROCESS_OP=1
    -DEI_CLASSIFIER_USE_FULL_TFLITE=1
    -DNDEBUG
)

target_include_directories(vyloedge_gesture PRIVATE
        gesture-model
        .
)

# Collect C source files from Gesture Model SDK
file(GLOB GESTURE_C_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/TransformFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/CommonTables/*.c"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/BasicMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/ComplexMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/FastMathFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/SupportFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/MatrixFunctions/*.c"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/CMSIS/DSP/Source/StatisticsFunctions/*.c"
)

# Collect C++ source files from Gesture Model SDK
file(GLOB GESTURE_CPP_SOURCE_FILES
        "${CMAKE_SOURCE_DIR}/gesture-model/tflite-model/*.cpp"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/dsp/kissfft/*.cpp"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/dsp/dct/*.cpp"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/dsp/memory.cpp"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/porting/posix/*.c*"
        "${CMAKE_SOURCE_DIR}/gesture-model/edge-impulse-sdk/porting/mingw32/*.c*"
)

LIST(APPEND GESTURE_CPP_SOURCE_FILES "${GESTURE_SDK_FOLDER}/tensorflow/lite/c/common.c")

target_sources(vyloedge_gesture PRIVATE ${GESTURE_C_SOURCE_FILES} ${GESTURE_CPP_SOURCE_FILES})

# Link TensorFlow Lite for gesture classifier
target_link_libraries(vyloedge_gesture
        android
        log
        tensorflow-lite
        farmhash
        fft2d_fftsg
        fft2d_fftsg2d
        ruy
        XNNPACK
        cpuinfo
        pthreadpool)

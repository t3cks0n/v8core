cmake_minimum_required(VERSION 3.22.1)
project(v8core_jni LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

if(NOT DEFINED MNN_ROOT)
    message(FATAL_ERROR "MNN_ROOT must be provided")
endif()

set(JNILIBS_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}")

foreach(LIB_NAME MNN MNN_Express MNNOpenCV llm diffusion)
    add_library(${LIB_NAME} SHARED IMPORTED)
    set_target_properties(${LIB_NAME} PROPERTIES
        IMPORTED_LOCATION "${JNILIBS_DIR}/lib${LIB_NAME}.so"
    )
endforeach()

add_library(v8core_jni SHARED v8core_jni.cpp)

target_include_directories(v8core_jni PRIVATE
    "${MNN_ROOT}/include"
    "${MNN_ROOT}/transformers/llm/engine/include"
    "${MNN_ROOT}/transformers/diffusion/engine/include"
)

target_compile_options(v8core_jni PRIVATE -fno-exceptions -Wall -Wextra)

target_link_libraries(v8core_jni PRIVATE
    diffusion
    llm
    MNNOpenCV
    MNN_Express
    MNN
    log
    android
)

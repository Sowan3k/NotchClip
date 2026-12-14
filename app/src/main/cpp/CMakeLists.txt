cmake_minimum_required(VERSION 3.22.1)
project(notchclip C CXX)

set(CMAKE_CXX_STANDARD 17)
set(WHISPER_DIR ${CMAKE_CURRENT_SOURCE_DIR}/whisper.cpp)

# ggml / whisper configuration.
# The CPU backend is built in several variants (ARMv8.0, v8.2+dotprod, v8.2+fp16,
# v8.6+i8mm, v9) and the best one for the phone is chosen at runtime.
set(BUILD_SHARED_LIBS        ON  CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL          ON  CACHE BOOL "" FORCE)
set(GGML_CPU_ALL_VARIANTS    ON  CACHE BOOL "" FORCE)
set(GGML_NATIVE              OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP              OFF CACHE BOOL "" FORCE)
set(GGML_CCACHE              OFF CACHE BOOL "" FORCE)
set(GGML_ALL_WARNINGS        OFF CACHE BOOL "" FORCE)
set(WHISPER_ALL_WARNINGS     OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_TESTS      OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_EXAMPLES   OFF CACHE BOOL "" FORCE)
set(WHISPER_BUILD_SERVER     OFF CACHE BOOL "" FORCE)
set(WHISPER_CURL             OFF CACHE BOOL "" FORCE)
set(WHISPER_SDL2             OFF CACHE BOOL "" FORCE)

add_subdirectory(${WHISPER_DIR} whisper-build)

add_library(notchclip SHARED notchclip_jni.cpp)
target_include_directories(notchclip PRIVATE ${WHISPER_DIR}/include ${WHISPER_DIR}/ggml/include)
target_compile_options(notchclip PRIVATE -O3 -fvisibility=hidden -Wall)
target_link_libraries(notchclip PRIVATE whisper ggml ggml-base android log)
# Keep native code compatible with 16 KB page size devices (Android 15+).
target_link_options(notchclip PRIVATE "-Wl,-z,max-page-size=16384")

cmake_minimum_required(VERSION 3.22.1)
project(mosstile_jni LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Mobile-safe defaults for stable-diffusion.cpp & ggml on Android arm64-v8a
set(SD_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(SD_BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
set(SD_BUILD_SHARED_GGML_LIB OFF CACHE BOOL "" FORCE)
set(SD_OPENSSL OFF CACHE BOOL "" FORCE)
set(SD_WEBP OFF CACHE BOOL "" FORCE)
set(SD_WEBM OFF CACHE BOOL "" FORCE)
set(SD_OPUS OFF CACHE BOOL "" FORCE)
set(SD_BUILD_PCH OFF CACHE BOOL "" FORCE)

set(GGML_NATIVE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)

set(SD_CPP_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/stable-diffusion.cpp")
add_subdirectory("${SD_CPP_DIR}" "${CMAKE_CURRENT_BINARY_DIR}/sd_cpp_build")

add_library(mosstile_jni SHARED
    moss_jni.cpp
)

target_include_directories(mosstile_jni PRIVATE
    "${SD_CPP_DIR}/include"
)

find_library(log-lib log)

target_link_libraries(mosstile_jni PRIVATE
    stable-diffusion
    ${log-lib}
)

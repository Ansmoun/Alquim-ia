cmake_minimum_required(VERSION 3.22.1)
project(spes-llama)

set(LLAMA_SOURCE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp)

if(NOT EXISTS ${LLAMA_SOURCE_DIR}/CMakeLists.txt)
    message(FATAL_ERROR
        "Falta llama.cpp en ${LLAMA_SOURCE_DIR}. Ejecuta android/setup.sh antes de compilar.")
endif()

set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE OFF CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_REPACK OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER OFF CACHE BOOL "" FORCE)

add_subdirectory(${LLAMA_SOURCE_DIR} llama-build)

add_library(spes-llama SHARED llama-jni.cpp)
target_include_directories(spes-llama PRIVATE
    ${LLAMA_SOURCE_DIR}/common
    ${LLAMA_SOURCE_DIR}/vendor)
find_library(log-lib log)
target_link_libraries(spes-llama llama llama-common ${log-lib})

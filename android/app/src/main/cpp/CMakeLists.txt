cmake_minimum_required(VERSION 3.22.1)
project(spes-llama)

set(LLAMA_SOURCE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/llama.cpp)

if(NOT EXISTS ${LLAMA_SOURCE_DIR}/CMakeLists.txt)
    message(FATAL_ERROR
        "Falta llama.cpp en ${LLAMA_SOURCE_DIR}. Ejecuta android/setup.sh antes de compilar.")
endif()

set(LLAMA_BUILD_COMMON ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TOOLS ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_SERVER ON CACHE BOOL "" FORCE)
set(LLAMA_BUILD_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_USE_PREBUILT_UI OFF CACHE BOOL "" FORCE)
set(LLAMA_OPENSSL OFF CACHE BOOL "" FORCE)
set(LLAMA_CURL OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_EXAMPLES OFF CACHE BOOL "" FORCE)
set(LLAMA_BUILD_TESTS OFF CACHE BOOL "" FORCE)
set(GGML_LLAMAFILE ON CACHE BOOL "" FORCE)
set(GGML_OPENMP OFF CACHE BOOL "" FORCE)
set(GGML_BACKEND_DL OFF CACHE BOOL "" FORCE)
set(GGML_CPU_REPACK OFF CACHE BOOL "" FORCE)

# Cortex-A73 (big cores del spes): instrucciones disponibles sin suposiciones
# peligrosas. tinyBLAS (GGML_LLAMAFILE=ON) cubre las matmul Q4_K.
set(CMAKE_C_FLAGS   "${CMAKE_C_FLAGS} -mcpu=cortex-a73")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -mcpu=cortex-a73")

add_subdirectory(${LLAMA_SOURCE_DIR} llama-build)

add_library(spes-server SHARED spes-server.cpp)
find_library(log-lib log)
target_link_libraries(spes-server llama-server-impl ${log-lib})

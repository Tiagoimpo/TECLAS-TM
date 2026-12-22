cmake_minimum_required(VERSION 3.22.1)
project("teclastm")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

find_package(oboe REQUIRED CONFIG)

set(ENGINE_V2_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/engine_v2")
set(ENGINE_V2_SOURCES "")
if(EXISTS "${ENGINE_V2_DIR}/fluidlite_bridge.cpp")
    list(APPEND ENGINE_V2_SOURCES "${ENGINE_V2_DIR}/fluidlite_bridge.cpp")
endif()
if(EXISTS "${ENGINE_V2_DIR}/fluidlite_jni.cpp")
    list(APPEND ENGINE_V2_SOURCES "${ENGINE_V2_DIR}/fluidlite_jni.cpp")
endif()

add_library(
    teclastm
    SHARED
    engine.cpp
    ${ENGINE_V2_SOURCES}
)

find_library(
    log-lib
    log
)

target_include_directories(
    teclastm
    PRIVATE
    ${CMAKE_CURRENT_SOURCE_DIR}
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party
)

target_compile_options(
    teclastm
    PRIVATE
    -O3
    -Wall
    -Wextra
)

set(FLUIDLITE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/fluidlite")
set(FLUIDLITE_BUILD_INC "${CMAKE_CURRENT_BINARY_DIR}/fluidlite_build/include")
set(FLUIDSYNTH_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libfluidsynth.so")
set(FLUIDSYNTH_INC "${CMAKE_CURRENT_SOURCE_DIR}/third_party/fluidsynth/include")

set(EXTRA_LIBS "")

if(EXISTS "${FLUIDLITE_DIR}/CMakeLists.txt")
    message(STATUS "TECLAS-TM: Compilando FluidLite estatico de third_party/fluidlite")
    set(FLUIDLITE_BUILD_SHARED OFF CACHE BOOL "" FORCE)
    add_subdirectory("${FLUIDLITE_DIR}" fluidlite_build)
    target_include_directories(
        teclastm
        PRIVATE
        "${FLUIDLITE_DIR}/include"
        "${FLUIDLITE_BUILD_INC}"
        "${CMAKE_CURRENT_BINARY_DIR}/fluidlite_build"
    )
    target_compile_definitions(teclastm PRIVATE USE_FLUIDLITE=1)
    list(APPEND EXTRA_LIBS fluidlite)
elseif(EXISTS "${FLUIDLITE_DIR}/include/fluidlite.h")
    target_include_directories(teclastm PRIVATE "${FLUIDLITE_DIR}/include")
    target_compile_definitions(teclastm PRIVATE USE_FLUIDLITE=1)
endif()

if(EXISTS "${FLUIDSYNTH_LIB}" AND EXISTS "${FLUIDSYNTH_INC}/fluidsynth.h")
    message(STATUS "TECLAS-TM: FluidSynth encontrado para ${ANDROID_ABI} — ativando backend USE_FLUIDSYNTH")
    add_library(fluidsynth SHARED IMPORTED)
    set_target_properties(fluidsynth PROPERTIES IMPORTED_LOCATION "${FLUIDSYNTH_LIB}")
    target_include_directories(teclastm PRIVATE "${FLUIDSYNTH_INC}")
    target_compile_definitions(teclastm PRIVATE USE_FLUIDSYNTH=1)
    list(APPEND EXTRA_LIBS fluidsynth)
else()
    message(STATUS "TECLAS-TM: FluidSynth nao encontrado — mantendo fallback TinySoundFont (tsf.h)")
endif()

target_link_libraries(
    teclastm
    PRIVATE
    ${EXTRA_LIBS}
    oboe::oboe
    ${log-lib}
    android
)

cmake_minimum_required(VERSION 3.22.1)
project("teclastm")

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

find_package(oboe REQUIRED CONFIG)

add_library(
    teclastm
    SHARED
    engine.cpp
    third_party/engine_v2/fluidlite_jni.cpp
    third_party/engine_v2/fluidlite_bridge.cpp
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
    ${CMAKE_CURRENT_SOURCE_DIR}/third_party/fluidlite/include
)

target_compile_options(
    teclastm
    PRIVATE
    -O3
    -Wall
    -Wextra
)

set(FLUIDSYNTH_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libfluidsynth.so")
set(FLUIDSYNTH_INC "${CMAKE_CURRENT_SOURCE_DIR}/third_party/fluidsynth/include")

set(FLUIDLITE_DIR "${CMAKE_CURRENT_SOURCE_DIR}/third_party/fluidlite")
if(EXISTS "${FLUIDLITE_DIR}/CMakeLists.txt" AND EXISTS "${FLUIDLITE_DIR}/include/fluidlite.h")
    message(STATUS "TECLAS-TM: FluidLite encontrado - compilando alvo estatico sem GLib2")
    set(FLUIDLITE_BUILD_SHARED OFF CACHE BOOL "" FORCE)
    set(ENABLE_SF3 OFF CACHE BOOL "" FORCE)
    add_subdirectory("${FLUIDLITE_DIR}" fluidlite_build)
set(_FL_VER_DIR "${CMAKE_CURRENT_BINARY_DIR}/fluidlite_build/fluidlite")
if(NOT EXISTS "${_FL_VER_DIR}/version.h")
  file(MAKE_DIRECTORY "${_FL_VER_DIR}")
  file(WRITE "${_FL_VER_DIR}/version.h" "#pragma once\n#define FLUIDLITE_VERSION_MAJOR 1\n#define FLUIDLITE_VERSION_MINOR 2\n#define FLUIDLITE_VERSION_PATCH 0\n#define FLUIDLITE_VERSION \"1.2.0\"\n")
endif()
    target_include_directories(teclastm PRIVATE "${FLUIDLITE_DIR}/include" "${CMAKE_CURRENT_BINARY_DIR}/fluidlite_build/fluidlite")
    target_compile_definitions(teclastm PRIVATE USE_FLUIDLITE=1)
    target_sources(teclastm PRIVATE "${CMAKE_CURRENT_SOURCE_DIR}/third_party/engine_v2/fluidlite_bridge.cpp"
    "${CMAKE_CURRENT_SOURCE_DIR}/third_party/engine_v2/fluidlite_jni.cpp")
    target_link_libraries(teclastm PRIVATE fluidlite-static oboe::oboe ${log-lib} android)
elseif(EXISTS "${FLUIDSYNTH_LIB}" AND EXISTS "${FLUIDSYNTH_INC}/fluidsynth.h")
    message(STATUS "TECLAS-TM: FluidSynth encontrado para ${ANDROID_ABI} — ativando backend USE_FLUIDSYNTH")
    add_library(fluidsynth SHARED IMPORTED)
    set_target_properties(fluidsynth PROPERTIES IMPORTED_LOCATION "${FLUIDSYNTH_LIB}")
    target_include_directories(teclastm PRIVATE "${FLUIDSYNTH_INC}")
    target_compile_definitions(teclastm PRIVATE USE_FLUIDSYNTH=1)
    target_link_libraries(
        teclastm
        PRIVATE
        fluidsynth
        oboe::oboe
        ${log-lib}
        android
    )
else()
    message(STATUS "TECLAS-TM: FluidSynth nao encontrado — mantendo fallback TinySoundFont (tsf.h)")
    target_link_libraries(
        teclastm
        PRIVATE
        oboe::oboe
        ${log-lib}
        android
    )
endif()

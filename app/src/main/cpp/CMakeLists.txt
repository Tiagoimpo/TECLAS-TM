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

target_link_libraries(
    teclastm
    PRIVATE
    oboe::oboe
    ${log-lib}
    android
)

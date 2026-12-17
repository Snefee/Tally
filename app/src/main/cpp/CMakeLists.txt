cmake_minimum_required(VERSION 3.22.1)

project(tally C)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED ON)

set(ZDTUN_DIR ${CMAKE_CURRENT_SOURCE_DIR}/zdtun)

# zdtun.c includes socks5.c itself, so it must not be listed here.
add_library(tally SHARED
    vpncore.c
    ${ZDTUN_DIR}/zdtun.c
    ${ZDTUN_DIR}/utils.c)

target_include_directories(tally PRIVATE ${CMAKE_CURRENT_SOURCE_DIR} ${ZDTUN_DIR})

# ANDROID / _LITTLE_ENDIAN are required by zdtun (see its own CMakeLists.txt).
# The limits below override the zdtun defaults, see zdtun/PATCHES.md.
target_compile_definitions(tally PRIVATE
    ANDROID
    _LITTLE_ENDIAN
    MAX_NUM_SOCKETS=480
    NUM_SOCKETS_AFTER_PURGE=400
    TCP_TIMEOUT_SEC=3600)

target_compile_options(tally PRIVATE
    -Wall -Wno-unused-variable -Wno-unused-function -fPIC)

# Keep the library loadable on devices with 16 KB memory pages.
target_link_options(tally PRIVATE -Wl,-z,max-page-size=16384)

target_link_libraries(tally log)

cmake_minimum_required(VERSION 3.22.1)
project(audiotoolz C)

file(GLOB LAME_SOURCES ${CMAKE_CURRENT_SOURCE_DIR}/lame/*.c)

add_library(mp3 SHARED mp3_jni.c ${LAME_SOURCES})
target_include_directories(mp3 PRIVATE lame)
target_compile_definitions(mp3 PRIVATE HAVE_CONFIG_H NDEBUG)
# LAME is old C: silence its warnings, keep it fast even in debug builds.
target_compile_options(mp3 PRIVATE -O3 -ffast-math -w -fvisibility=hidden)
target_link_libraries(mp3 PRIVATE m)
# Phones with 16 KB memory pages need this alignment.
target_link_options(mp3 PRIVATE -Wl,-z,max-page-size=16384)

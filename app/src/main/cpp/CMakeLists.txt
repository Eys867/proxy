cmake_minimum_required(VERSION 3.22.1)

project(freedpi_native C)

# ByeDPI (ciadpi) is compiled into one shared library together with a small
# JNI front end. The sources live in cpp/byedpi (MIT, see byedpi/LICENSE).
file(GLOB BYEDPI_SRC CONFIGURE_DEPENDS "${CMAKE_CURRENT_SOURCE_DIR}/byedpi/*.c")

add_library(byedpi SHARED ${BYEDPI_SRC} byedpi_jni.c)

target_include_directories(byedpi PRIVATE byedpi)
target_compile_options(byedpi PRIVATE -std=c99 -O2 -Wall -Wno-unused -Wextra
        -Wno-unused-parameter -pedantic)
target_compile_definitions(byedpi PRIVATE ANDROID_APP)
target_link_libraries(byedpi PRIVATE log android)

# ciadpi calls daemon(); it makes no sense inside an app process.
target_link_options(byedpi PRIVATE "-Wl,--wrap=daemon")

# 16 KB page size support for Android 15+.
target_link_options(byedpi PRIVATE "-Wl,-z,max-page-size=16384")

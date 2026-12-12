cmake_minimum_required(VERSION 3.22)
project(cinemapipeline CXX)

add_library(cinemapipeline SHARED
        native_pipeline.cpp
        ring_buffer.cpp
        encoder.cpp
        gl_debayer.cpp
        film_renderer.cpp
        audio_capture.cpp
        dng_writer.cpp)

target_compile_options(cinemapipeline PRIVATE -Wall -O2)

target_link_libraries(cinemapipeline
        android
        log
        EGL
        GLESv3
        mediandk
        nativewindow
        aaudio)

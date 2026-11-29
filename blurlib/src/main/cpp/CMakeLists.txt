cmake_minimum_required(VERSION 3.22.1)
project(blurnative LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(blurnative SHARED
    blur.cpp
    blur_jni.cpp
    liquid.cpp
    liquid_jni.cpp
)

target_compile_options(blurnative PRIVATE -O3)
target_link_libraries(blurnative android jnigraphics)

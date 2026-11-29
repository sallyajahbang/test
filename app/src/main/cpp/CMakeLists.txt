cmake_minimum_required(VERSION 3.22.1)
project(sallyblur LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(sallyblur SHARED
    sally_jni.cpp
    blur.cpp
    liquid.cpp
)

target_compile_options(sallyblur PRIVATE -O3)
target_link_libraries(sallyblur android jnigraphics log)

cmake_minimum_required(VERSION 3.22.1)
project("sally_native")

add_library(sally_native SHARED
    native-lib.cpp
    blur/sally_blur.cpp
    blur/jni_blur.cpp
)

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)

target_link_libraries(sally_native ${log-lib} ${jnigraphics-lib})

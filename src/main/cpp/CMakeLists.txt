cmake_minimum_required(VERSION 3.22.1)
project(sallyblur LANGUAGES CXX)

add_library(sallyblur SHARED sally_blur.cpp)
target_compile_features(sallyblur PRIVATE cxx_std_17)

find_library(log-lib log)
find_library(gles-lib GLESv2)
target_link_libraries(sallyblur ${log-lib} ${gles-lib})

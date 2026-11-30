cmake_minimum_required(VERSION 3.22)
project(sallynative CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

add_library(sallynative SHARED
    native_lib.cpp
    trie.cpp
)

target_include_directories(sallynative PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})

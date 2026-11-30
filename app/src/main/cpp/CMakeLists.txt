cmake_minimum_required(VERSION 3.22.1)

project("headsup")

add_library(headsup SHARED native-lib.cpp)

find_library(log-lib log)

target_link_libraries(headsup ${log-lib})

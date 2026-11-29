cmake_minimum_required(VERSION 3.22.1)
project("sallycam")

add_library(sallycam SHARED native-lib.cpp)

find_library(log-lib log)
find_library(jnigraphics-lib jnigraphics)

target_link_libraries(sallycam ${log-lib} ${jnigraphics-lib})

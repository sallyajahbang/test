cmake_minimum_required(VERSION 3.22.1)
project("sallyspring")

add_library(sallyspring SHARED spring.cpp)

find_library(log-lib log)
target_link_libraries(sallyspring ${log-lib})

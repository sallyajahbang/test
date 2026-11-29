cmake_minimum_required(VERSION 3.22)
project(tgbridge CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# Build TDLib dari submodule. Cek nama target di td/CMakeLists.txt
# jika versi submodule kamu berbeda.
add_subdirectory(td EXCLUDE_FROM_ALL)

add_library(tgbridge SHARED td_bridge.cpp)
target_link_libraries(tgbridge PRIVATE Td::TdJson log)

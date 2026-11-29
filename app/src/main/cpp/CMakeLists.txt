cmake_minimum_required(VERSION 3.22)
project(tgbridge CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# OpenSSL di-build oleh workflow per ABI di folder OPENSSL_ANDROID_ROOT/<abi>
if(NOT DEFINED OPENSSL_ANDROID_ROOT)
    message(FATAL_ERROR "OPENSSL_ANDROID_ROOT belum diset")
endif()
set(OPENSSL_ROOT_DIR "${OPENSSL_ANDROID_ROOT}/${ANDROID_ABI}")
set(OPENSSL_USE_STATIC_LIBS TRUE)
find_package(OpenSSL REQUIRED)

# Build TDLib dari submodule
add_subdirectory(td EXCLUDE_FROM_ALL)

add_library(tgbridge SHARED td_bridge.cpp)
target_link_libraries(tgbridge PRIVATE Td::TdJson log)

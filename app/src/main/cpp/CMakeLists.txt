cmake_minimum_required(VERSION 3.22)
project(tgbridge CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

# OpenSSL di-build oleh workflow per ABI di OPENSSL_ANDROID_ROOT/<abi>.
# Path diset langsung supaya tidak bergantung pada pencarian find_package,
# karena toolchain Android membatasi pencarian library ke sysroot NDK.
if(NOT DEFINED OPENSSL_ANDROID_ROOT)
    message(FATAL_ERROR "OPENSSL_ANDROID_ROOT belum diset")
endif()
set(OPENSSL_ROOT_DIR "${OPENSSL_ANDROID_ROOT}/${ANDROID_ABI}")
set(OPENSSL_INCLUDE_DIR "${OPENSSL_ROOT_DIR}/include")
set(OPENSSL_CRYPTO_LIBRARY "${OPENSSL_ROOT_DIR}/lib/libcrypto.a")
set(OPENSSL_SSL_LIBRARY "${OPENSSL_ROOT_DIR}/lib/libssl.a")
set(OPENSSL_USE_STATIC_LIBS TRUE)
find_package(OpenSSL REQUIRED)

# Build TDLib dari submodule
add_subdirectory(td EXCLUDE_FROM_ALL)

add_library(tgbridge SHARED td_bridge.cpp)
target_link_libraries(tgbridge PRIVATE Td::TdJson log)

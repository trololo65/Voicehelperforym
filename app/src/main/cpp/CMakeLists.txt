cmake_minimum_required(VERSION 3.22.1)
project(tinyvoice)

set(TINYASR_LIB "${CMAKE_CURRENT_SOURCE_DIR}/prebuilt/${ANDROID_ABI}/libtinyasr.a")
if(NOT EXISTS "${TINYASR_LIB}")
    message(FATAL_ERROR "Missing ${TINYASR_LIB}. Run scripts/build-tinyasr.sh first.")
endif()

add_library(tinyasr STATIC IMPORTED)
set_target_properties(tinyasr PROPERTIES IMPORTED_LOCATION "${TINYASR_LIB}")

add_library(tinyvoice SHARED tinyvoice_jni.cpp)

find_library(log-lib log)
target_include_directories(tinyvoice PRIVATE
    "${CMAKE_CURRENT_SOURCE_DIR}/../../../../third_party/tinyasr/include")

target_link_libraries(tinyvoice
    tinyasr
    ${log-lib}
    android
    dl
    m)

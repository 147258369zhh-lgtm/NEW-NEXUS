cmake_minimum_required(VERSION 3.22.1)
project(nexo_plugin_runtime LANGUAGES C CXX)

if(ANDROID AND CMAKE_C_COMPILER_ID MATCHES "Clang")
    get_filename_component(NEXO_SOURCE_ROOT "${CMAKE_CURRENT_LIST_DIR}/../../../.." ABSOLUTE)
    add_compile_options("-ffile-prefix-map=${NEXO_SOURCE_ROOT}=Nexo")
endif()

set(QUICKJS_DIR "${CMAKE_CURRENT_LIST_DIR}/quickjs")
file(READ "${QUICKJS_DIR}/VERSION" QUICKJS_VERSION_RAW)
string(STRIP "${QUICKJS_VERSION_RAW}" QUICKJS_VERSION)
file(WRITE "${CMAKE_CURRENT_BINARY_DIR}/operit_quickjs.h" "#pragma once\n#include \"${QUICKJS_DIR}/quickjs.h\"\n")

add_library(quickjsjni SHARED quickjs_jni.cpp
    "${QUICKJS_DIR}/cutils.c" "${QUICKJS_DIR}/dtoa.c"
    "${QUICKJS_DIR}/libregexp.c" "${QUICKJS_DIR}/libunicode.c" "${QUICKJS_DIR}/quickjs.c")
target_compile_definitions(quickjsjni PRIVATE _GNU_SOURCE CONFIG_VERSION="${QUICKJS_VERSION}" NDEBUG)
target_compile_options(quickjsjni PRIVATE -O3 -fwrapv -funsigned-char -Wall -Wextra
    -Wno-sign-compare -Wno-missing-field-initializers -Wno-unused-parameter)
target_include_directories(quickjsjni PRIVATE "${CMAKE_CURRENT_BINARY_DIR}")
set_target_properties(quickjsjni PROPERTIES C_STANDARD 11 C_STANDARD_REQUIRED ON CXX_STANDARD 17 CXX_STANDARD_REQUIRED ON)
target_link_libraries(quickjsjni android log m)
target_link_options(quickjsjni PRIVATE "-Wl,-z,max-page-size=16384")

cmake_minimum_required(VERSION 3.22.1)
project(nin_jni C)

add_library(nin_jni SHARED nin_jni.c)

target_compile_options(nin_jni PRIVATE
    -O3
    -Wall
    -Wextra
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
)

target_link_options(nin_jni PRIVATE
    -Wl,--gc-sections
    -Wl,--strip-all
    -Wl,-z,relro
    -Wl,-z,now
    -Wl,-z,noexecstack
    -Wl,-z,max-page-size=16384
)

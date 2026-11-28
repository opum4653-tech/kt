cmake_minimum_required(VERSION 3.22.1)
project(nin_engine CXX)

add_library(nin_engine SHARED
    engine_core.cpp
    jni_bridge.cpp
)

target_compile_options(nin_engine PRIVATE
    -std=c++17
    -O3
    -fno-rtti
    -Wall
    -Wextra
    -ffunction-sections
    -fdata-sections
    -fvisibility=hidden
)

target_link_libraries(nin_engine PRIVATE
    log
)

target_link_options(nin_engine PRIVATE
    -Wl,--gc-sections
    -Wl,--strip-all
    -Wl,-z,relro
    -Wl,-z,now
    -Wl,-z,noexecstack
    -Wl,-z,max-page-size=16384
)

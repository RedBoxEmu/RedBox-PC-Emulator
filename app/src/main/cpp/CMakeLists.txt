cmake_minimum_required(VERSION 3.22.1)

project("redboxpcemulator")

set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,-z,max-page-size=16384")

add_library(
        ${CMAKE_PROJECT_NAME}
        SHARED
        redboxpcemulator.cpp
        redbox_qemu.cpp
        redbox_qemu_executor.cpp
        redbox_rge.cpp
)

target_compile_options(
        ${CMAKE_PROJECT_NAME}
        PRIVATE
        -O3
        -fomit-frame-pointer
        -funroll-loops
)

target_include_directories(
        ${CMAKE_PROJECT_NAME}
        PRIVATE
        ${CMAKE_CURRENT_SOURCE_DIR}
)

find_library(
        log-lib
        log
)

find_library(
        android-lib
        android
)

find_library(
        jnigraphics-lib
        jnigraphics
)

find_library(
        egl-lib
        EGL
)

find_library(
        glesv3-lib
        GLESv3
)

target_link_libraries(
        ${CMAKE_PROJECT_NAME}
        ${log-lib}
        ${android-lib}
        ${jnigraphics-lib}
        ${egl-lib}
        ${glesv3-lib}
        dl
)

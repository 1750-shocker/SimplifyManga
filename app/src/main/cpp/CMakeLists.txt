cmake_minimum_required(VERSION 3.22.1)
project(SimplifyMangaNative)

set(PaddleLite_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../PaddleLite")
include_directories(${PaddleLite_DIR}/cxx/include)

set(OpenCV_DIR "${CMAKE_CURRENT_SOURCE_DIR}/../../../OpenCV/sdk/native/jni")
find_package(OpenCV REQUIRED)
include_directories(${OpenCV_INCLUDE_DIRS})

aux_source_directory(. SOURCES)

set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -ffast-math -Ofast -Os")
set(CMAKE_CXX_FLAGS "${CMAKE_CXX_FLAGS} -fvisibility=hidden -fvisibility-inlines-hidden -fdata-sections -ffunction-sections")
set(CMAKE_SHARED_LINKER_FLAGS "${CMAKE_SHARED_LINKER_FLAGS} -Wl,--gc-sections -Wl,-z,nocopyreloc")

add_library(Native SHARED ${SOURCES})

find_library(log-lib log)
find_library(z-lib z)

target_link_libraries(
    Native
    ${PaddleLite_DIR}/cxx/libs/${ANDROID_ABI}/libpaddle_api_light_bundled.a
    ${OpenCV_LIBS}
    GLESv2
    EGL
    jnigraphics
    ${z-lib}
    ${log-lib}
)

add_custom_command(
    TARGET Native
    POST_BUILD
    COMMAND ${CMAKE_COMMAND} -E copy_if_different
    ${PaddleLite_DIR}/cxx/libs/${ANDROID_ABI}/libc++_shared.so
    ${CMAKE_LIBRARY_OUTPUT_DIRECTORY}/libc++_shared.so
)

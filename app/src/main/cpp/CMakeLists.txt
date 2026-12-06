cmake_minimum_required(VERSION 3.22.1)
project(torch_timeshift LANGUAGES C CXX)

if(NOT DEFINED FFMPEG_ROOT)
    message(FATAL_ERROR "FFMPEG_ROOT must point to the pinned minimal FFmpeg install.")
endif()

add_library(avutil SHARED IMPORTED)
add_library(avcodec SHARED IMPORTED)
add_library(avformat SHARED IMPORTED)

if(ANDROID)
    set_target_properties(avutil PROPERTIES IMPORTED_LOCATION "${FFMPEG_ROOT}/lib/libavutil.so")
    set_target_properties(avcodec PROPERTIES IMPORTED_LOCATION "${FFMPEG_ROOT}/lib/libavcodec.so")
    set_target_properties(avformat PROPERTIES IMPORTED_LOCATION "${FFMPEG_ROOT}/lib/libavformat.so")
else()
    set_target_properties(avutil PROPERTIES IMPORTED_IMPLIB "${FFMPEG_ROOT}/lib/libavutil.dll.a")
    set_target_properties(avcodec PROPERTIES IMPORTED_IMPLIB "${FFMPEG_ROOT}/lib/libavcodec.dll.a")
    set_target_properties(avformat PROPERTIES IMPORTED_IMPLIB "${FFMPEG_ROOT}/lib/libavformat.dll.a")
endif()

add_library(torch_timeshift SHARED timeshift_remuxer.cpp)
if(WIN32 AND NOT ANDROID)
    set_target_properties(torch_timeshift PROPERTIES PREFIX "")
endif()
target_compile_features(torch_timeshift PRIVATE cxx_std_17)
target_include_directories(torch_timeshift PRIVATE "${FFMPEG_ROOT}/include")
if(NOT ANDROID)
    find_package(JNI REQUIRED)
    target_include_directories(torch_timeshift PRIVATE ${JNI_INCLUDE_DIRS})
endif()
target_link_libraries(torch_timeshift PRIVATE avformat avcodec avutil)
target_compile_definitions(torch_timeshift PRIVATE __STDC_CONSTANT_MACROS)

if(ANDROID)
    target_link_options(torch_timeshift PRIVATE
        "-Wl,-z,max-page-size=16384"
        "-Wl,-z,common-page-size=16384"
    )
endif()

cmake_minimum_required(VERSION 3.20)
project(delos_sdl_controller LANGUAGES CXX)

find_package(JNI REQUIRED)
find_package(PkgConfig REQUIRED)
pkg_check_modules(SDL2 REQUIRED IMPORTED_TARGET sdl2)

add_library(delos-sdl-controller SHARED sdl_controller.cpp)
target_compile_features(delos-sdl-controller PRIVATE cxx_std_17)
target_include_directories(delos-sdl-controller PRIVATE ${JNI_INCLUDE_DIRS})
target_link_libraries(delos-sdl-controller PRIVATE PkgConfig::SDL2)
set_target_properties(delos-sdl-controller PROPERTIES CXX_VISIBILITY_PRESET hidden)

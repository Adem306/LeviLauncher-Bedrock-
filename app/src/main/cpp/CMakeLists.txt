cmake_minimum_required(VERSION 3.22)
project(levi LANGUAGES C CXX)

set(CMAKE_BUILD_TYPE RelWithDebInfo CACHE STRING "Build type" FORCE)
set(BUILD_SHARED_LIBS ON CACHE BOOL "Build shared libraries" FORCE)

if(ANDROID)
    set(CMAKE_POSITION_INDEPENDENT_CODE ON)
    add_link_options("-Wl,-z,max-page-size=16384")
endif()

add_library(cxxglobal SHARED cxxglobal/cxxglobal.c)
target_link_libraries(cxxglobal PRIVATE log dl)

add_library(levifullbright SHARED fullbright/fullbright.c)
target_link_libraries(levifullbright PRIVATE dl)

add_subdirectory(preloader)
add_subdirectory(libHttpClient/Build/libHttpClient.Android)
add_subdirectory(worldtools)

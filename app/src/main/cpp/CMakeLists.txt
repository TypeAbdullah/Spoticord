cmake_minimum_required(VERSION 3.22)
project(spotstretch CXX C)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)

set(BUNGEE_DIR ${CMAKE_CURRENT_SOURCE_DIR}/../../../../native-dsp/bungee)

if(NOT EXISTS ${BUNGEE_DIR}/bungee/Bungee.h)
    message(FATAL_ERROR
        "Bungee sources missing at ${BUNGEE_DIR}. The fetchBungee Gradle task "
        "should have cloned them; run ./gradlew :app:fetchBungee.")
endif()

add_library(pffft STATIC
    ${BUNGEE_DIR}/submodules/pffft/pffft.c
    ${BUNGEE_DIR}/submodules/pffft/fftpack.c)
target_compile_options(pffft PRIVATE -ffast-math -fno-finite-math-only -fno-exceptions)

file(GLOB BUNGEE_SOURCES ${BUNGEE_DIR}/src/*.cpp)

add_library(spotstretch SHARED stretch.cpp ${BUNGEE_SOURCES})

target_include_directories(spotstretch PRIVATE
    ${BUNGEE_DIR}
    ${BUNGEE_DIR}/submodules
    ${BUNGEE_DIR}/submodules/eigen)

target_compile_definitions(spotstretch PRIVATE
    BUNGEE_SELF_TEST=0
    eigen_assert=BUNGEE_ASSERT1
    BUNGEE_VERSION="${BUNGEE_VERSION}")

target_link_libraries(spotstretch PRIVATE pffft log)

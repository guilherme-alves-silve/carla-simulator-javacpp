cmake_minimum_required(VERSION 4.3)
project(carla_simulator_javacpp)

set(CMAKE_CXX_STANDARD 14)

include_directories(src/main/cpp)

add_executable(carla_simulator_javacpp
        src/main/cpp/CarlaBridge.cpp
        src/main/cpp/CarlaBridge.h)

# SPDX-License-Identifier: GPL-3.0-or-later
# Fonebrew's window on Ubuntu Touch. The core it talks to is built by ../core and put beside it.
cmake_minimum_required(VERSION 3.16)
project(fonebrew-ubuntu-touch CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_AUTOMOC ON)

file(STRINGS "${CMAKE_CURRENT_SOURCE_DIR}/../VERSION" FONEBREW_VERSION LIMIT_COUNT 1)
set(FONEBREW_PACKAGE "fonebrew.asystemofcells" CACHE STRING "The click package's name")

find_package(Qt5 REQUIRED COMPONENTS Core Gui Qml Quick)

add_executable(fonebrew src/main.cpp src/core.cpp src/keyedmodel.cpp src/shapes.cpp)
target_compile_definitions(fonebrew PRIVATE FONEBREW_PACKAGE="${FONEBREW_PACKAGE}" FONEBREW_VERSION="${FONEBREW_VERSION}" QT_DEPRECATED_WARNINGS)
option(FONEBREW_LOOK "Build in the picture taker that tools/look.sh drives" OFF)
if(FONEBREW_LOOK)
  target_compile_definitions(fonebrew PRIVATE FONEBREW_LOOK)
endif()
target_compile_options(fonebrew PRIVATE -Wall -Wextra)
target_link_libraries(fonebrew Qt5::Core Qt5::Gui Qt5::Qml Qt5::Quick)

install(TARGETS fonebrew RUNTIME DESTINATION bin)
install(DIRECTORY qml assets DESTINATION .)

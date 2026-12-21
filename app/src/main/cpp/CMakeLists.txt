cmake_minimum_required(VERSION 3.22.1)
project(enbees_usb_isoc LANGUAGES CXX)

add_library(enbees_usb_isoc SHARED
    enbees_usb_isoc.cpp
)

target_compile_features(enbees_usb_isoc PRIVATE cxx_std_17)
target_compile_options(enbees_usb_isoc PRIVATE -O2 -Wall -Wextra)

find_library(log-lib log)
target_link_libraries(enbees_usb_isoc PRIVATE ${log-lib})

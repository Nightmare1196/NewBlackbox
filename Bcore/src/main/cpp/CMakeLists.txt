cmake_minimum_required(VERSION 3.18.1)
project("spoof_engine")

# Bizim C++ faylımız
add_library(spoof_engine SHARED
    spoof_engine.cpp
)

# Dobby kitabxanasını tap və link et
# Qeyd: jniLibs-dəki .so faylını birbaşa link edirik
add_library(dobby SHARED IMPORTED)
set_target_properties(dobby PROPERTIES
    IMPORTED_LOCATION ${CMAKE_SOURCE_DIR}/../jniLibs/${ANDROID_ABI}/libdobby.so
    INTERFACE_INCLUDE_DIRECTORIES ${CMAKE_SOURCE_DIR}
)

# Sistem kitabxanalarını və Dobby-ni link et
target_link_libraries(spoof_engine
    dobby
    log
    dl
)
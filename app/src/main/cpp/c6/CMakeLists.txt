cmake_minimum_required(VERSION 3.22.1)
project(ghosttap_c6_jni LANGUAGES C CXX)
set(ESP32SIM_LIB "${CMAKE_CURRENT_SOURCE_DIR}/../../jniLibs/${ANDROID_ABI}/libesp32sim_wasm.so")
if(EXISTS "${ESP32SIM_LIB}")
    # ESP32sim's upstream Android .so has no DT_SONAME. Without this flag,
    # CMake links the JNI library against the absolute runner path, which is
    # then copied into DT_NEEDED and cannot be resolved by Android's linker.
    # Force a normal soname lookup so the APK's sibling lib directory is used.
    add_library(esp32sim_wasm SHARED IMPORTED)
    set_target_properties(esp32sim_wasm PROPERTIES
        IMPORTED_LOCATION "${ESP32SIM_LIB}"
        IMPORTED_NO_SONAME TRUE
    )
    add_library(ghosttap_c6_jni SHARED ../c6_sim_jni.cpp)
    target_compile_features(ghosttap_c6_jni PRIVATE cxx_std_17)
    find_library(log-lib log)
    target_link_libraries(ghosttap_c6_jni PRIVATE esp32sim_wasm ${log-lib})
else()
    message(STATUS "ESP32sim Android runtime not staged; native C6 target is skipped for host-only JVM tests")
endif()

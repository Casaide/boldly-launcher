# The same bridge as the app (src/main/cpp), built for this computer, so the
# check runs codes through zxing-cpp on a desktop JVM.
cmake_minimum_required(VERSION 3.22)
project(BoldlyCodesHost CXX)
find_package(JNI REQUIRED)
add_subdirectory(${CMAKE_CURRENT_SOURCE_DIR}/../../app/src/main/cpp app)
target_include_directories(boldlycodes PRIVATE ${JNI_INCLUDE_DIRS})

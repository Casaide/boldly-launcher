# Boldly's code reader and drawer: zxing-cpp (Apache-2.0) from its official
# source at one pinned commit, checked by hash, with only its reader and its
# built-in writer (no zint, nothing else fetched), and Boldly's own small JNI
# file. No camera library: Boldly hands it camera frames itself.
cmake_minimum_required(VERSION 3.22)
project(BoldlyCodes CXX)

set(CMAKE_CXX_VISIBILITY_PRESET hidden)
set(CMAKE_VISIBILITY_INLINES_HIDDEN ON)

include(FetchContent)
FetchContent_Declare(zxing
    URL https://codeload.github.com/zxing-cpp/zxing-cpp/tar.gz/16f1d281f280700abb73ea14b16f6af197a98a09
    URL_HASH SHA256=e7c5c123dcc17c62629f800e179a9c67c650ce08a2d593aa5d04bffe109f3f7a
    DOWNLOAD_EXTRACT_TIMESTAMP TRUE
    SOURCE_SUBDIR core)
# v3.2.2. To update: the new commit and the tarball's sha256, both here.
set(ZXING_READERS ON CACHE BOOL "" FORCE)
set(ZXING_WRITERS OLD CACHE STRING "" FORCE)
set(ZXING_USE_BUNDLED_ZINT OFF CACHE BOOL "" FORCE)
set(ZXING_EXAMPLES OFF CACHE BOOL "" FORCE)
set(ZXING_C_API OFF CACHE BOOL "" FORCE)
set(ZXING_UNIT_TESTS OFF CACHE BOOL "" FORCE)
set(ZXING_BLACKBOX_TESTS OFF CACHE BOOL "" FORCE)
set(BUILD_SHARED_LIBS OFF CACHE BOOL "" FORCE)
FetchContent_MakeAvailable(zxing)

add_library(boldlycodes SHARED codes.cpp)
target_compile_options(boldlycodes PRIVATE -Wno-deprecated-declarations)
# Only the JNI entry points are visible, so the linker drops what nothing calls.
target_link_options(boldlycodes PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--exclude-libs,ALL" "-Wl,--gc-sections")
target_link_libraries(boldlycodes PRIVATE ZXing::ZXing)

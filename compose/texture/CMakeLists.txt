cmake_minimum_required(VERSION 3.22)
project(dnd_basis LANGUAGES C CXX)

add_library(dnd_basis SHARED DndBasis.cpp AndroidBasis.cpp
    basis/basisu_transcoder.cpp zstd/zstddeclib.c)
target_compile_features(dnd_basis PRIVATE cxx_std_17)
target_compile_definitions(dnd_basis PRIVATE BASISD_SUPPORT_KTX2_ZSTD=1 NDEBUG)
target_compile_options(dnd_basis PRIVATE -O2 -fvisibility=hidden)
target_link_options(dnd_basis PRIVATE "-Wl,-z,max-page-size=16384")

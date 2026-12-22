# Builds libfonebrew_text.so: Tesseract 5 (LSTM engine only) + Leptonica + the JNI shim, all from source.
#
# Neither library's own CMake is used. Both go looking for image formats, curl, archives and OpenMP on
# the build machine, and what they find would change what ships. Here every switch is written down: no
# image codecs (the app hands over pixels), no curl, no archive support, no legacy engine, no viewer.
# There is no network code in this library.
cmake_minimum_required(VERSION 3.22.1)
project(fonebrew_text LANGUAGES C CXX)

set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_POSITION_INDEPENDENT_CODE ON)

# The debug variant defaults to -O0, which makes a page take a minute.
add_compile_options(-O3 -fvisibility=hidden -ffunction-sections -fdata-sections)

# The same commit must give the same bytes wherever it is built (docs/reproducible-builds.md): no path
# of the build machine in the library, and no id made from one.
add_compile_options(-ffile-prefix-map=${CMAKE_SOURCE_DIR}=src -ffile-prefix-map=${CMAKE_BINARY_DIR}=build
    -ffile-prefix-map=${CMAKE_ANDROID_NDK}=ndk)
add_link_options(-Wl,--build-id=none)

set(LEPT ${CMAKE_CURRENT_SOURCE_DIR}/leptonica/src)
file(GLOB LEPT_SRC CONFIGURE_DEPENDS ${LEPT}/*.c)
add_library(lept STATIC ${LEPT_SRC})
# HAVE_CONFIG_H with an empty config_auto.h (config/): every optional codec stays off.
target_include_directories(lept PUBLIC ${LEPT} config)
target_compile_definitions(lept PRIVATE HAVE_CONFIG_H)
target_compile_options(lept PRIVATE -w)

set(TESS ${CMAKE_CURRENT_SOURCE_DIR}/tesseract)
set(GENERIC_MAJOR_VERSION 5)
set(GENERIC_MINOR_VERSION 5)
set(GENERIC_MICRO_VERSION 0)
set(PACKAGE_VERSION 5.5.0)
configure_file(${TESS}/include/tesseract/version.h.in ${CMAKE_CURRENT_BINARY_DIR}/gen/tesseract/version.h @ONLY)

foreach(d ccmain ccstruct ccutil classify cutil dict lstm textord viewer wordrec)
    file(GLOB part CONFIGURE_DEPENDS ${TESS}/src/${d}/*.cpp)
    list(APPEND TESS_SRC ${part})
endforeach()
# What Tesseract's own build leaves out when the pre-2018 engine is disabled.
foreach(f
    ccmain/adaptions ccmain/docqual ccmain/equationdetect ccmain/fixspace ccmain/fixxht ccmain/osdetect
    ccmain/par_control ccmain/recogtraining ccmain/superscript ccmain/tessbox ccmain/tfacepp
    ccstruct/fontinfo ccstruct/params_training_featdef
    ccutil/ambigs ccutil/bitvector ccutil/indexmapbidi
    classify/adaptive classify/adaptmatch classify/blobclass classify/cluster classify/clusttool
    classify/cutoffs classify/featdefs classify/float2int classify/fpoint classify/intfeaturespace
    classify/intfx classify/intmatcher classify/intproto classify/kdtree classify/mf classify/mfoutline
    classify/mfx classify/normfeat classify/normmatch classify/ocrfeatures classify/outfeat
    classify/picofeat classify/protos classify/shapeclassifier classify/shapetable
    classify/tessclassifier classify/trainingsample
    dict/permdawg dict/hyphen
    wordrec/associate wordrec/chop wordrec/chopper wordrec/drawfx wordrec/findseam wordrec/gradechop
    wordrec/language_model wordrec/lm_consistency wordrec/lm_pain_points wordrec/lm_state
    wordrec/outlines wordrec/params_model wordrec/pieces wordrec/plotedges wordrec/render
    wordrec/segsearch wordrec/wordclass)
    list(REMOVE_ITEM TESS_SRC ${TESS}/src/${f}.cpp)
endforeach()
list(APPEND TESS_SRC ${TESS}/src/api/baseapi.cpp
    ${TESS}/src/arch/dotproduct.cpp ${TESS}/src/arch/simddetect.cpp ${TESS}/src/arch/intsimdmatrix.cpp)

add_library(tess STATIC ${TESS_SRC})
target_compile_definitions(tess PRIVATE GRAPHICS_DISABLED DISABLED_LEGACY_ENGINE FAST_FLOAT)
set_source_files_properties(${TESS}/src/arch/dotproduct.cpp PROPERTIES COMPILE_OPTIONS "-ffast-math")
if(CMAKE_SYSTEM_PROCESSOR MATCHES "aarch64|arm64")
    # 64-bit ARM always has NEON, so nothing has to ask the CPU.
    target_sources(tess PRIVATE ${TESS}/src/arch/dotproductneon.cpp ${TESS}/src/arch/intsimdmatrixneon.cpp)
    target_compile_definitions(tess PRIVATE HAVE_NEON)
elseif(CMAKE_SYSTEM_PROCESSOR MATCHES "x86_64")
    # Only the CI emulator is x86_64; Android guarantees SSE4.2 there.
    target_sources(tess PRIVATE ${TESS}/src/arch/dotproductsse.cpp ${TESS}/src/arch/intsimdmatrixsse.cpp)
    target_compile_definitions(tess PRIVATE HAVE_SSE4_1)
    target_compile_options(tess PRIVATE -msse4.1)
endif()
target_include_directories(tess
    PUBLIC ${TESS}/include ${CMAKE_CURRENT_BINARY_DIR}/gen
    PRIVATE ${TESS}/src ${TESS}/src/api ${TESS}/src/arch ${TESS}/src/ccmain ${TESS}/src/ccstruct ${TESS}/src/ccutil
        ${TESS}/src/classify ${TESS}/src/cutil ${TESS}/src/dict ${TESS}/src/lstm ${TESS}/src/textord
        ${TESS}/src/viewer ${TESS}/src/wordrec)
target_compile_options(tess PRIVATE -w)
target_link_libraries(tess PUBLIC lept)

add_library(fonebrew_text SHARED text_jni.cpp)
target_link_libraries(fonebrew_text PRIVATE tess)
target_link_options(fonebrew_text PRIVATE -Wl,--gc-sections -Wl,-z,max-page-size=16384)
if(ANDROID)
    target_link_libraries(fonebrew_text PRIVATE log)
endif()

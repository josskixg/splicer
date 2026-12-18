cmake_minimum_required(VERSION 3.22.1)
project(splicer LANGUAGES CXX)

set(CMAKE_CXX_STANDARD 20)
set(CMAKE_CXX_STANDARD_REQUIRED ON)
set(CMAKE_CXX_EXTENSIONS OFF)

set(SPLICER_COMMON_SOURCES
    common/hex_json.cpp
    system/proc_maps.cpp
    splice/aob_scanner.cpp
    splice/splice_engine.cpp
    agent/hook_bus.cpp
    overlay/overlay_protocol.cpp
    daemon/ipc_protocol.cpp
    daemon/zygote_watcher.cpp
    mcp/mcp_protocol.cpp
    mcp/mcp_tools_extended.cpp
    mcp/mcp_tools_elf.cpp
    elf/elf_header.cpp
    elf/elf_scanner.cpp
    elf/hex_inspector.cpp
)

add_library(splicer SHARED
    ${SPLICER_COMMON_SOURCES}
    common/xz_bcj.cpp
    common/xz_lzma2.cpp
    common/xz_unpack.cpp
    mcp/mcp_loopback_server.cpp
    jni_bridge.cpp
)

target_include_directories(splicer PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
target_compile_options(splicer PRIVATE -Wall -Wextra -fno-exceptions -fno-rtti -fvisibility=hidden -fvisibility-inlines-hidden -ffunction-sections -fdata-sections)
target_link_options(splicer PRIVATE "-Wl,-z,max-page-size=16384" "-Wl,--gc-sections")

find_library(log-lib log)
find_library(android-lib android)
target_link_libraries(splicer PRIVATE ${log-lib} ${android-lib})

option(SPLICER_BUILD_DAEMON "Build standalone splicerd binary" OFF)
if(SPLICER_BUILD_DAEMON)
    add_executable(splicerd
        ${SPLICER_COMMON_SOURCES}
        daemon/splicerd_main.cpp
    )

    target_include_directories(splicerd PRIVATE ${CMAKE_CURRENT_SOURCE_DIR})
    target_compile_options(splicerd PRIVATE -Wall -Wextra -fno-exceptions -fno-rtti -fPIE)
    target_link_options(splicerd PRIVATE -pie "-Wl,-z,max-page-size=16384")
    target_link_libraries(splicerd PRIVATE ${log-lib})
    set_target_properties(splicerd PROPERTIES
        PREFIX "lib"
        SUFFIX ".so"
        OUTPUT_NAME "splicerd"
        RUNTIME_OUTPUT_DIRECTORY "${CMAKE_LIBRARY_OUTPUT_DIRECTORY}"
    )
endif()

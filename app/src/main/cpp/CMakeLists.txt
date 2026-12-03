cmake_minimum_required(VERSION 3.22.1)

project("ondevice_llama" LANGUAGES C CXX)

set(CMAKE_C_STANDARD 11)
set(CMAKE_C_STANDARD_REQUIRED true)
set(CMAKE_CXX_STANDARD 17)
set(CMAKE_CXX_STANDARD_REQUIRED true)

# llama.cpp is a git submodule pinned to a release tag (see .gitmodules).
# Mirrors upstream's examples/llama.android setup: one CPU backend library per Arm feature level,
# picked at runtime by llama_bridge.cpp, plus KleidiAI's runtime-dispatched Arm kernels.
set(GGML_SYSTEM_ARCH "ARM")
set(GGML_CPU_KLEIDIAI ON)
set(GGML_OPENMP ON)

# Photos for GGUF models: the mtmd (multimodal) library, images only (video needs an ffmpeg binary).
set(LLAMA_BUILD_MTMD ON CACHE BOOL "" FORCE)
set(MTMD_VIDEO OFF CACHE BOOL "" FORCE)

# GPU backends, loaded at runtime only when the owner picks GPU acceleration in Settings (llama_bridge.cpp); with them
# off or missing the app runs on the CPU as before. OpenCL: Qualcomm-tuned Adreno kernels (about 2x faster prompt reading
# on a Snapdragon). The phone's own libOpenCL.so is used at run time (declared in the manifest); to link against it
# a stub with the same symbol names is generated here and is not packaged.
set(GGML_OPENCL ON)
set(OPENCL_STUB_DIR ${CMAKE_BINARY_DIR}/opencl-stub)
file(MAKE_DIRECTORY ${OPENCL_STUB_DIR})
file(STRINGS ${CMAKE_CURRENT_LIST_DIR}/opencl/libOpenCL.symbols OPENCL_SYMBOLS)
set(OPENCL_STUB_C "")
foreach (SYM ${OPENCL_SYMBOLS})
    string(APPEND OPENCL_STUB_C "void ${SYM}(void) {}\n")
endforeach()
file(WRITE ${OPENCL_STUB_DIR}/stub.c "${OPENCL_STUB_C}")
set(OPENCL_STUB_TARGET "")
if (CMAKE_C_COMPILER_TARGET)
    set(OPENCL_STUB_TARGET --target=${CMAKE_C_COMPILER_TARGET})
endif()
execute_process(COMMAND ${CMAKE_C_COMPILER} ${OPENCL_STUB_TARGET} -shared -nostdlib -Wl,-soname,libOpenCL.so
                        -o ${OPENCL_STUB_DIR}/libOpenCL.so ${OPENCL_STUB_DIR}/stub.c
                RESULT_VARIABLE OPENCL_STUB_RESULT ERROR_VARIABLE OPENCL_STUB_ERROR)
if (NOT OPENCL_STUB_RESULT EQUAL 0)
    message(FATAL_ERROR "Could not build the OpenCL link stub: ${OPENCL_STUB_ERROR}")
endif()
set(OpenCL_INCLUDE_DIR ${CMAKE_CURRENT_LIST_DIR}/opencl CACHE PATH "" FORCE)
set(OpenCL_LIBRARY ${OPENCL_STUB_DIR}/libOpenCL.so CACHE FILEPATH "" FORCE)
set(GGML_OPENCL_TARGET_VERSION 300 CACHE STRING "" FORCE)

# Vulkan: an experimental GPU choice for phones without Qualcomm's OpenCL (loaded only when picked in Settings).
# Its shaders are compiled by a small program that runs on the build computer, so a host C++ compiler is needed besides
# the NDK's glslc. On Windows that means building from a Visual Studio environment (tools/gradle-vulkan.bat). Without
# one the app is still built, just without Vulkan.
set(VULKAN_HEADERS_DIR ${CMAKE_CURRENT_LIST_DIR}/Vulkan-Headers/include)
set(SPIRV_HEADERS_DIR ${CMAKE_CURRENT_LIST_DIR}/SPIRV-Headers/include)
if (CMAKE_HOST_WIN32)
    find_program(MOCHU_HOST_CXX NAMES cl NO_CMAKE_FIND_ROOT_PATH)
    if (NOT DEFINED ENV{INCLUDE})
        set(MOCHU_HOST_CXX MOCHU_HOST_CXX-NOTFOUND)
    endif()
else()
    find_program(MOCHU_HOST_CXX NAMES g++ clang++ NO_CMAKE_FIND_ROOT_PATH)
endif()
find_program(MOCHU_GLSLC NAMES glslc PATHS ${ANDROID_NDK}/shader-tools/${ANDROID_HOST_TAG} NO_DEFAULT_PATH NO_CMAKE_FIND_ROOT_PATH)
if (MOCHU_HOST_CXX AND MOCHU_GLSLC AND EXISTS ${VULKAN_HEADERS_DIR}/vulkan/vulkan.hpp AND EXISTS ${SPIRV_HEADERS_DIR}/spirv)
    set(GGML_VULKAN ON)
    set(Vulkan_INCLUDE_DIR ${VULKAN_HEADERS_DIR} CACHE PATH "" FORCE)
    set(Vulkan_GLSLC_EXECUTABLE ${MOCHU_GLSLC} CACHE FILEPATH "" FORCE)
    # llama.cpp asks for SPIR-V headers as a CMake package; the submodule only needs this much of one.
    set(SPIRV_CONFIG_DIR ${CMAKE_BINARY_DIR}/spirv-headers-config)
    file(WRITE ${SPIRV_CONFIG_DIR}/SPIRV-HeadersConfig.cmake
         "if (NOT TARGET SPIRV-Headers::SPIRV-Headers)\n  add_library(SPIRV-Headers::SPIRV-Headers INTERFACE IMPORTED)\n  set_target_properties(SPIRV-Headers::SPIRV-Headers PROPERTIES INTERFACE_INCLUDE_DIRECTORIES \"${SPIRV_HEADERS_DIR}\")\nendif()\n")
    set(SPIRV-Headers_DIR ${SPIRV_CONFIG_DIR} CACHE PATH "" FORCE)
    set(CMAKE_FIND_ROOT_PATH_MODE_PACKAGE BOTH)
else()
    set(GGML_VULKAN OFF)
    message(WARNING "Building without Vulkan: no host C++ compiler, glslc or header submodules (see .ai/PROJECT.md)")
endif()

set(LLAMA_SRC ${CMAKE_CURRENT_LIST_DIR}/llama.cpp)
# Bonsai (Prism ternary) GGUF files use a tensor type, PTQ1_0 (id 143), that upstream llama.cpp does not have.
# patches/ptq1_0.patch adds it (type, decoder and an ARM NEON dot product) to the submodule's working tree.
# It is applied here, once, and skipped when already applied; the submodule commit itself stays upstream's.
find_package(Git REQUIRED)
set(PTQ_PATCH ${CMAKE_CURRENT_LIST_DIR}/patches/ptq1_0.patch)
execute_process(COMMAND ${GIT_EXECUTABLE} -C ${LLAMA_SRC} apply --check --reverse --ignore-whitespace ${PTQ_PATCH}
                RESULT_VARIABLE PTQ_APPLIED OUTPUT_QUIET ERROR_QUIET)
if (NOT PTQ_APPLIED EQUAL 0)
    execute_process(COMMAND ${GIT_EXECUTABLE} -C ${LLAMA_SRC} apply --ignore-whitespace ${PTQ_PATCH}
                    RESULT_VARIABLE PTQ_RESULT ERROR_VARIABLE PTQ_ERROR)
    if (NOT PTQ_RESULT EQUAL 0)
        message(FATAL_ERROR "patches/ptq1_0.patch no longer applies to llama.cpp; update it for the new version (${PTQ_ERROR})")
    endif()
endif()
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${PTQ_PATCH})

# A MoE model bigger than RAM (such as Ornith 35B-A3B on a phone) is read from storage through mmap, one blocking page fault
# per missing piece. patches/moe_prefetch.patch asks the kernel for all chosen experts at once (env LLAMA_MOE_PREFETCH,
# set by llama_bridge.cpp for models over 60% of RAM). Applied the same way as the patch above.
set(MOE_PATCH ${CMAKE_CURRENT_LIST_DIR}/patches/moe_prefetch.patch)
execute_process(COMMAND ${GIT_EXECUTABLE} -C ${LLAMA_SRC} apply --check --reverse --ignore-whitespace ${MOE_PATCH}
                RESULT_VARIABLE MOE_APPLIED OUTPUT_QUIET ERROR_QUIET)
if (NOT MOE_APPLIED EQUAL 0)
    execute_process(COMMAND ${GIT_EXECUTABLE} -C ${LLAMA_SRC} apply --ignore-whitespace ${MOE_PATCH}
                    RESULT_VARIABLE MOE_RESULT ERROR_VARIABLE MOE_ERROR)
    if (NOT MOE_RESULT EQUAL 0)
        message(FATAL_ERROR "patches/moe_prefetch.patch no longer applies to llama.cpp; update it for the new version (${MOE_ERROR})")
    endif()
endif()
set_property(DIRECTORY APPEND PROPERTY CMAKE_CONFIGURE_DEPENDS ${MOE_PATCH})

add_subdirectory(${LLAMA_SRC} build-llama)

# Combine devices: llama.cpp's RPC client aborts the whole app when a device drops out. Build it
# from a copy where a lost connection is only flagged (ggml_backend_rpc_lost), so Mochu can end the
# reply and reload the model instead. The submodule itself stays untouched.
if (TARGET ggml-rpc)
    set(RPC_DIR ${LLAMA_SRC}/ggml/src/ggml-rpc)
    file(READ ${RPC_DIR}/ggml-rpc.cpp RPC_SRC)
    set(RPC_PATCHES 0)
    # A function, not a macro: macro arguments get their escapes re-read, which breaks the quotes.
    function(rpc_patch FROM TO)
        string(FIND "${RPC_SRC}" "${FROM}" RPC_AT)
        if (RPC_AT EQUAL -1)
            message(FATAL_ERROR "ggml-rpc.cpp changed upstream; update the Mochu patch for: ${FROM}")
        endif()
        string(REPLACE "${FROM}" "${TO}" RPC_OUT "${RPC_SRC}")
        set(RPC_SRC "${RPC_OUT}" PARENT_SCOPE)
    endfunction()
    rpc_patch("#define RPC_STATUS_ASSERT(x) if (!(x)) GGML_ABORT(\"Remote RPC server crashed or returned malformed response\")"
              "static std::atomic<bool> g_rpc_lost{false};\nstatic void rpc_connection_lost() { if (!g_rpc_lost.exchange(true)) GGML_LOG_ERROR(\"RPC connection lost\\n\"); }\n#define RPC_STATUS_ASSERT(x) if (!(x)) rpc_connection_lost()")
    # Upstream now returns false on these (the caller then gets no backend); keep the old Mochu
    # behavior: flag the loss and still start the dispatcher, so requests finish at once.
    rpc_patch("return false;\n    }\n    if (!negotiate_hello"
              "rpc_connection_lost(); sock = nullptr; running = true; thread = std::thread(rpc_dispatcher_trampoline, this); return true;\n    }\n    if (!negotiate_hello")
    rpc_patch("return false;\n    }\n    LOG_DBG(\"[%s] connected to"
              "rpc_connection_lost(); sock = nullptr; running = true; thread = std::thread(rpc_dispatcher_trampoline, this); return true;\n    }\n    LOG_DBG(\"[%s] connected to")
    # After a loss, requests finish at once (outputs left zeroed) instead of touching a dead socket.
    rpc_patch("if (msg_ptr->cmd != RPC_CMD_NONE) {"
              "if (msg_ptr->cmd != RPC_CMD_NONE && sock && !g_rpc_lost) {")
    string(APPEND RPC_SRC "\nextern \"C\" GGML_BACKEND_API bool ggml_backend_rpc_lost(void) { return g_rpc_lost.load(); }\nextern \"C\" GGML_BACKEND_API void ggml_backend_rpc_clear_lost(void) { g_rpc_lost = false; }\n")
    set(RPC_PATCHED ${CMAKE_CURRENT_BINARY_DIR}/ggml-rpc-mochu.cpp)
    file(WRITE ${RPC_PATCHED}.tmp "${RPC_SRC}")
    configure_file(${RPC_PATCHED}.tmp ${RPC_PATCHED} COPYONLY)
    # Swap only ggml-rpc.cpp and keep upstream's other sources (transport.cpp, log.cpp, ...), so new
    # files added upstream are built without changes here.
    get_property(RPC_SOURCES TARGET ggml-rpc PROPERTY SOURCES)
    list(FILTER RPC_SOURCES EXCLUDE REGEX "(^|/)ggml-rpc\\.cpp$")
    list(TRANSFORM RPC_SOURCES PREPEND ${RPC_DIR}/ REGEX "^[^/]+\\.(c|cpp)$")
    set_property(TARGET ggml-rpc PROPERTY SOURCES ${RPC_PATCHED} ${RPC_SOURCES})
    target_include_directories(ggml-rpc PRIVATE ${RPC_DIR})
endif()

add_library(${CMAKE_PROJECT_NAME} SHARED llama_bridge.cpp)

target_include_directories(${CMAKE_PROJECT_NAME} PRIVATE
        ${LLAMA_SRC}/common
        ${LLAMA_SRC}/tools/mtmd
        ${LLAMA_SRC}/include
        ${LLAMA_SRC}/ggml/include)

target_link_libraries(${CMAKE_PROJECT_NAME}
        llama
        llama-common
        mtmd
        android
        log
        dl)

# Inkling 2 uses a few small F32 tensors in ways other than a matmul weight (padded, or the second operand
# of a matmul), but upstream registers them as MUL_MAT weights. On ARM the KleidiAI repack buffer then takes
# them and cannot run those ops, so loading aborts in the scheduler. Register them as SCALE (a plain
# elementwise op) so only buffers that can run ordinary ops are considered. Built from a copy, like the RPC fix.
if (TARGET llama)
    file(READ ${LLAMA_SRC}/src/llama-arch.cpp ARCH_SRC)
    set(ARCH_NEW "${ARCH_SRC}")
    foreach (ARCH_FROM
            "{LLM_TENSOR_ATTN_REL_BIAS,              {LLM_TENSOR_LAYER_REPEATING, GGML_OP_MUL_MAT}}"
            "{LLM_TENSOR_ATTN_RES_QUERY,             {LLM_TENSOR_LAYER_REPEATING, GGML_OP_MUL_MAT}}"
            "{LLM_TENSOR_FFN_RES_QUERY,              {LLM_TENSOR_LAYER_REPEATING, GGML_OP_MUL_MAT}}"
            "{LLM_TENSOR_LOOP_MSG_QUERY,             {LLM_TENSOR_LAYER_REPEATING, GGML_OP_MUL_MAT}}"
            "{LLM_TENSOR_OUTPUT_RES_QUERY,           {LLM_TENSOR_LAYER_OUTPUT,    GGML_OP_MUL_MAT}}")
        string(REPLACE "GGML_OP_MUL_MAT}}" "GGML_OP_SCALE}}" ARCH_TO "${ARCH_FROM}")
        string(REPLACE "${ARCH_FROM}" "${ARCH_TO}" ARCH_NEW "${ARCH_NEW}")
    endforeach()
    if (ARCH_NEW STREQUAL ARCH_SRC)
        message(WARNING "llama-arch.cpp changed upstream; the Mochu Inkling 2 tensor patch no longer applies (check that Inkling 2 still loads)")
    else()
        set(ARCH_PATCHED ${CMAKE_CURRENT_BINARY_DIR}/llama-arch-mochu.cpp)
        file(WRITE ${ARCH_PATCHED}.tmp "${ARCH_NEW}")
        configure_file(${ARCH_PATCHED}.tmp ${ARCH_PATCHED} COPYONLY)
        get_property(LLAMA_SOURCES TARGET llama PROPERTY SOURCES)
        list(FILTER LLAMA_SOURCES EXCLUDE REGEX "(^|/)llama-arch\.cpp$")
        list(TRANSFORM LLAMA_SOURCES PREPEND ${LLAMA_SRC}/src/ REGEX "^[^/]+\.(c|cpp)$")
        set_property(TARGET llama PROPERTY SOURCES ${ARCH_PATCHED} ${LLAMA_SOURCES})
        target_include_directories(llama PRIVATE ${LLAMA_SRC}/src)
    endif()
endif()

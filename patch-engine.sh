#!/bin/sh
# Adds a cancel flag to the upscayl engine: the tile loop checks it so "Cancel" stops the GPU work within one tile.
# Also adds a GPU limit: below 100% the engine pauses after each tile.
# Usage: patch-engine.sh path/to/realesrgan.cpp
set -e
F="$1"
perl -0pi -e 's/(#include "realesrgan\.h"\n)/$1#include <atomic>\nstd::atomic<bool> g_scaler_cancel(false);\n/' "$F"
perl -0pi -e 's/(for \(int xi = 0; xi < xtiles; xi\+\+\)\s*\{\n)/$1            if (g_scaler_cancel.load()) { net.vulkan_device()->reclaim_blob_allocator(blob_vkallocator); net.vulkan_device()->reclaim_staging_allocator(staging_vkallocator); return -2; }\n/' "$F"
perl -0pi -e 's/(std::atomic<bool> g_scaler_cancel\(false\);\n)/#include <chrono>\n#include <thread>\n$1std::atomic<int> g_scaler_gpu(100);\n/' "$F"
perl -0pi -e 's/(for \(int xi = 0; xi < xtiles; xi\+\+\)\s*\{\n)/$1            const auto scaler_start = std::chrono::steady_clock::now();\n/' "$F"
perl -0pi -e 's/([ \t]*fprintf\(stderr, "%\.2f%%\\n")/            if (g_scaler_gpu < 100) {\n                if (xtiles <= 1) { cmd.submit_and_wait(); cmd.reset(); }  \/\/ finish this tile before pausing\n                std::this_thread::sleep_for((std::chrono::steady_clock::now() - scaler_start) * (100 - g_scaler_gpu.load()) \/ g_scaler_gpu.load());\n            }\n$1/' "$F"
[ "$(grep -c g_scaler_gpu "$F")" = "3" ] && grep -q "scaler_start = " "$F" || { echo "GPU limit patch did not apply" >&2; exit 1; }
[ "$(grep -c g_scaler_cancel "$F")" = "2" ] || { echo "engine patch did not apply" >&2; exit 1; }

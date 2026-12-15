#!/bin/sh
# Adds a cancel flag to the upscayl engine: the tile loop checks it so "Cancel" stops the GPU work within one tile.
# Usage: patch-engine.sh path/to/realesrgan.cpp
set -e
F="$1"
perl -0pi -e 's/(#include "realesrgan\.h"\n)/$1#include <atomic>\nstd::atomic<bool> g_scaler_cancel(false);\n/' "$F"
perl -0pi -e 's/(for \(int xi = 0; xi < xtiles; xi\+\+\)\s*\{\n)/$1            if (g_scaler_cancel.load()) { net.vulkan_device()->reclaim_blob_allocator(blob_vkallocator); net.vulkan_device()->reclaim_staging_allocator(staging_vkallocator); return -2; }\n/' "$F"
[ "$(grep -c g_scaler_cancel "$F")" = "2" ] || { echo "engine patch did not apply" >&2; exit 1; }

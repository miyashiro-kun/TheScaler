# The Scaler (unofficial Android port based on Upscayl)
## Build the APK
1. Create a GitHub repository and upload the CONTENTS of this folder, including the hidden `.github` folder.
2. Open **Actions > Build APK** (the APK is also posted to the repo's **Releases** page) (it runs on push; or press **Run workflow**).
3. Download the `apk` artifact, unzip it and install the APK.

Features: 7 Upscayl models, custom models (.param+.bin, name like `x2` or `2x` for non-4x), output scale 1-4x, PNG/JPG/WEBP + quality, tile size, TTA, batch, before/after slider. Needs Android 10+, arm64, Vulkan GPU. Inputs over 1 MP are shrunk. Transparency is not kept.

Engine (upscayl-ncnn) and models (Upscayl) are fetched during the build. AGPL-3.0. Uses Real-ESRGAN and ncnn.

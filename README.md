# The Scaler (unofficial Android port based on Upscayl)
Features: 7 Upscayl models, custom models (.param+.bin, name like `x2` or `2x` for non-4x), output scale 1-4x, PNG/JPG/WEBP + quality, tile size, TTA, batch, before/after slider. Needs Android 10+, arm64, Vulkan GPU. Inputs over 1 MP are shrunk. Transparency is not kept.

Engine (upscayl-ncnn) and models (Upscayl) are fetched during the build. AGPL-3.0. Uses Real-ESRGAN and ncnn.

## Signing (read once)
Android only lets a new APK replace an installed one when both are signed with the **same key**. Without a fixed key every CI build gets a different one, which causes "package appears to be invalid" / "App not installed" and extra security warnings.

One-time setup:
1. Create a key on any computer (or Termux): `keytool -genkeypair -v -keystore thescaler.jks -alias thescaler -keyalg RSA -keysize 2048 -validity 10000`
2. Encode it: `base64 -w0 thescaler.jks` (macOS: `base64 -i thescaler.jks`)
3. GitHub repo > Settings > Secrets and variables > Actions > New repository secret, add: `KEYSTORE_BASE64` (output of step 2), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (`thescaler`), `KEY_PASSWORD`.
4. Keep `thescaler.jks` and its passwords somewhere safe. If you lose them you can never update installed copies.

The workflow then builds a release APK signed with v1+v2+v3 and checks it with `apksigner`. Without the secrets it still builds, using a temporary key (warning shown in the log).
Uninstall any older build once before installing the first correctly signed one.

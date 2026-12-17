// JNI bridge to Upscayl's engine (upscayl-ncnn, realesrgan.cpp)
//
// The engine is created once (create), reused for as many images as needed (run) and freed with destroy.
// run() reads the input straight from an ARGB_8888 Bitmap and writes the result straight into another one,
// so no intermediate Java int arrays are needed.
#include <jni.h>
#include <android/bitmap.h>
#include <vector>
#include <atomic>
#include <algorithm>
#include <cmath>
#include <cstdint>
#include "realesrgan.h"

// Defined in the (patched) engine; the tile loop stops when this is true.
extern std::atomic<bool> g_scaler_cancel;

struct Eng {
    RealESRGAN* engine;
    int scale;
};

extern "C" JNIEXPORT void JNICALL
Java_com_ian_thescaler_Native_setCancel(JNIEnv*, jobject, jboolean v) { g_scaler_cancel = (v == JNI_TRUE); }

/** Returns an engine handle, or 0 when there is no Vulkan GPU or the model cannot be loaded. */
extern "C" JNIEXPORT jlong JNICALL
Java_com_ian_thescaler_Native_create(JNIEnv* env, jobject, jstring param, jstring bin, jint scale, jint tile, jboolean tta) {
    if (ncnn::get_gpu_count() == 0) return 0;
    const char* p = env->GetStringUTFChars(param, nullptr);
    const char* b = env->GetStringUTFChars(bin, nullptr);
    RealESRGAN* e = new RealESRGAN(ncnn::get_default_gpu_index(), tta == JNI_TRUE);
    e->scale = scale;
    e->prepadding = 10;
    e->tilesize = tile;
    int status = e->load(p, b);
    env->ReleaseStringUTFChars(param, p);
    env->ReleaseStringUTFChars(bin, b);
    if (status != 0) { delete e; return 0; }
    return reinterpret_cast<jlong>(new Eng{e, scale});
}

extern "C" JNIEXPORT void JNICALL
Java_com_ian_thescaler_Native_destroy(JNIEnv*, jobject, jlong handle) {
    Eng* g = reinterpret_cast<Eng*>(handle);
    if (!g) return;
    delete g->engine;
    delete g;
}


/**
 * Transparent pixels are stored as black in a premultiplied bitmap. Fed to the network as-is they would darken the
 * edges of the visible part. This spreads the colour of the nearest visible pixels outwards for a few pixels.
 */
static void bleedColors(std::vector<unsigned char>& rgb, std::vector<unsigned char>& known, int w, int h, int passes) {
    std::vector<size_t> add;
    for (int p = 0; p < passes; p++) {
        add.clear();
        for (int y = 0; y < h; y++) {
            for (int x = 0; x < w; x++) {
                const size_t i = (size_t)y * w + x;
                if (known[i]) continue;
                int cnt = 0, sum[3] = {0, 0, 0};
                const int nx[4] = {x - 1, x + 1, x, x};
                const int ny[4] = {y, y, y - 1, y + 1};
                for (int k = 0; k < 4; k++) {
                    if (nx[k] < 0 || ny[k] < 0 || nx[k] >= w || ny[k] >= h) continue;
                    const size_t j = (size_t)ny[k] * w + nx[k];
                    if (!known[j]) continue;
                    cnt++;
                    for (int c = 0; c < 3; c++) sum[c] += rgb[j * 3 + c];
                }
                if (cnt) {
                    for (int c = 0; c < 3; c++) rgb[i * 3 + c] = (unsigned char)(sum[c] / cnt);
                    add.push_back(i);
                }
            }
        }
        if (add.empty()) break;
        for (size_t i : add) known[i] = 1;   // only now: every pixel of this pass read the previous state
    }
}

/** true when any pixel of an ARGB_8888 bitmap is not fully opaque. */
extern "C" JNIEXPORT jboolean JNICALL
Java_com_ian_thescaler_Native_hasTransparency(JNIEnv* env, jobject, jobject bmp) {
    AndroidBitmapInfo bi;
    if (AndroidBitmap_getInfo(env, bmp, &bi) != 0 || bi.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return JNI_FALSE;
    void* px = nullptr;
    if (AndroidBitmap_lockPixels(env, bmp, &px) != 0 || !px) return JNI_FALSE;
    bool found = false;
    for (uint32_t y = 0; y < bi.height && !found; y++) {
        const unsigned char* row = (const unsigned char*)px + (size_t)y * bi.stride;
        for (uint32_t x = 0; x < bi.width; x++) if (row[x * 4 + 3] != 255) { found = true; break; }
    }
    AndroidBitmap_unlockPixels(env, bmp);
    return found ? JNI_TRUE : JNI_FALSE;
}

struct Taps { int idx[4]; float wt[4]; };

/** Catmull-Rom taps for resampling [sn] samples to [on] samples. */
static std::vector<Taps> buildTaps(int on, int sn) {
    std::vector<Taps> t(on);
    const double scale = (double)sn / on;
    for (int i = 0; i < on; i++) {
        const double f = (i + 0.5) * scale - 0.5;
        const int i0 = (int)std::floor(f);
        const float d = (float)(f - i0);
        const float d2 = d * d, d3 = d2 * d;
        t[i].wt[0] = -0.5f * d3 + d2 - 0.5f * d;
        t[i].wt[1] = 1.5f * d3 - 2.5f * d2 + 1.0f;
        t[i].wt[2] = -1.5f * d3 + 2.0f * d2 + 0.5f * d;
        t[i].wt[3] = 0.5f * d3 - 0.5f * d2;
        for (int k = 0; k < 4; k++) t[i].idx[k] = std::min(std::max(i0 - 1 + k, 0), sn - 1);
    }
    return t;
}

/**
 * Gives the upscaled [out] (opaque RGB from the network) the alpha of the original [src], enlarged smoothly
 * (bicubic) to the size of [out]. Colours are premultiplied again, as Android bitmaps expect.
 */
extern "C" JNIEXPORT jint JNICALL
Java_com_ian_thescaler_Native_applyAlpha(JNIEnv* env, jobject, jobject out, jobject src) {
    AndroidBitmapInfo oi, si;
    if (AndroidBitmap_getInfo(env, out, &oi) != 0 || AndroidBitmap_getInfo(env, src, &si) != 0) return -1;
    if (oi.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || si.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return -1;
    const int ow = (int)oi.width, oh = (int)oi.height, sw = (int)si.width, sh = (int)si.height;

    std::vector<unsigned char> a((size_t)sw * sh);       // alpha plane of the source
    {
        void* px = nullptr;
        if (AndroidBitmap_lockPixels(env, src, &px) != 0 || !px) return -1;
        for (int y = 0; y < sh; y++) {
            const unsigned char* row = (const unsigned char*)px + (size_t)y * si.stride;
            for (int x = 0; x < sw; x++) a[(size_t)y * sw + x] = row[x * 4 + 3];
        }
        AndroidBitmap_unlockPixels(env, src);
    }

    const std::vector<Taps> tx = buildTaps(ow, sw), ty = buildTaps(oh, sh);
    void* px = nullptr;
    if (AndroidBitmap_lockPixels(env, out, &px) != 0 || !px) return -1;
    for (int y = 0; y < oh; y++) {
        unsigned char* row = (unsigned char*)px + (size_t)y * oi.stride;
        const Taps& vy = ty[y];
        const unsigned char* r0 = &a[(size_t)vy.idx[0] * sw];
        const unsigned char* r1 = &a[(size_t)vy.idx[1] * sw];
        const unsigned char* r2 = &a[(size_t)vy.idx[2] * sw];
        const unsigned char* r3 = &a[(size_t)vy.idx[3] * sw];
        for (int x = 0; x < ow; x++) {
            const Taps& hx = tx[x];
            float acc = 0.f;
            for (int k = 0; k < 4; k++) {
                const int xi = hx.idx[k];
                acc += hx.wt[k] * (vy.wt[0] * r0[xi] + vy.wt[1] * r1[xi] + vy.wt[2] * r2[xi] + vy.wt[3] * r3[xi]);
            }
            int al = (int)(acc + 0.5f);
            al = std::min(std::max(al, 0), 255);
            for (int c = 0; c < 3; c++) row[x * 4 + c] = (unsigned char)((row[x * 4 + c] * al + 127) / 255);
            row[x * 4 + 3] = (unsigned char)al;
        }
    }
    AndroidBitmap_unlockPixels(env, out);
    return 0;
}

/** 0 = ok, -2 = cancelled, anything else = failure (usually out of GPU memory: retry with a smaller tile). */
extern "C" JNIEXPORT jint JNICALL
Java_com_ian_thescaler_Native_run(JNIEnv* env, jobject, jlong handle, jobject in, jobject out) {
    Eng* g = reinterpret_cast<Eng*>(handle);
    if (!g) return -1;
    AndroidBitmapInfo ii, oi;
    if (AndroidBitmap_getInfo(env, in, &ii) != 0 || AndroidBitmap_getInfo(env, out, &oi) != 0) return -1;
    if (ii.format != ANDROID_BITMAP_FORMAT_RGBA_8888 || oi.format != ANDROID_BITMAP_FORMAT_RGBA_8888) return -1;
    const int w = (int)ii.width, h = (int)ii.height, s = g->scale;
    if ((int)oi.width != w * s || (int)oi.height != h * s) return -1;

    std::vector<unsigned char> rgb((size_t)w * h * 3);
    std::vector<unsigned char> known;                                     // visible pixels, only filled when the image has transparency
    bool transparent = false;
    {
        void* px = nullptr;
        if (AndroidBitmap_lockPixels(env, in, &px) != 0 || !px) return -1;
        for (int y = 0; y < h && !transparent; y++) {                     // is there any transparency at all?
            const unsigned char* row = (const unsigned char*)px + (size_t)y * ii.stride;
            for (int x = 0; x < w; x++) if (row[x * 4 + 3] != 255) { transparent = true; break; }
        }
        if (transparent) known.assign((size_t)w * h, 0);
        for (int y = 0; y < h; y++) {
            const unsigned char* row = (const unsigned char*)px + (size_t)y * ii.stride;
            unsigned char* d = &rgb[(size_t)y * w * 3];
            for (int x = 0; x < w; x++) {
                const unsigned char a = row[x * 4 + 3];
                if (transparent && a != 0) known[(size_t)y * w + x] = 1;
                for (int c = 0; c < 3; c++) {
                    unsigned v = row[x * 4 + c];                      // bitmaps are premultiplied: undo it
                    if (a != 255 && a != 0) { v = v * 255 / a; if (v > 255) v = 255; }
                    d[x * 3 + c] = (unsigned char)v;
                }
            }
        }
        AndroidBitmap_unlockPixels(env, in);
    }
    if (transparent) { bleedColors(rgb, known, w, h, 16); std::vector<unsigned char>().swap(known); }

    std::vector<unsigned char> up((size_t)w * s * h * s * 3);
    int status;
    {
        ncnn::Mat inm(w, h, (void*)rgb.data(), (size_t)3, 3);
        ncnn::Mat outm(w * s, h * s, (void*)up.data(), (size_t)3, 3);
        status = g->engine->process(inm, outm);
    }
    std::vector<unsigned char>().swap(rgb);                           // free the input copy before touching the output
    if (status != 0) return status;

    void* px = nullptr;
    if (AndroidBitmap_lockPixels(env, out, &px) != 0 || !px) return -1;
    const int ow = w * s, oh = h * s;
    for (int y = 0; y < oh; y++) {
        unsigned char* row = (unsigned char*)px + (size_t)y * oi.stride;
        const unsigned char* sr = &up[(size_t)y * ow * 3];
        for (int x = 0; x < ow; x++) {
            row[x * 4 + 0] = sr[x * 3 + 0];
            row[x * 4 + 1] = sr[x * 3 + 1];
            row[x * 4 + 2] = sr[x * 3 + 2];
            row[x * 4 + 3] = 255;
        }
    }
    AndroidBitmap_unlockPixels(env, out);
    return 0;
}

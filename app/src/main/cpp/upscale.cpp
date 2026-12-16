// JNI bridge to Upscayl's engine (upscayl-ncnn, realesrgan.cpp)
//
// The engine is created once (create), reused for as many images as needed (run) and freed with destroy.
// run() reads the input straight from an ARGB_8888 Bitmap and writes the result straight into another one,
// so no intermediate Java int arrays are needed.
#include <jni.h>
#include <android/bitmap.h>
#include <vector>
#include <atomic>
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
    {
        void* px = nullptr;
        if (AndroidBitmap_lockPixels(env, in, &px) != 0 || !px) return -1;
        for (int y = 0; y < h; y++) {
            const unsigned char* row = (const unsigned char*)px + (size_t)y * ii.stride;
            unsigned char* d = &rgb[(size_t)y * w * 3];
            for (int x = 0; x < w; x++) {
                const unsigned char a = row[x * 4 + 3];
                for (int c = 0; c < 3; c++) {
                    unsigned v = row[x * 4 + c];                      // bitmaps are premultiplied: undo it
                    if (a != 255 && a != 0) { v = v * 255 / a; if (v > 255) v = 255; }
                    d[x * 3 + c] = (unsigned char)v;
                }
            }
        }
        AndroidBitmap_unlockPixels(env, in);
    }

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

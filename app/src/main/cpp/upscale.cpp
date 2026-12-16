// JNI bridge to Upscayl's engine (upscayl-ncnn, realesrgan.cpp)
#include <jni.h>
#include <vector>
#include <atomic>
#include "realesrgan.h"

// Defined in the (patched) engine; the tile loop stops when this is true.
extern std::atomic<bool> g_scaler_cancel;
extern std::atomic<int> g_scaler_gpu;     // percent of time the GPU may work

extern "C" JNIEXPORT void JNICALL
Java_com_ian_thescaler_Native_setGpuLimit(JNIEnv*, jobject, jint v) { g_scaler_gpu = v < 60 ? 60 : v > 100 ? 100 : v; }

extern "C" JNIEXPORT void JNICALL
Java_com_ian_thescaler_Native_setCancel(JNIEnv*, jobject, jboolean v) { g_scaler_cancel = (v == JNI_TRUE); }

extern "C" JNIEXPORT jintArray JNICALL
Java_com_ian_thescaler_Native_upscale(JNIEnv* env, jobject, jstring param, jstring bin,
                                          jintArray pixels, jint w, jint h,
                                          jint scale, jint tile, jboolean tta) {
    if (ncnn::get_gpu_count() == 0) return nullptr;
    std::vector<jint> argb(w * h);
    env->GetIntArrayRegion(pixels, 0, w * h, argb.data());
    std::vector<unsigned char> rgb(w * h * 3), up((size_t)w * h * scale * scale * 3);
    for (int i = 0; i < w * h; i++)
        for (int c = 0; c < 3; c++) rgb[i * 3 + c] = argb[i] >> (16 - 8 * c);

    const char* p = env->GetStringUTFChars(param, nullptr);
    const char* b = env->GetStringUTFChars(bin, nullptr);
    int status;
    {
        RealESRGAN engine(ncnn::get_default_gpu_index(), tta);
        engine.scale = scale;
        engine.prepadding = 10;
        engine.tilesize = tile;
        status = engine.load(p, b);
        if (status == 0) {
            ncnn::Mat in(w, h, (void*)rgb.data(), (size_t)3, 3);
            ncnn::Mat out(w * scale, h * scale, (void*)up.data(), (size_t)3, 3);
            status = engine.process(in, out);
        }
    }
    env->ReleaseStringUTFChars(param, p);
    env->ReleaseStringUTFChars(bin, b);
    if (status != 0) return nullptr;

    std::vector<jint> dst((size_t)w * h * scale * scale);
    for (size_t i = 0; i < dst.size(); i++)
        dst[i] = (jint)(0xff000000u | up[i * 3] << 16 | up[i * 3 + 1] << 8 | up[i * 3 + 2]);
    jintArray result = env->NewIntArray(dst.size());
    if (result) env->SetIntArrayRegion(result, 0, dst.size(), dst.data());
    return result;
}

// JNI bridge to Upscayl's engine (upscayl-ncnn, realesrgan.cpp)
#include <jni.h>
#include <vector>
#include <atomic>
#include "realesrgan.h"

// Defined here (and declared `extern std::atomic<bool> g_scaler_cancel;` in the engine)
// so the tile loop can observe cancellation requests without linker errors.
std::atomic<bool> g_scaler_cancel{false};

extern "C" JNIEXPORT void JNICALL
Java_com_ian_thescaler_Native_setCancel(JNIEnv*, jobject, jboolean v) {
    g_scaler_cancel.store(v == JNI_TRUE, std::memory_order_release);
}

extern "C" JNIEXPORT jintArray JNICALL
Java_com_ian_thescaler_Native_upscale(JNIEnv* env, jobject, jstring param, jstring bin,
                                          jintArray pixels, jint w, jint h,
                                          jint scale, jint tile, jboolean tta) {
    if (ncnn::get_gpu_count() == 0) return nullptr;
    if (pixels == nullptr || param == nullptr || bin == nullptr) return nullptr;
    if (w <= 0 || h <= 0 || scale <= 0) return nullptr;

    const size_t pixel_count = static_cast<size_t>(w) * static_cast<size_t>(h);
    const size_t out_pixel_count = pixel_count * static_cast<size_t>(scale) * static_cast<size_t>(scale);

    std::vector<jint> argb(pixel_count);
    env->GetIntArrayRegion(pixels, 0, static_cast<jsize>(pixel_count), argb.data());
    if (env->ExceptionCheck()) return nullptr;

    std::vector<unsigned char> rgb(pixel_count * 3);
    std::vector<unsigned char> up(out_pixel_count * 3);
    for (size_t i = 0; i < pixel_count; i++) {
        for (int c = 0; c < 3; c++) {
            rgb[i * 3 + c] = static_cast<unsigned char>(argb[i] >> (16 - 8 * c));
        }
    }

    const char* p = env->GetStringUTFChars(param, nullptr);
    const char* b = env->GetStringUTFChars(bin, nullptr);
    if (p == nullptr || b == nullptr) {
        if (p) env->ReleaseStringUTFChars(param, p);
        if (b) env->ReleaseStringUTFChars(bin, b);
        return nullptr;
    }

    int status = -1;
    {
        RealESRGAN engine(ncnn::get_default_gpu_index(), tta);
        engine.scale = scale;
        engine.prepadding = 10;
        engine.tilesize = tile;
        status = engine.load(p, b);
        if (status == 0) {
            ncnn::Mat in(w, h, static_cast<void*>(rgb.data()), static_cast<size_t>(3), 3);
            ncnn::Mat out(w * scale, h * scale, static_cast<void*>(up.data()), static_cast<size_t>(3), 3);
            status = engine.process(in, out);
        }
    }

    env->ReleaseStringUTFChars(param, p);
    env->ReleaseStringUTFChars(bin, b);
    if (status != 0) return nullptr;

    std::vector<jint> dst(out_pixel_count);
    for (size_t i = 0; i < dst.size(); i++) {
        dst[i] = static_cast<jint>(
            0xff000000u |
            (static_cast<uint32_t>(up[i * 3]) << 16) |
            (static_cast<uint32_t>(up[i * 3 + 1]) << 8) |
            static_cast<uint32_t>(up[i * 3 + 2])
        );
    }

    jintArray result = env->NewIntArray(static_cast<jsize>(dst.size()));
    if (result) {
        env->SetIntArrayRegion(result, 0, static_cast<jsize>(dst.size()), dst.data());
    }
    return result;
}

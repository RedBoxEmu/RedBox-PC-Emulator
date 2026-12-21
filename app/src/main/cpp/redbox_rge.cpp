#include "redbox_rge.h"

#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/bitmap.h>
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <dlfcn.h>
#include <pthread.h>
#include <sys/resource.h>
#include <unistd.h>
#include <time.h>
#include <errno.h>
#include <cstdio>
#include <atomic>
#include <cstring>
#include <cstdlib>
#include <algorithm>
#include <climits>
#include <vector>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#endif

#define TAG "RedBoxRGE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

/*
 * ============================================================================
 * RGE v3.0 - RedBox Graphics Engine (v2.0.0 Native OpenGL ES 3.0 GPU Edition)
 *
 * Architecture:
 *   1. Native EGL 1.4 + OpenGL ES 3.0 hardware presenter owned strictly by
 *      rge_render_worker (zero cross-thread GL races).
 *   2. Zero-CPU BGRX->RGB swizzle: raw QEMU Pixman X8R8G8B8 rows are uploaded
 *      directly to a GL_RGBA8 texture using GL_UNPACK_ROW_LENGTH = stride / 4,
 *      and swizzled (.bgr) on the Adreno/Mali GPU in the fragment shader.
 *   3. Lock-free Dirty-Rectangle Tracking: rge_dpy_gfx_update(x, y, w, h)
 *      accumulates exact dirty bounds via lock-free atomics, so static/cursor
 *      updates upload only a few KB via glTexSubImage2D instead of 8 MB/frame!
 *   4. Live GPU GLSL 300 es Shaders (zero CPU overhead):
 *        0 = GPU Bilinear (Standard)
 *        1 = CAS Crisp Sharpen (Contrast-Adaptive Sharpening for desktop UI)
 *        2 = Pixel-Perfect Nearest (Retro Sharp)
 *        3 = CRT Scanlines + Subtle Curvature & Vignette
 *        4 = Warm Amber CRT Phosphor
 *        5 = Retro Green P31 CRT Phosphor
 *   5. Automatic Zero-Crash Fallback: if EGL/GLES 3.0 fails on any device or
 *      if GPU mode is toggled off, falls back cleanly to RGE v2.2 direct NEON.
 * ============================================================================
 */

namespace {

constexpr uint32_t PIXMAN_X8R8G8B8 = 0x20020888u;
constexpr uint32_t PIXMAN_A8R8G8B8 = 0x20028888u;
constexpr uint32_t PIXMAN_X8B8G8R8 = 0x20030888u;
constexpr uint32_t PIXMAN_A8B8G8R8 = 0x20038888u;
constexpr uint32_t PIXMAN_B8G8R8X8 = 0x20080888u;
constexpr uint32_t PIXMAN_B8G8R8A8 = 0x20088888u;
constexpr uint32_t PIXMAN_R8G8B8X8 = 0x20090888u;
constexpr uint32_t PIXMAN_R8G8B8A8 = 0x20098888u;
constexpr uint32_t PIXMAN_R8G8B8   = 0x18020888u;
constexpr uint32_t PIXMAN_B8G8R8   = 0x18030888u;
constexpr uint32_t PIXMAN_R5G6B5   = 0x10020565u;
constexpr uint32_t PIXMAN_B5G6R5   = 0x10030565u;
constexpr uint32_t PIXMAN_X1R5G5B5 = 0x10020555u;
constexpr uint32_t PIXMAN_A1R5G5B5 = 0x10021555u;
constexpr uint32_t PIXMAN_X1B5G5R5 = 0x10030555u;
constexpr uint32_t PIXMAN_A1B5G5R5 = 0x10031555u;
constexpr int PIXMAN_OP_SRC = 1;

constexpr int QEMU_CLOCK_REALTIME = 0;
constexpr int SCALE_MS = 1000000;

// Exact QEMU 11.1.1 DisplayChangeListenerOps layout (verified via ARM64 disassembly):
// +0x00 dpy_name, +0x08 dpy_refresh, +0x10 dpy_gfx_update, +0x18 dpy_gfx_switch,
// +0x20 dpy_gfx_check_format, +0x28..+0x38 text ops, +0x40 dpy_mouse_set, +0x48 dpy_cursor_define
struct RgeDisplayChangeListenerOps {
    const char *dpy_name;
    void (*dpy_refresh)(void *dcl);
    void (*dpy_gfx_update)(void *dcl, int x, int y, int w, int h);
    void (*dpy_gfx_switch)(void *dcl, void *new_surface);
    bool (*dpy_gfx_check_format)(void *dcl, uint32_t format);
    void (*dpy_text_cursor)(void *dcl, int x, int y);
    void (*dpy_text_resize)(void *dcl, int w, int h);
    void (*dpy_text_update)(void *dcl, int x, int y, int w, int h);
    void (*dpy_mouse_set)(void *dcl, int x, int y, int on);
    void (*dpy_cursor_define)(void *dcl, void *cursor);
    void *reserved[56];
};

// Exact QEMU 11.1.1 QEMUCursor layout (verified via cursor_alloc disassembly):
// width@+0, height@+2, hot_x@+4, hot_y@+8, refcount@+12, data[]@+16 (ARGB8888)
struct RgeQemuCursor {
    uint16_t width;
    uint16_t height;
    int hot_x;
    int hot_y;
    int refcount;
    uint32_t data[1];
};

struct RgeDisplayChangeListener {
    uint64_t update_interval;
    const RgeDisplayChangeListenerOps *ops;
    void *ds;
    void *con;
    void *next_le_next;
    void **next_le_prev;
    void *reserved[8];
};

typedef void* (*QemuConsoleLookupByIndexFunc)(unsigned int index);
typedef bool (*QemuConsoleIsGraphicFunc)(void* con);
typedef void (*QemuConsoleRegisterListenerFunc)(void* con, void* dcl, const void* ops);
typedef void (*QemuConsoleHwUpdateFunc)(void* con);
typedef void* (*QemuConsoleSurfaceFunc)(void* con);

typedef void* (*PixmanImageGetDataFunc)(void* image);
typedef int (*PixmanImageGetIntFunc)(void* image);
typedef uint32_t (*PixmanImageGetFormatFunc)(void* image);
typedef void* (*PixmanImageCreateBitsFunc)(uint32_t format, int width, int height, uint32_t* bits, int rowstride_bytes);
typedef void (*PixmanImageCompositeFunc)(int op, void* src, void* mask, void* dest,
                                         int16_t src_x, int16_t src_y,
                                         int16_t mask_x, int16_t mask_y,
                                         int16_t dest_x, int16_t dest_y,
                                         uint16_t width, uint16_t height);
typedef bool (*PixmanImageUnrefFunc)(void* image);

typedef void (*QemuBhFunc)(void *opaque);
typedef void* (*QemuBhNewFullFunc)(QemuBhFunc cb, void *opaque, const char *name, void *reentrancy_guard);
typedef void (*QemuBhScheduleFunc)(void *bh);
typedef void* (*QemuGetAioContextFunc)(void);

typedef void (*QemuTimerCB)(void *opaque);
typedef void (*TimerInitFullFunc)(void *ts, void *tlg, int clock_type, int scale,
                                  int attributes, QemuTimerCB cb, void *opaque);
typedef void (*TimerModFunc)(void *ts, int64_t expire_time);
typedef void (*TimerDelFunc)(void *ts);
typedef int64_t (*QemuClockGetNsFunc)(int clock_type);

QemuConsoleLookupByIndexFunc fn_lookup_by_index = nullptr;
QemuConsoleIsGraphicFunc fn_is_graphic = nullptr;
QemuConsoleRegisterListenerFunc fn_register_listener = nullptr;
QemuConsoleHwUpdateFunc fn_hw_update = nullptr;
QemuConsoleSurfaceFunc fn_console_surface = nullptr;

PixmanImageGetDataFunc fn_pix_data = nullptr;
PixmanImageGetIntFunc fn_pix_width = nullptr;
PixmanImageGetIntFunc fn_pix_height = nullptr;
PixmanImageGetIntFunc fn_pix_stride = nullptr;
PixmanImageGetFormatFunc fn_pix_format = nullptr;
PixmanImageCreateBitsFunc fn_pix_create_bits = nullptr;
PixmanImageCompositeFunc fn_pix_composite = nullptr;
PixmanImageUnrefFunc fn_pix_unref = nullptr;

QemuBhNewFullFunc fn_bh_new_full = nullptr;
QemuBhScheduleFunc fn_bh_schedule = nullptr;
QemuGetAioContextFunc fn_get_aio_context = nullptr;

TimerInitFullFunc fn_timer_init_full = nullptr;
TimerModFunc fn_timer_mod = nullptr;
TimerDelFunc fn_timer_del = nullptr;
QemuClockGetNsFunc fn_clock_get_ns = nullptr;

// ---- shared atomic state ----
std::atomic_bool rge_active{false};
std::atomic_bool rge_running{false};
std::atomic_bool rge_registered{false};
std::atomic_uint_fast64_t rge_generation{1};
std::atomic_int rge_interval_ms{33};
std::atomic_int rge_measured_fps{0};
std::atomic_int rge_cached_width{0};
std::atomic_int rge_cached_height{0};
std::atomic_bool rge_render_sleeping{false};
std::atomic_int_fast64_t rge_last_activity_ms{0};
std::atomic_bool rge_in_idle_mode{false};

// v2.0.0 RGE v3.0 GPU state & live shader mode
std::atomic_bool rge_gpu_enabled{true};
std::atomic_bool rge_gpu_active{false};
std::atomic_uint_fast64_t rge_gpu_swap_count{0};
std::atomic_int rge_shader_mode{0};
std::atomic_bool rge_shader_dirty{false};
std::atomic_uint_fast64_t rge_window_seq{0};

// Synchronous EGL detach handshake so old EGLSurface is 100% disconnected from Android BufferQueue
// before QemuService releases the previous Surface or binds a replacement Surface!
std::atomic_bool rge_detach_requested{false};
pthread_mutex_t rge_detach_mutex = PTHREAD_MUTEX_INITIALIZER;
pthread_cond_t rge_detach_cond = PTHREAD_COND_INITIALIZER;
bool rge_detach_ack = true;

// Lock-free dirty rectangle accumulator (updated on QEMU BQL thread, consumed by render thread)
std::atomic_int rge_dirty_x0{INT_MAX};
std::atomic_int rge_dirty_y0{INT_MAX};
std::atomic_int rge_dirty_x1{0};
std::atomic_int rge_dirty_y1{0};
std::atomic_bool rge_full_dirty{true};

pthread_mutex_t rge_renderer_name_mutex = PTHREAD_MUTEX_INITIALIZER;
char rge_renderer_name[128] = "RGE v3.0 Standby";

// Protects rge_surface pointer during QEMU mode switch vs render blit.
pthread_mutex_t rge_surface_mutex = PTHREAD_MUTEX_INITIALIZER;
// Protects hardware cursor sprite copied from QEMU dpy_cursor_define.
pthread_mutex_t rge_cursor_mutex = PTHREAD_MUTEX_INITIALIZER;
// Protects rge_native_window pointer ONLY (never held across blocking calls!).
pthread_mutex_t rge_window_mutex = PTHREAD_MUTEX_INITIALIZER;
// Wakes the render thread only when idle.
pthread_mutex_t rge_wake_mutex = PTHREAD_MUTEX_INITIALIZER;
pthread_cond_t rge_wake_cond = PTHREAD_COND_INITIALIZER;

// Staging BGRX32 framebuffer used only when guest switches to non-32bpp modes
// (e.g. Windows XP x86 16-bit RGB565 / 24-bit RGB888 / 15-bit X1R5G5B5 / 8-bit palette)
std::vector<uint8_t> rge_staging_bgrx;
uint32_t rge_last_logged_format = 0u;

// Hardware cursor state (populated by VMware SVGA-II, Cirrus, QXL, VirtIO VGA)
std::atomic_bool rge_cursor_visible{false};
std::atomic_int rge_cursor_x{0};
std::atomic_int rge_cursor_y{0};
std::atomic_bool rge_cursor_dirty{false};
int rge_cursor_w = 0;
int rge_cursor_h = 0;
int rge_cursor_hot_x = 0;
int rge_cursor_hot_y = 0;
std::vector<uint32_t> rge_cursor_argb;

void* rge_console = nullptr;
void* rge_surface = nullptr;
void* rge_bh = nullptr;
alignas(16) unsigned char rge_timer_storage[256];
std::atomic_bool rge_timer_armed{false};

ANativeWindow* rge_native_window = nullptr;
int rge_window_w = 0;
int rge_window_h = 0;
std::atomic_bool rge_window_dirty{true};

pthread_t rge_render_thread;
bool rge_render_thread_started = false;
pthread_t rge_setup_thread;
bool rge_setup_thread_started = false;

const char RGE_NAME[] = "redbox-rge";

inline int64_t monotonic_ms() {
    struct timespec ts;
    clock_gettime(CLOCK_MONOTONIC, &ts);
    return static_cast<int64_t>(ts.tv_sec) * 1000LL + static_cast<int64_t>(ts.tv_nsec) / 1000000LL;
}

inline void atomic_fetch_min(std::atomic_int& target, int val) {
    int cur = target.load(std::memory_order_relaxed);
    while (val < cur && !target.compare_exchange_weak(cur, val, std::memory_order_relaxed)) {}
}

inline void atomic_fetch_max(std::atomic_int& target, int val) {
    int cur = target.load(std::memory_order_relaxed);
    while (val > cur && !target.compare_exchange_weak(cur, val, std::memory_order_relaxed)) {}
}

inline void rge_mark_full_dirty() {
    rge_full_dirty.store(true, std::memory_order_release);
}

inline void rge_accumulate_dirty_rect(int x, int y, int w, int h) {
    if (w <= 0 || h <= 0 || x < 0 || y < 0) {
        rge_full_dirty.store(true, std::memory_order_release);
        return;
    }
    atomic_fetch_min(rge_dirty_x0, x);
    atomic_fetch_min(rge_dirty_y0, y);
    atomic_fetch_max(rge_dirty_x1, x + w);
    atomic_fetch_max(rge_dirty_y1, y + h);
}

void rge_set_renderer_label(const char* label) {
    pthread_mutex_lock(&rge_renderer_name_mutex);
    if (label && label[0] != '\0') {
        std::snprintf(rge_renderer_name, sizeof(rge_renderer_name), "%s", label);
    } else {
        std::snprintf(rge_renderer_name, sizeof(rge_renderer_name), "RGE v3.0");
    }
    pthread_mutex_unlock(&rge_renderer_name_mutex);
}

inline void convert_bgrx_to_rgba_row(const uint8_t* __restrict src, uint8_t* __restrict dst, int count) {
#if defined(__ARM_NEON) || defined(__aarch64__)
    int i = 0;
    const uint8x16_t alpha16 = vdupq_n_u8(0xFF);
    for (; i <= count - 32; i += 32) {
        __builtin_prefetch(src + i * 4 + 384, 0, 0);
        uint8x16x4_t bgrx0 = vld4q_u8(src + i * 4);
        uint8x16x4_t bgrx1 = vld4q_u8(src + (i + 16) * 4);
        uint8x16x4_t rgba0;
        rgba0.val[0] = bgrx0.val[2];
        rgba0.val[1] = bgrx0.val[1];
        rgba0.val[2] = bgrx0.val[0];
        rgba0.val[3] = alpha16;
        uint8x16x4_t rgba1;
        rgba1.val[0] = bgrx1.val[2];
        rgba1.val[1] = bgrx1.val[1];
        rgba1.val[2] = bgrx1.val[0];
        rgba1.val[3] = alpha16;
        vst4q_u8(dst + i * 4, rgba0);
        vst4q_u8(dst + (i + 16) * 4, rgba1);
    }
    for (; i <= count - 16; i += 16) {
        uint8x16x4_t bgrx = vld4q_u8(src + i * 4);
        uint8x16x4_t rgba;
        rgba.val[0] = bgrx.val[2];
        rgba.val[1] = bgrx.val[1];
        rgba.val[2] = bgrx.val[0];
        rgba.val[3] = alpha16;
        vst4q_u8(dst + i * 4, rgba);
    }
    for (; i < count; i++) {
        dst[i * 4 + 0] = src[i * 4 + 2];
        dst[i * 4 + 1] = src[i * 4 + 1];
        dst[i * 4 + 2] = src[i * 4 + 0];
        dst[i * 4 + 3] = 0xFF;
    }
#else
    for (int i = 0; i < count; i++) {
        dst[i * 4 + 0] = src[i * 4 + 2];
        dst[i * 4 + 1] = src[i * 4 + 1];
        dst[i * 4 + 2] = src[i * 4 + 0];
        dst[i * 4 + 3] = 0xFF;
    }
#endif
}

inline void rge_wake_render_if_sleeping() {
    if (rge_render_sleeping.load(std::memory_order_acquire)) {
        pthread_mutex_lock(&rge_wake_mutex);
        pthread_cond_signal(&rge_wake_cond);
        pthread_mutex_unlock(&rge_wake_mutex);
    }
}

void rge_wake_render_force() {
    pthread_mutex_lock(&rge_wake_mutex);
    pthread_cond_signal(&rge_wake_cond);
    pthread_mutex_unlock(&rge_wake_mutex);
}

inline bool rge_is_direct_bgrx32(uint32_t fmt) {
    return fmt == 0u || fmt == PIXMAN_X8R8G8B8 || fmt == PIXMAN_A8R8G8B8;
}

// Reads raw QEMU DisplaySurface geometry + Pixman format. Caller must hold rge_surface_mutex.
bool rge_surface_info_locked(
        int* w,
        int* h,
        int* stride,
        const uint8_t** data,
        uint32_t* outFormat = nullptr,
        void** outImage = nullptr
) {
    if (!rge_surface || !fn_pix_data || !fn_pix_width || !fn_pix_height || !fn_pix_stride) {
        return false;
    }
    void* image = *reinterpret_cast<void**>(rge_surface);
    if (!image) return false;
    *w = fn_pix_width(image);
    *h = fn_pix_height(image);
    *stride = fn_pix_stride(image);
    *data = reinterpret_cast<const uint8_t*>(fn_pix_data(image));
    uint32_t fmt = fn_pix_format ? fn_pix_format(image) : PIXMAN_X8R8G8B8;
    if (outFormat) *outFormat = fmt;
    if (outImage) *outImage = image;
    return *w > 0 && *h > 0 && *stride > 0 && *data != nullptr;
}

// Converts ANY guest Pixman surface (16-bit RGB565, 15-bit X1R5G5B5, 24-bit RGB888,
// byte-swapped 32-bit, or 8-bit indexed via Pixman) into tight 32-bit BGRX rows (X8R8G8B8).
// Returns true and sets outData/outStride; for fast-path 32bpp X8R8G8B8 returns zero-copy pointer.
bool rge_acquire_bgrx32_locked(
        int* outW,
        int* outH,
        int* outStride,
        const uint8_t** outData,
        bool* outConverted
) {
    int w = 0, h = 0, stride = 0;
    const uint8_t* raw = nullptr;
    uint32_t fmt = PIXMAN_X8R8G8B8;
    void* srcImage = nullptr;
    if (!rge_surface_info_locked(&w, &h, &stride, &raw, &fmt, &srcImage)) {
        return false;
    }

    if (rge_is_direct_bgrx32(fmt) && (stride % 4) == 0 && stride >= w * 4) {
        *outW = w;
        *outH = h;
        *outStride = stride;
        *outData = raw;
        if (outConverted) *outConverted = false;
        return true;
    }

    // Legacy 32-bit OS mode (e.g. Windows XP x86 Welcome screen in 16bpp RGB565 / 24bpp RGB888 / 8bpp)
    const size_t dstStride = static_cast<size_t>(w) * 4u;
    const size_t needed = dstStride * static_cast<size_t>(h);
    if (rge_staging_bgrx.size() < needed) {
        rge_staging_bgrx.resize(needed);
    }
    uint8_t* dstBase = rge_staging_bgrx.data();

    if (fmt != rge_last_logged_format) {
        rge_last_logged_format = fmt;
        LOGI("RGE legacy/multi-format surface active: %dx%d stride=%d pixman_fmt=0x%08x -> BGRX32",
             w, h, stride, fmt);
    }

    bool convertedOk = true;
    switch (fmt) {
        case PIXMAN_R5G6B5:
            for (int y = 0; y < h; ++y) {
                const uint16_t* s = reinterpret_cast<const uint16_t*>(raw + static_cast<size_t>(y) * static_cast<size_t>(stride));
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    uint16_t p = s[x];
                    uint8_t r5 = static_cast<uint8_t>((p >> 11) & 0x1Fu);
                    uint8_t g6 = static_cast<uint8_t>((p >> 5) & 0x3Fu);
                    uint8_t b5 = static_cast<uint8_t>(p & 0x1Fu);
                    d[x * 4 + 0] = static_cast<uint8_t>((b5 << 3) | (b5 >> 2));
                    d[x * 4 + 1] = static_cast<uint8_t>((g6 << 2) | (g6 >> 4));
                    d[x * 4 + 2] = static_cast<uint8_t>((r5 << 3) | (r5 >> 2));
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_B5G6R5:
            for (int y = 0; y < h; ++y) {
                const uint16_t* s = reinterpret_cast<const uint16_t*>(raw + static_cast<size_t>(y) * static_cast<size_t>(stride));
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    uint16_t p = s[x];
                    uint8_t b5 = static_cast<uint8_t>((p >> 11) & 0x1Fu);
                    uint8_t g6 = static_cast<uint8_t>((p >> 5) & 0x3Fu);
                    uint8_t r5 = static_cast<uint8_t>(p & 0x1Fu);
                    d[x * 4 + 0] = static_cast<uint8_t>((b5 << 3) | (b5 >> 2));
                    d[x * 4 + 1] = static_cast<uint8_t>((g6 << 2) | (g6 >> 4));
                    d[x * 4 + 2] = static_cast<uint8_t>((r5 << 3) | (r5 >> 2));
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_X1R5G5B5:
        case PIXMAN_A1R5G5B5:
            for (int y = 0; y < h; ++y) {
                const uint16_t* s = reinterpret_cast<const uint16_t*>(raw + static_cast<size_t>(y) * static_cast<size_t>(stride));
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    uint16_t p = s[x];
                    uint8_t r5 = static_cast<uint8_t>((p >> 10) & 0x1Fu);
                    uint8_t g5 = static_cast<uint8_t>((p >> 5) & 0x1Fu);
                    uint8_t b5 = static_cast<uint8_t>(p & 0x1Fu);
                    d[x * 4 + 0] = static_cast<uint8_t>((b5 << 3) | (b5 >> 2));
                    d[x * 4 + 1] = static_cast<uint8_t>((g5 << 3) | (g5 >> 2));
                    d[x * 4 + 2] = static_cast<uint8_t>((r5 << 3) | (r5 >> 2));
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_X1B5G5R5:
        case PIXMAN_A1B5G5R5:
            for (int y = 0; y < h; ++y) {
                const uint16_t* s = reinterpret_cast<const uint16_t*>(raw + static_cast<size_t>(y) * static_cast<size_t>(stride));
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    uint16_t p = s[x];
                    uint8_t b5 = static_cast<uint8_t>((p >> 10) & 0x1Fu);
                    uint8_t g5 = static_cast<uint8_t>((p >> 5) & 0x1Fu);
                    uint8_t r5 = static_cast<uint8_t>(p & 0x1Fu);
                    d[x * 4 + 0] = static_cast<uint8_t>((b5 << 3) | (b5 >> 2));
                    d[x * 4 + 1] = static_cast<uint8_t>((g5 << 3) | (g5 >> 2));
                    d[x * 4 + 2] = static_cast<uint8_t>((r5 << 3) | (r5 >> 2));
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_R8G8B8:
            // Little-endian 24-bit RGB: byte[0]=B, byte[1]=G, byte[2]=R
            for (int y = 0; y < h; ++y) {
                const uint8_t* s = raw + static_cast<size_t>(y) * static_cast<size_t>(stride);
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    d[x * 4 + 0] = s[x * 3 + 0];
                    d[x * 4 + 1] = s[x * 3 + 1];
                    d[x * 4 + 2] = s[x * 3 + 2];
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_B8G8R8:
            // Little-endian 24-bit BGR: byte[0]=R, byte[1]=G, byte[2]=B
            for (int y = 0; y < h; ++y) {
                const uint8_t* s = raw + static_cast<size_t>(y) * static_cast<size_t>(stride);
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    d[x * 4 + 0] = s[x * 3 + 2];
                    d[x * 4 + 1] = s[x * 3 + 1];
                    d[x * 4 + 2] = s[x * 3 + 0];
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_X8B8G8R8:
        case PIXMAN_A8B8G8R8:
            // Little-endian RGBA/RGBX -> BGRX
            for (int y = 0; y < h; ++y) {
                const uint8_t* s = raw + static_cast<size_t>(y) * static_cast<size_t>(stride);
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    d[x * 4 + 0] = s[x * 4 + 2];
                    d[x * 4 + 1] = s[x * 4 + 1];
                    d[x * 4 + 2] = s[x * 4 + 0];
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_B8G8R8X8:
        case PIXMAN_B8G8R8A8:
            // Little-endian XRGB/ARGB (bytes: X, R, G, B) -> BGRX (bytes: B, G, R, X)
            for (int y = 0; y < h; ++y) {
                const uint8_t* s = raw + static_cast<size_t>(y) * static_cast<size_t>(stride);
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    d[x * 4 + 0] = s[x * 4 + 3];
                    d[x * 4 + 1] = s[x * 4 + 2];
                    d[x * 4 + 2] = s[x * 4 + 1];
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        case PIXMAN_R8G8B8X8:
        case PIXMAN_R8G8B8A8:
            // Little-endian XBGR/ABGR (bytes: X, B, G, R) -> BGRX (bytes: B, G, R, X)
            for (int y = 0; y < h; ++y) {
                const uint8_t* s = raw + static_cast<size_t>(y) * static_cast<size_t>(stride);
                uint8_t* d = dstBase + static_cast<size_t>(y) * dstStride;
                for (int x = 0; x < w; ++x) {
                    d[x * 4 + 0] = s[x * 4 + 1];
                    d[x * 4 + 1] = s[x * 4 + 2];
                    d[x * 4 + 2] = s[x * 4 + 3];
                    d[x * 4 + 3] = 0xFFu;
                }
            }
            break;

        default:
            // Universal fallback (8-bit indexed palette PIXMAN_c8, unaligned 32bpp, etc.)
            if (fn_pix_create_bits && fn_pix_composite && fn_pix_unref && srcImage) {
                void* dstImg = fn_pix_create_bits(
                        PIXMAN_X8R8G8B8,
                        w,
                        h,
                        reinterpret_cast<uint32_t*>(dstBase),
                        static_cast<int>(dstStride)
                );
                if (dstImg) {
                    fn_pix_composite(PIXMAN_OP_SRC, srcImage, nullptr, dstImg,
                                     0, 0, 0, 0, 0, 0,
                                     static_cast<uint16_t>(w), static_cast<uint16_t>(h));
                    fn_pix_unref(dstImg);
                } else {
                    convertedOk = false;
                }
            } else {
                convertedOk = false;
            }
            break;
    }

    if (!convertedOk) return false;
    *outW = w;
    *outH = h;
    *outStride = static_cast<int>(dstStride);
    *outData = dstBase;
    if (outConverted) *outConverted = true;
    return true;
}

// Alpha-blends QEMU hardware cursor (ARGB8888) onto an RGBA8888 destination buffer (NEON/screenshot path).
void rge_blend_cursor_onto_rgba(uint8_t* dstRgba, size_t dstStrideBytes, int dstW, int dstH) {
    if (!rge_cursor_visible.load(std::memory_order_acquire) || !dstRgba || dstW <= 0 || dstH <= 0) {
        return;
    }
    const int cx = rge_cursor_x.load(std::memory_order_relaxed);
    const int cy = rge_cursor_y.load(std::memory_order_relaxed);

    pthread_mutex_lock(&rge_cursor_mutex);
    const int cw = rge_cursor_w;
    const int ch = rge_cursor_h;
    const int hotX = rge_cursor_hot_x;
    const int hotY = rge_cursor_hot_y;
    if (cw > 0 && ch > 0 && static_cast<size_t>(cw * ch) <= rge_cursor_argb.size()) {
        const int originX = cx - hotX;
        const int originY = cy - hotY;
        for (int y = 0; y < ch; ++y) {
            const int dy = originY + y;
            if (dy < 0 || dy >= dstH) continue;
            uint8_t* row = dstRgba + static_cast<size_t>(dy) * dstStrideBytes;
            const uint32_t* srcRow = rge_cursor_argb.data() + static_cast<size_t>(y) * static_cast<size_t>(cw);
            for (int x = 0; x < cw; ++x) {
                const int dx = originX + x;
                if (dx < 0 || dx >= dstW) continue;
                const uint32_t px = srcRow[x];
                const uint32_t a = (px >> 24) & 0xFFu;
                if (a == 0u) continue;
                const uint32_t sr = (px >> 16) & 0xFFu;
                const uint32_t sg = (px >> 8) & 0xFFu;
                const uint32_t sb = px & 0xFFu;
                uint8_t* dp = row + static_cast<size_t>(dx) * 4u;
                if (a == 255u) {
                    dp[0] = static_cast<uint8_t>(sr);
                    dp[1] = static_cast<uint8_t>(sg);
                    dp[2] = static_cast<uint8_t>(sb);
                    dp[3] = 0xFFu;
                } else {
                    const uint32_t invA = 255u - a;
                    dp[0] = static_cast<uint8_t>((sr * a + dp[0] * invA) / 255u);
                    dp[1] = static_cast<uint8_t>((sg * a + dp[1] * invA) / 255u);
                    dp[2] = static_cast<uint8_t>((sb * a + dp[2] * invA) / 255u);
                    dp[3] = 0xFFu;
                }
            }
        }
    }
    pthread_mutex_unlock(&rge_cursor_mutex);
}

// ============================================================================
// RGE v3.0 NATIVE OPENGL ES 3.0 + EGL RENDERER (owned strictly by render thread)
// ============================================================================

const char* RGE_VERT_SRC = R"GLSL(#version 300 es
precision highp float;
layout(location = 0) in vec2 aPos;
layout(location = 1) in vec2 aUv;
out vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = aUv;
}
)GLSL";

const char* RGE_FRAG_SRC = R"GLSL(#version 300 es
precision mediump float;
uniform sampler2D uTex;
uniform vec2 uTexSize;
uniform int uShaderMode;
uniform int uAlphaMode;
in vec2 vUv;
out vec4 fragColor;

// Zero-CPU BGRX -> RGB swizzle directly on GPU texture fetch
vec3 sampleGuest(vec2 uv) {
    return texture(uTex, uv).bgr;
}

// Mode 1: Contrast-Adaptive Sharpening (CAS-inspired) for razor-sharp desktop text
vec3 applyCasSharpen(vec2 uv) {
    vec2 texel = 1.0 / max(uTexSize, vec2(1.0));
    vec3 c = sampleGuest(uv);
    vec3 n = sampleGuest(uv + vec2(0.0, -texel.y));
    vec3 s = sampleGuest(uv + vec2(0.0,  texel.y));
    vec3 e = sampleGuest(uv + vec2( texel.x, 0.0));
    vec3 w = sampleGuest(uv + vec2(-texel.x, 0.0));

    vec3 mn = min(c, min(min(n, s), min(e, w)));
    vec3 mx = max(c, max(max(n, s), max(e, w)));
    vec3 avg = (n + s + e + w) * 0.25;
    vec3 sharp = c + (c - avg) * 0.42;
    return clamp(sharp, mn, mx);
}

// Subtle CRT curvature + vignette helper
vec2 curveUv(vec2 uv) {
    vec2 centered = uv * 2.0 - 1.0;
    vec2 offset = abs(centered.yx) / vec2(7.5, 6.0);
    centered = centered + centered * offset * offset;
    return centered * 0.5 + 0.5;
}

void main() {
    if (uAlphaMode == 1) {
        // Hardware cursor sprite (QEMUCursor ARGB8888 -> .bgr + .a)
        vec4 cur = texture(uTex, vUv);
        fragColor = vec4(cur.bgr, cur.a);
        return;
    }

    if (uShaderMode == 1) {
        fragColor = vec4(applyCasSharpen(vUv), 1.0);
        return;
    }

    if (uShaderMode >= 3) {
        vec2 cuv = curveUv(vUv);
        if (cuv.x < 0.0 || cuv.x > 1.0 || cuv.y < 0.0 || cuv.y > 1.0) {
            fragColor = vec4(0.0, 0.0, 0.0, 1.0);
            return;
        }
        vec3 col = sampleGuest(cuv);

        // Scanline modulation anchored to guest vertical resolution
        float lines = clamp(uTexSize.y, 240.0, 720.0);
        float scan = 0.86 + 0.14 * sin(cuv.y * lines * 3.14159265);
        col *= scan;

        // Soft CRT corner vignette
        vec2 vig = cuv * (1.0 - cuv);
        float vigFactor = clamp(pow(vig.x * vig.y * 18.0, 0.18), 0.55, 1.0);
        col *= vigFactor;

        if (uShaderMode == 4) {
            // Warm Amber CRT phosphor (P3)
            float lum = dot(col, vec3(0.299, 0.587, 0.114));
            col = vec3(lum * 1.08, lum * 0.68, lum * 0.14);
        } else if (uShaderMode == 5) {
            // Retro Green Terminal phosphor (P31)
            float lum = dot(col, vec3(0.299, 0.587, 0.114));
            col = vec3(lum * 0.16, lum * 1.06, lum * 0.34);
        } else {
            // Slight phosphor brightness lift to compensate scanline attenuation
            col *= 1.07;
        }

        fragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
        return;
    }

    // Mode 0 (Bilinear) & Mode 2 (Pixel-Perfect Nearest - filter set via glTexParameteri)
    fragColor = vec4(sampleGuest(vUv), 1.0);
}
)GLSL";

const char* RGE_VERT_ES2_SRC = R"GLSL(
attribute vec2 aPos;
attribute vec2 aUv;
varying vec2 vUv;
void main() {
    gl_Position = vec4(aPos, 0.0, 1.0);
    vUv = aUv;
}
)GLSL";

const char* RGE_FRAG_ES2_SRC = R"GLSL(
precision mediump float;
uniform sampler2D uTex;
uniform vec2 uTexSize;
uniform int uShaderMode;
uniform int uAlphaMode;
varying vec2 vUv;

vec3 sampleGuest(vec2 uv) {
    return texture2D(uTex, uv).bgr;
}

void main() {
    if (uAlphaMode == 1) {
        vec4 cur = texture2D(uTex, vUv);
        gl_FragColor = vec4(cur.bgr, cur.a);
        return;
    }
    vec3 col = sampleGuest(vUv);
    if (uShaderMode >= 3) {
        float lines = clamp(uTexSize.y, 240.0, 720.0);
        float scan = 0.88 + 0.12 * sin(vUv.y * lines * 3.14159265);
        col *= scan;
        if (uShaderMode == 4) {
            float lum = dot(col, vec3(0.299, 0.587, 0.114));
            col = vec3(lum * 1.08, lum * 0.68, lum * 0.14);
        } else if (uShaderMode == 5) {
            float lum = dot(col, vec3(0.299, 0.587, 0.114));
            col = vec3(lum * 0.16, lum * 1.06, lum * 0.34);
        }
    }
    gl_FragColor = vec4(clamp(col, 0.0, 1.0), 1.0);
}
)GLSL";

struct RgeGpuContext {
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLConfig config = nullptr;
    EGLContext context = EGL_NO_CONTEXT;
    EGLSurface surface = EGL_NO_SURFACE;
    ANativeWindow* boundWindow = nullptr;
    uint64_t boundWindowSeq = 0;

    GLuint program = 0;
    GLuint vao = 0;
    GLuint vbo = 0;
    GLuint texture = 0;
    GLuint cursorVao = 0;
    GLuint cursorVbo = 0;
    GLuint cursorTexture = 0;
    int cursorTexW = 0;
    int cursorTexH = 0;
    GLint locTex = -1;
    GLint locTexSize = -1;
    GLint locShaderMode = -1;
    GLint locAlphaMode = -1;
    GLint attrPos = -1;
    GLint attrUv = -1;

    int glesMajor = 3;
    int texW = 0;
    int texH = 0;
    int lastFilterMode = -1;
    int surfaceFailCount = 0;
    uint64_t failedWindowSeq = 0;
    bool initialized = false;
    bool permanentFallbackToCpu = false;
};

RgeGpuContext g_gpu;

GLuint rge_compile_shader(GLenum type, const char* src) {
    GLuint shader = glCreateShader(type);
    if (!shader) return 0;
    glShaderSource(shader, 1, &src, nullptr);
    glCompileShader(shader);
    GLint ok = GL_FALSE;
    glGetShaderiv(shader, GL_COMPILE_STATUS, &ok);
    if (!ok) {
        char logBuf[512];
        glGetShaderInfoLog(shader, sizeof(logBuf), nullptr, logBuf);
        LOGE("RGE v3.0 GPU shader compile failed (type=0x%x): %s", type, logBuf);
        glDeleteShader(shader);
        return 0;
    }
    return shader;
}

void rge_gpu_detach_surface() {
    if (g_gpu.display != EGL_NO_DISPLAY) {
        eglMakeCurrent(g_gpu.display, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    }
    if (g_gpu.surface != EGL_NO_SURFACE && g_gpu.display != EGL_NO_DISPLAY) {
        eglDestroySurface(g_gpu.display, g_gpu.surface);
        g_gpu.surface = EGL_NO_SURFACE;
    }
    if (g_gpu.boundWindow) {
        ANativeWindow_release(g_gpu.boundWindow);
        g_gpu.boundWindow = nullptr;
    }
    g_gpu.boundWindowSeq = 0;
}

void rge_gpu_shutdown() {
    if (g_gpu.display != EGL_NO_DISPLAY && g_gpu.context != EGL_NO_CONTEXT && g_gpu.surface != EGL_NO_SURFACE) {
        if (eglMakeCurrent(g_gpu.display, g_gpu.surface, g_gpu.surface, g_gpu.context)) {
            if (g_gpu.texture) { glDeleteTextures(1, &g_gpu.texture); g_gpu.texture = 0; }
            if (g_gpu.cursorTexture) { glDeleteTextures(1, &g_gpu.cursorTexture); g_gpu.cursorTexture = 0; }
            if (g_gpu.vbo) { glDeleteBuffers(1, &g_gpu.vbo); g_gpu.vbo = 0; }
            if (g_gpu.cursorVbo) { glDeleteBuffers(1, &g_gpu.cursorVbo); g_gpu.cursorVbo = 0; }
            if (g_gpu.vao && g_gpu.glesMajor >= 3) { glDeleteVertexArrays(1, &g_gpu.vao); g_gpu.vao = 0; }
            if (g_gpu.cursorVao && g_gpu.glesMajor >= 3) { glDeleteVertexArrays(1, &g_gpu.cursorVao); g_gpu.cursorVao = 0; }
            if (g_gpu.program) { glDeleteProgram(g_gpu.program); g_gpu.program = 0; }
        }
    }
    rge_gpu_detach_surface();
    if (g_gpu.context != EGL_NO_CONTEXT && g_gpu.display != EGL_NO_DISPLAY) {
        eglDestroyContext(g_gpu.display, g_gpu.context);
        g_gpu.context = EGL_NO_CONTEXT;
    }
    if (g_gpu.display != EGL_NO_DISPLAY) {
        eglTerminate(g_gpu.display);
        g_gpu.display = EGL_NO_DISPLAY;
    }
    g_gpu.config = nullptr;
    g_gpu.glesMajor = 3;
    g_gpu.texW = 0;
    g_gpu.texH = 0;
    g_gpu.cursorTexW = 0;
    g_gpu.cursorTexH = 0;
    g_gpu.lastFilterMode = -1;
    g_gpu.surfaceFailCount = 0;
    g_gpu.failedWindowSeq = 0;
    g_gpu.initialized = false;
    g_gpu.permanentFallbackToCpu = false;
    rge_gpu_active.store(false, std::memory_order_release);
}

bool rge_gpu_init_egl() {
    if (g_gpu.initialized) return true;
    if (g_gpu.permanentFallbackToCpu) return false;

    EGLDisplay dpy = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (dpy == EGL_NO_DISPLAY) {
        LOGW("RGE v3.0 GPU: eglGetDisplay failed; falling back to NEON");
        rge_set_renderer_label("RGE NEON (No EGL Display)");
        g_gpu.permanentFallbackToCpu = true;
        return false;
    }
    EGLint major = 0, minor = 0;
    if (!eglInitialize(dpy, &major, &minor)) {
        EGLint err = eglGetError();
        LOGW("RGE v3.0 GPU: eglInitialize failed (0x%x); falling back to NEON", err);
        rge_set_renderer_label("RGE NEON (EGL Init Failed)");
        g_gpu.permanentFallbackToCpu = true;
        return false;
    }

    // Explicitly bind OpenGL ES API per EGL 1.4 spec before config/context creation
    eglBindAPI(EGL_OPENGL_ES_API);

    // 4-tier EGLConfig search + scoring so Adreno 710 / Mali / Xclipse / PowerVR pick an exact
    // 8-bit RGBA_8888 / RGBX_8888 window config (never a mismatched 10-bit or MSAA config!)
    const EGLint cfgTier1[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_NONE
    };
    const EGLint cfgTier2[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
        EGL_NONE
    };
    const EGLint cfgTier3[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
        EGL_NONE
    };
    const EGLint cfgTier4[] = {
        EGL_SURFACE_TYPE, EGL_WINDOW_BIT,
        EGL_RENDERABLE_TYPE, EGL_OPENGL_ES2_BIT,
        EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8,
        EGL_NONE
    };
    const EGLint* tiers[4] = { cfgTier1, cfgTier2, cfgTier3, cfgTier4 };

    EGLConfig cfg = nullptr;
    int selectedTier = -1;
    EGLint chosenConfigId = 0;
    EGLint chosenVisualId = 0;

    for (int t = 0; t < 4 && !cfg; ++t) {
        EGLConfig candidates[32];
        EGLint numCfg = 0;
        if (!eglChooseConfig(dpy, tiers[t], candidates, 32, &numCfg) || numCfg < 1) {
            continue;
        }
        int bestScore = -10000;
        for (int i = 0; i < numCfg; ++i) {
            EGLint r = 0, g = 0, b = 0, a = 0, depth = 0, stencil = 0, samples = 0, visual = 0, cfgId = 0;
            eglGetConfigAttrib(dpy, candidates[i], EGL_RED_SIZE, &r);
            eglGetConfigAttrib(dpy, candidates[i], EGL_GREEN_SIZE, &g);
            eglGetConfigAttrib(dpy, candidates[i], EGL_BLUE_SIZE, &b);
            eglGetConfigAttrib(dpy, candidates[i], EGL_ALPHA_SIZE, &a);
            eglGetConfigAttrib(dpy, candidates[i], EGL_DEPTH_SIZE, &depth);
            eglGetConfigAttrib(dpy, candidates[i], EGL_STENCIL_SIZE, &stencil);
            eglGetConfigAttrib(dpy, candidates[i], EGL_SAMPLES, &samples);
            eglGetConfigAttrib(dpy, candidates[i], EGL_NATIVE_VISUAL_ID, &visual);
            eglGetConfigAttrib(dpy, candidates[i], EGL_CONFIG_ID, &cfgId);

            int score = 0;
            if (visual == WINDOW_FORMAT_RGBA_8888) score += 120;
            else if (visual == WINDOW_FORMAT_RGBX_8888) score += 90;
            if (r == 8 && g == 8 && b == 8) score += 60;
            else score -= 80; // Avoid 10-bit / 16-bit float configs for 8-bit VM framebuffer
            if (a == 8) score += 20;
            if (samples == 0) score += 25;
            if (depth == 0 && stencil == 0) score += 15;

            if (score > bestScore) {
                bestScore = score;
                cfg = candidates[i];
                selectedTier = t;
                chosenConfigId = cfgId;
                chosenVisualId = visual;
            }
        }
    }
    if (!cfg) {
        EGLint err = eglGetError();
        LOGW("RGE v3.0 GPU: all 4 eglChooseConfig tiers failed (0x%x); falling back to NEON", err);
        rge_set_renderer_label("RGE NEON (No EGL Config)");
        eglTerminate(dpy);
        g_gpu.permanentFallbackToCpu = true;
        return false;
    }

    // Always attempt OpenGL ES 3.0 context first (even on ES2-advertised configs), then ES 2.0 fallback
    int chosenGles = 3;
    const EGLint ctxEs3[] = { EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE };
    EGLContext ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctxEs3);
    if (ctx == EGL_NO_CONTEXT) {
        chosenGles = 2;
        const EGLint ctxEs2[] = { EGL_CONTEXT_CLIENT_VERSION, 2, EGL_NONE };
        ctx = eglCreateContext(dpy, cfg, EGL_NO_CONTEXT, ctxEs2);
    }
    if (ctx == EGL_NO_CONTEXT) {
        EGLint err = eglGetError();
        LOGW("RGE v3.0 GPU: eglCreateContext (GLES3 & GLES2) failed (0x%x); falling back to NEON", err);
        rge_set_renderer_label("RGE NEON (No GLES Context)");
        eglTerminate(dpy);
        g_gpu.permanentFallbackToCpu = true;
        return false;
    }

    const char* eglVendor = eglQueryString(dpy, EGL_VENDOR);
    g_gpu.display = dpy;
    g_gpu.config = cfg;
    g_gpu.context = ctx;
    g_gpu.glesMajor = chosenGles;
    g_gpu.initialized = true;
    LOGI("RGE v3.0 GPU: EGL %d.%d (vendor='%s') + OpenGL ES %d.0 context initialized (tier=%d, cfgId=%d, visualId=%d)",
         major, minor, eglVendor ? eglVendor : "unknown", chosenGles, selectedTier + 1, chosenConfigId, chosenVisualId);
    return true;
}

bool rge_gpu_init_gl_resources() {
    if (g_gpu.program != 0 && g_gpu.texture != 0) return true;

    const char* vsSrc = (g_gpu.glesMajor >= 3) ? RGE_VERT_SRC : RGE_VERT_ES2_SRC;
    const char* fsSrc = (g_gpu.glesMajor >= 3) ? RGE_FRAG_SRC : RGE_FRAG_ES2_SRC;

    GLuint vs = rge_compile_shader(GL_VERTEX_SHADER, vsSrc);
    GLuint fs = rge_compile_shader(GL_FRAGMENT_SHADER, fsSrc);
    if (!vs || !fs) {
        if (vs) glDeleteShader(vs);
        if (fs) glDeleteShader(fs);
        return false;
    }

    GLuint prog = glCreateProgram();
    glAttachShader(prog, vs);
    glAttachShader(prog, fs);
    glLinkProgram(prog);
    glDeleteShader(vs);
    glDeleteShader(fs);

    GLint linked = GL_FALSE;
    glGetProgramiv(prog, GL_LINK_STATUS, &linked);
    if (!linked) {
        char logBuf[512];
        glGetProgramInfoLog(prog, sizeof(logBuf), nullptr, logBuf);
        LOGE("RGE v3.0 GPU program link failed: %s", logBuf);
        glDeleteProgram(prog);
        return false;
    }

    g_gpu.program = prog;
    g_gpu.locTex = glGetUniformLocation(prog, "uTex");
    g_gpu.locTexSize = glGetUniformLocation(prog, "uTexSize");
    g_gpu.locShaderMode = glGetUniformLocation(prog, "uShaderMode");
    g_gpu.locAlphaMode = glGetUniformLocation(prog, "uAlphaMode");

    static const GLfloat quadVerts[] = {
        -1.0f, -1.0f, 0.0f, 1.0f,
         1.0f, -1.0f, 1.0f, 1.0f,
        -1.0f,  1.0f, 0.0f, 0.0f,
         1.0f,  1.0f, 1.0f, 0.0f
    };

    glGenBuffers(1, &g_gpu.vbo);
    glBindBuffer(GL_ARRAY_BUFFER, g_gpu.vbo);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quadVerts), quadVerts, GL_STATIC_DRAW);

    glGenBuffers(1, &g_gpu.cursorVbo);
    glBindBuffer(GL_ARRAY_BUFFER, g_gpu.cursorVbo);
    glBufferData(GL_ARRAY_BUFFER, sizeof(quadVerts), quadVerts, GL_DYNAMIC_DRAW);

    if (g_gpu.glesMajor >= 3) {
        glGenVertexArrays(1, &g_gpu.vao);
        glBindVertexArray(g_gpu.vao);
        glBindBuffer(GL_ARRAY_BUFFER, g_gpu.vbo);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(0));
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(2 * sizeof(GLfloat)));

        glGenVertexArrays(1, &g_gpu.cursorVao);
        glBindVertexArray(g_gpu.cursorVao);
        glBindBuffer(GL_ARRAY_BUFFER, g_gpu.cursorVbo);
        glEnableVertexAttribArray(0);
        glVertexAttribPointer(0, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(0));
        glEnableVertexAttribArray(1);
        glVertexAttribPointer(1, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(2 * sizeof(GLfloat)));
        glBindVertexArray(0);
    } else {
        g_gpu.attrPos = glGetAttribLocation(prog, "aPos");
        g_gpu.attrUv = glGetAttribLocation(prog, "aUv");
    }
    glBindBuffer(GL_ARRAY_BUFFER, 0);

    glGenTextures(1, &g_gpu.texture);
    glBindTexture(GL_TEXTURE_2D, g_gpu.texture);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR);
    g_gpu.lastFilterMode = 0;

    glGenTextures(1, &g_gpu.cursorTexture);
    glBindTexture(GL_TEXTURE_2D, g_gpu.cursorTexture);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_NEAREST);
    glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_NEAREST);
    g_gpu.cursorTexW = 0;
    g_gpu.cursorTexH = 0;
    rge_cursor_dirty.store(true, std::memory_order_release);

    const char* glVendor = reinterpret_cast<const char*>(glGetString(GL_VENDOR));
    const char* glRenderer = reinterpret_cast<const char*>(glGetString(GL_RENDERER));
    const char* glVersion = reinterpret_cast<const char*>(glGetString(GL_VERSION));
    if (glRenderer && glRenderer[0] != '\0') {
        char labelBuf[128];
        std::snprintf(labelBuf, sizeof(labelBuf), "%s (GLES %d.0)", glRenderer, g_gpu.glesMajor);
        rge_set_renderer_label(labelBuf);
    } else {
        rge_set_renderer_label(g_gpu.glesMajor >= 3 ? "OpenGL ES 3.0 GPU" : "OpenGL ES 2.0 GPU");
    }
    LOGI("RGE v3.0 GPU resources ready: vendor='%s' renderer='%s' version='%s' (GLES %d.0, VBO quad)",
         glVendor ? glVendor : "unknown",
         glRenderer ? glRenderer : "unknown",
         glVersion ? glVersion : "unknown",
         g_gpu.glesMajor);
    return true;
}

bool rge_gpu_ensure_surface(ANativeWindow* window, uint64_t seq) {
    if (!window) {
        rge_gpu_detach_surface();
        rge_gpu_active.store(false, std::memory_order_release);
        return false;
    }
    if (g_gpu.failedWindowSeq != 0 && g_gpu.failedWindowSeq == seq && g_gpu.surfaceFailCount >= 3) {
        return false;
    }
    if (!rge_gpu_init_egl()) {
        return false;
    }

    if (g_gpu.surface != EGL_NO_SURFACE && g_gpu.boundWindow == window && g_gpu.boundWindowSeq == seq) {
        return true;
    }

    rge_gpu_detach_surface();

    // Match the Android Surface buffer visual to our scored EGLConfig before eglCreateWindowSurface
    EGLint nativeVisualId = 0;
    if (eglGetConfigAttrib(g_gpu.display, g_gpu.config, EGL_NATIVE_VISUAL_ID, &nativeVisualId) &&
        nativeVisualId != 0) {
        ANativeWindow_setBuffersGeometry(window, 0, 0, nativeVisualId);
    }

    EGLSurface surf = eglCreateWindowSurface(g_gpu.display, g_gpu.config, window, nullptr);
    if (surf == EGL_NO_SURFACE) {
        // Retry once without visual override in case SurfaceHolder already locked format
        surf = eglCreateWindowSurface(g_gpu.display, g_gpu.config, window, nullptr);
    }
    if (surf == EGL_NO_SURFACE) {
        EGLint err = eglGetError();
        LOGW("RGE v3.0 GPU: eglCreateWindowSurface failed (0x%x, attempt=%d)", err, g_gpu.surfaceFailCount + 1);
        g_gpu.failedWindowSeq = seq;
        g_gpu.surfaceFailCount++;
        rge_gpu_active.store(false, std::memory_order_release);
        return false;
    }

    if (!eglMakeCurrent(g_gpu.display, surf, surf, g_gpu.context)) {
        EGLint err = eglGetError();
        LOGW("RGE v3.0 GPU: eglMakeCurrent failed (0x%x)", err);
        eglDestroySurface(g_gpu.display, surf);
        g_gpu.failedWindowSeq = seq;
        g_gpu.surfaceFailCount++;
        rge_gpu_active.store(false, std::memory_order_release);
        return false;
    }

    // Disable EGL blocking vsync wait; rge_render_worker already performs adaptive frame pacing.
    eglSwapInterval(g_gpu.display, 0);

    ANativeWindow_acquire(window);
    g_gpu.boundWindow = window;
    g_gpu.boundWindowSeq = seq;
    g_gpu.surface = surf;
    g_gpu.surfaceFailCount = 0;
    g_gpu.failedWindowSeq = 0;

    if (!rge_gpu_init_gl_resources()) {
        rge_gpu_shutdown();
        g_gpu.permanentFallbackToCpu = true;
        return false;
    }

    // Do NOT mark rge_gpu_active = true yet — only set true after eglSwapBuffers actually succeeds!
    rge_mark_full_dirty();
    return true;
}

// ---------------- QEMU main-loop callbacks (lock-free / ultra-fast) ----------------

void rge_dpy_gfx_update(void*, int x, int y, int w, int h) {
    if (!rge_running.load(std::memory_order_relaxed)) {
        return;
    }
    // Pure lock-free atomic dirty-rect & generation bump — never blocks QEMU's BQL!
    rge_accumulate_dirty_rect(x, y, w, h);
    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_generation.fetch_add(1, std::memory_order_release);
    rge_wake_render_if_sleeping();
}

void rge_dpy_gfx_switch(void*, void* new_surface) {
    int newW = 0;
    int newH = 0;
    uint32_t newFmt = 0u;
    int newStride = 0;
    pthread_mutex_lock(&rge_surface_mutex);
    rge_surface = new_surface;
    if (new_surface) {
        const uint8_t* data = nullptr;
        if (!rge_surface_info_locked(&newW, &newH, &newStride, &data, &newFmt)) {
            newW = 0;
            newH = 0;
        }
    }
    pthread_mutex_unlock(&rge_surface_mutex);

    if (newW > 0 && newH > 0) {
        LOGI("RGE mode switch -> %dx%d (stride=%d, pixman_fmt=0x%08x)", newW, newH, newStride, newFmt);
    }

    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_cached_width.store(newW, std::memory_order_relaxed);
    rge_cached_height.store(newH, std::memory_order_relaxed);
    rge_mark_full_dirty();
    rge_window_dirty.store(true, std::memory_order_release);
    rge_generation.fetch_add(1, std::memory_order_release);
    if (rge_running.load(std::memory_order_relaxed)) {
        rge_wake_render_force();
    }
}

bool rge_dpy_gfx_check_format(void*, uint32_t format) {
    // Prefer zero-copy 32-bit XRGB/ARGB when adapters negotiate format, while
    // rge_acquire_bgrx32_locked transparently converts 16/15/24/8-bit surfaces
    // when adapters (e.g. VMware SVGA-II, Cirrus, guestmem VGA) switch directly.
    return format == PIXMAN_X8R8G8B8 || format == PIXMAN_A8R8G8B8;
}

void rge_dpy_mouse_set(void*, int x, int y, int on) {
    rge_cursor_x.store(x, std::memory_order_relaxed);
    rge_cursor_y.store(y, std::memory_order_relaxed);
    rge_cursor_visible.store(on != 0, std::memory_order_release);
    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_generation.fetch_add(1, std::memory_order_release);
    rge_wake_render_if_sleeping();
}

void rge_dpy_cursor_define(void*, void* cursorPtr) {
    if (!cursorPtr) {
        pthread_mutex_lock(&rge_cursor_mutex);
        rge_cursor_w = 0;
        rge_cursor_h = 0;
        rge_cursor_argb.clear();
        pthread_mutex_unlock(&rge_cursor_mutex);
        rge_cursor_visible.store(false, std::memory_order_release);
        rge_cursor_dirty.store(true, std::memory_order_release);
        rge_generation.fetch_add(1, std::memory_order_release);
        rge_wake_render_if_sleeping();
        return;
    }

    const auto* cur = reinterpret_cast<const RgeQemuCursor*>(cursorPtr);
    const int cw = static_cast<int>(cur->width);
    const int ch = static_cast<int>(cur->height);
    if (cw <= 0 || ch <= 0 || cw > 512 || ch > 512) {
        return;
    }

    pthread_mutex_lock(&rge_cursor_mutex);
    rge_cursor_w = cw;
    rge_cursor_h = ch;
    rge_cursor_hot_x = cur->hot_x;
    rge_cursor_hot_y = cur->hot_y;
    const size_t count = static_cast<size_t>(cw) * static_cast<size_t>(ch);
    rge_cursor_argb.assign(cur->data, cur->data + count);
    pthread_mutex_unlock(&rge_cursor_mutex);

    rge_cursor_dirty.store(true, std::memory_order_release);
    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    rge_generation.fetch_add(1, std::memory_order_release);
    rge_wake_render_if_sleeping();
}

RgeDisplayChangeListenerOps rge_ops = {
    RGE_NAME,
    nullptr,
    rge_dpy_gfx_update,
    rge_dpy_gfx_switch,
    rge_dpy_gfx_check_format,
    nullptr,
    nullptr,
    nullptr,
    rge_dpy_mouse_set,
    rge_dpy_cursor_define,
    {}
};

RgeDisplayChangeListener rge_dcl = {};

void rge_timer_cb(void*) {
    if (!rge_running.load(std::memory_order_relaxed) ||
        !rge_timer_armed.load(std::memory_order_acquire)) {
        return;
    }
    if (rge_console && fn_hw_update) {
        fn_hw_update(rge_console);
    }
    if (rge_timer_armed.load(std::memory_order_acquire) && fn_timer_mod && fn_clock_get_ns) {
        int64_t now_ms = fn_clock_get_ns(QEMU_CLOCK_REALTIME) / SCALE_MS;
        int baseInterval = std::max(8, rge_interval_ms.load(std::memory_order_relaxed));
        int64_t lastAct = rge_last_activity_ms.load(std::memory_order_relaxed);
        int64_t idleMs = (lastAct > 0) ? (monotonic_ms() - lastAct) : 0;
        int effectiveInterval = (idleMs > 600) ? std::max(baseInterval, 125) : baseInterval;
        rge_in_idle_mode.store(effectiveInterval > baseInterval, std::memory_order_relaxed);
        fn_timer_mod(rge_timer_storage, now_ms + effectiveInterval);
    }
}

void* rge_find_graphic_console() {
    if (!fn_lookup_by_index) return nullptr;
    for (unsigned int i = 0; i < 8; i++) {
        void* con = fn_lookup_by_index(i);
        if (!con) break;
        if (!fn_is_graphic || fn_is_graphic(con)) {
            return con;
        }
    }
    return nullptr;
}

// Runs on QEMU's main loop thread with the BQL held.
void rge_setup_bh_cb(void*) {
    if (rge_registered.load() || !rge_running.load()) {
        return;
    }

    void* con = rge_find_graphic_console();
    if (!con) {
        return;
    }

    rge_console = con;
    std::memset(&rge_dcl, 0, sizeof(rge_dcl));
    rge_dcl.con = con;
    rge_dcl.ops = &rge_ops;

    fn_register_listener(con, &rge_dcl, &rge_ops);

    if (fn_console_surface) {
        void* s = fn_console_surface(con);
        int w = 0, h = 0, stride = 0;
        const uint8_t* data = nullptr;
        pthread_mutex_lock(&rge_surface_mutex);
        if (s) {
            rge_surface = s;
            if (!rge_surface_info_locked(&w, &h, &stride, &data)) {
                w = 0;
                h = 0;
            }
        }
        pthread_mutex_unlock(&rge_surface_mutex);
        rge_cached_width.store(w, std::memory_order_relaxed);
        rge_cached_height.store(h, std::memory_order_relaxed);
    }

    if (fn_timer_init_full && fn_timer_mod && fn_clock_get_ns) {
        std::memset(rge_timer_storage, 0, sizeof(rge_timer_storage));
        fn_timer_init_full(rge_timer_storage, nullptr, QEMU_CLOCK_REALTIME, SCALE_MS, 0,
                           rge_timer_cb, nullptr);
        int64_t now_ms = fn_clock_get_ns(QEMU_CLOCK_REALTIME) / SCALE_MS;
        rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
        rge_in_idle_mode.store(false, std::memory_order_relaxed);
        fn_timer_mod(rge_timer_storage, now_ms + rge_interval_ms.load());
        rge_timer_armed.store(true, std::memory_order_release);
    }

    rge_registered.store(true);
    rge_mark_full_dirty();
    rge_window_dirty.store(true, std::memory_order_release);
    rge_wake_render_force();
    LOGI("RGE v3.0 GPU listener + %d ms refresh timer registered on QEMU main loop (console=%p)",
         rge_interval_ms.load(), con);
}

// ---------------- Setup thread: schedules the BH safely ----------------

void* rge_setup_worker(void*) {
    while (rge_running.load() && fn_get_aio_context && fn_get_aio_context() == nullptr) {
        usleep(10000);
    }
    if (!rge_running.load()) return nullptr;

    rge_bh = fn_bh_new_full(rge_setup_bh_cb, nullptr, RGE_NAME, nullptr);
    if (!rge_bh) {
        LOGE("RGE: qemu_bh_new_full failed");
        return nullptr;
    }

    while (rge_running.load() && !rge_registered.load()) {
        fn_bh_schedule(rge_bh);
        usleep(50000);
    }
    LOGI("RGE v3.0 setup worker finished (registered=%d)", rge_registered.load() ? 1 : 0);
    return nullptr;
}

// ---------------- Render Frame Path A: RGE v3.0 OpenGL ES 3.0 GPU ----------------

bool rge_render_frame_gpu(ANativeWindow* window, uint64_t seq) {
    if (!rge_gpu_ensure_surface(window, seq)) {
        return false;
    }

    bool uploadedOrReady = false;
    int curW = 0, curH = 0, stride = 0;
    const uint8_t* data = nullptr;

    // Consume accumulated dirty bounds before locking surface
    bool fullDirty = rge_full_dirty.exchange(false, std::memory_order_acq_rel);
    int dx0 = rge_dirty_x0.exchange(INT_MAX, std::memory_order_acq_rel);
    int dy0 = rge_dirty_y0.exchange(INT_MAX, std::memory_order_acq_rel);
    int dx1 = rge_dirty_x1.exchange(0, std::memory_order_acq_rel);
    int dy1 = rge_dirty_y1.exchange(0, std::memory_order_acq_rel);

    bool converted = false;
    pthread_mutex_lock(&rge_surface_mutex);
    if (rge_acquire_bgrx32_locked(&curW, &curH, &stride, &data, &converted) &&
        (stride % 4) == 0 && stride >= curW * 4) {
        rge_cached_width.store(curW, std::memory_order_relaxed);
        rge_cached_height.store(curH, std::memory_order_relaxed);

        glActiveTexture(GL_TEXTURE0);
        glBindTexture(GL_TEXTURE_2D, g_gpu.texture);
        glPixelStorei(GL_UNPACK_ALIGNMENT, 4);

        if (g_gpu.glesMajor >= 3) {
            glPixelStorei(GL_UNPACK_ROW_LENGTH, stride / 4);
            if (curW != g_gpu.texW || curH != g_gpu.texH) {
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA8, curW, curH, 0, GL_RGBA, GL_UNSIGNED_BYTE, data);
                g_gpu.texW = curW;
                g_gpu.texH = curH;
                LOGI("RGE v3.0 GPU texture allocated -> %dx%d (stride=%d, converted=%d)",
                     curW, curH, stride, converted ? 1 : 0);
            } else if (fullDirty || converted || dx0 > dx1 || dy0 > dy1) {
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, curW, curH, GL_RGBA, GL_UNSIGNED_BYTE, data);
            } else {
                int cx0 = std::max(0, std::min(dx0, curW - 1));
                int cy0 = std::max(0, std::min(dy0, curH - 1));
                int cx1 = std::max(cx0 + 1, std::min(dx1, curW));
                int cy1 = std::max(cy0 + 1, std::min(dy1, curH));
                int dw = cx1 - cx0;
                int dh = cy1 - cy0;
                const uint8_t* subPtr = data + static_cast<size_t>(cy0) * static_cast<size_t>(stride)
                                             + static_cast<size_t>(cx0) * 4u;
                glTexSubImage2D(GL_TEXTURE_2D, 0, cx0, cy0, dw, dh, GL_RGBA, GL_UNSIGNED_BYTE, subPtr);
            }
            glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
        } else {
            // OpenGL ES 2.0 path (no GL_UNPACK_ROW_LENGTH core): upload packed rows cleanly
            if (curW != g_gpu.texW || curH != g_gpu.texH) {
                glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, curW, curH, 0, GL_RGBA, GL_UNSIGNED_BYTE,
                             (stride == curW * 4) ? data : nullptr);
                g_gpu.texW = curW;
                g_gpu.texH = curH;
                if (stride != curW * 4) {
                    for (int y = 0; y < curH; ++y) {
                        glTexSubImage2D(GL_TEXTURE_2D, 0, 0, y, curW, 1, GL_RGBA, GL_UNSIGNED_BYTE,
                                        data + static_cast<size_t>(y) * static_cast<size_t>(stride));
                    }
                }
            } else if (stride == curW * 4) {
                glTexSubImage2D(GL_TEXTURE_2D, 0, 0, 0, curW, curH, GL_RGBA, GL_UNSIGNED_BYTE, data);
            } else {
                for (int y = 0; y < curH; ++y) {
                    glTexSubImage2D(GL_TEXTURE_2D, 0, 0, y, curW, 1, GL_RGBA, GL_UNSIGNED_BYTE,
                                    data + static_cast<size_t>(y) * static_cast<size_t>(stride));
                }
            }
        }
        uploadedOrReady = true;
    } else if (g_gpu.texW > 0 && g_gpu.texH > 0) {
        // Still allow shader-only redraw if texture already has a valid frame
        uploadedOrReady = true;
    }
    pthread_mutex_unlock(&rge_surface_mutex);

    if (!uploadedOrReady || g_gpu.texW <= 0 || g_gpu.texH <= 0) {
        return false;
    }

    EGLint surfW = 0, surfH = 0;
    eglQuerySurface(g_gpu.display, g_gpu.surface, EGL_WIDTH, &surfW);
    eglQuerySurface(g_gpu.display, g_gpu.surface, EGL_HEIGHT, &surfH);
    if (surfW <= 0 || surfH <= 0) {
        surfW = ANativeWindow_getWidth(window);
        surfH = ANativeWindow_getHeight(window);
    }
    if (surfW <= 0 || surfH <= 0) {
        return false;
    }

    int shaderMode = rge_shader_mode.load(std::memory_order_relaxed);
    if (shaderMode < 0 || shaderMode > 5) shaderMode = 0;
    int desiredFilter = (shaderMode == 2) ? 1 : 0; // 1 = GL_NEAREST (Pixel-Perfect), 0 = GL_LINEAR
    if (desiredFilter != g_gpu.lastFilterMode) {
        GLint glFilter = (desiredFilter == 1) ? GL_NEAREST : GL_LINEAR;
        glBindTexture(GL_TEXTURE_2D, g_gpu.texture);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, glFilter);
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, glFilter);
        g_gpu.lastFilterMode = desiredFilter;
    }

    glViewport(0, 0, surfW, surfH);
    glUseProgram(g_gpu.program);
    if (g_gpu.glesMajor >= 3) {
        glBindVertexArray(g_gpu.vao);
    } else {
        glBindBuffer(GL_ARRAY_BUFFER, g_gpu.vbo);
        if (g_gpu.attrPos >= 0) {
            glEnableVertexAttribArray(g_gpu.attrPos);
            glVertexAttribPointer(g_gpu.attrPos, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(0));
        }
        if (g_gpu.attrUv >= 0) {
            glEnableVertexAttribArray(g_gpu.attrUv);
            glVertexAttribPointer(g_gpu.attrUv, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(2 * sizeof(GLfloat)));
        }
    }
    glActiveTexture(GL_TEXTURE0);
    glBindTexture(GL_TEXTURE_2D, g_gpu.texture);
    glUniform1i(g_gpu.locTex, 0);
    glUniform2f(g_gpu.locTexSize, static_cast<float>(g_gpu.texW), static_cast<float>(g_gpu.texH));
    glUniform1i(g_gpu.locShaderMode, shaderMode);
    if (g_gpu.locAlphaMode >= 0) {
        glUniform1i(g_gpu.locAlphaMode, 0);
    }

    glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);

    // Composite hardware cursor sprite (VMware SVGA-II, Cirrus, QXL, VirtIO VGA) if active
    if (rge_cursor_visible.load(std::memory_order_acquire) && g_gpu.cursorTexture != 0) {
        int cw = 0, ch = 0, hotX = 0, hotY = 0;
        bool needUpload = rge_cursor_dirty.exchange(false, std::memory_order_acq_rel);
        pthread_mutex_lock(&rge_cursor_mutex);
        cw = rge_cursor_w;
        ch = rge_cursor_h;
        hotX = rge_cursor_hot_x;
        hotY = rge_cursor_hot_y;
        if (cw > 0 && ch > 0 && static_cast<size_t>(cw * ch) <= rge_cursor_argb.size()) {
            if (needUpload || cw != g_gpu.cursorTexW || ch != g_gpu.cursorTexH) {
                glActiveTexture(GL_TEXTURE0);
                glBindTexture(GL_TEXTURE_2D, g_gpu.cursorTexture);
                glPixelStorei(GL_UNPACK_ALIGNMENT, 4);
                if (g_gpu.glesMajor >= 3) {
                    glPixelStorei(GL_UNPACK_ROW_LENGTH, 0);
                }
                glTexImage2D(GL_TEXTURE_2D, 0,
                             (g_gpu.glesMajor >= 3) ? GL_RGBA8 : GL_RGBA,
                             cw, ch, 0, GL_RGBA, GL_UNSIGNED_BYTE, rge_cursor_argb.data());
                g_gpu.cursorTexW = cw;
                g_gpu.cursorTexH = ch;
            }
        } else {
            cw = 0;
            ch = 0;
        }
        pthread_mutex_unlock(&rge_cursor_mutex);

        if (cw > 0 && ch > 0 && g_gpu.cursorTexW > 0 && g_gpu.cursorTexH > 0) {
            const float cx = static_cast<float>(rge_cursor_x.load(std::memory_order_relaxed) - hotX);
            const float cy = static_cast<float>(rge_cursor_y.load(std::memory_order_relaxed) - hotY);
            const float tw = static_cast<float>(g_gpu.texW);
            const float th = static_cast<float>(g_gpu.texH);
            const float x0 = (cx / tw) * 2.0f - 1.0f;
            const float x1 = ((cx + static_cast<float>(cw)) / tw) * 2.0f - 1.0f;
            const float y1 = 1.0f - (cy / th) * 2.0f;
            const float y0 = 1.0f - ((cy + static_cast<float>(ch)) / th) * 2.0f;

            const GLfloat curVerts[] = {
                x0, y0, 0.0f, 1.0f,
                x1, y0, 1.0f, 1.0f,
                x0, y1, 0.0f, 0.0f,
                x1, y1, 1.0f, 0.0f
            };

            glBindBuffer(GL_ARRAY_BUFFER, g_gpu.cursorVbo);
            glBufferSubData(GL_ARRAY_BUFFER, 0, sizeof(curVerts), curVerts);
            if (g_gpu.glesMajor >= 3) {
                glBindVertexArray(g_gpu.cursorVao);
            } else {
                if (g_gpu.attrPos >= 0) {
                    glEnableVertexAttribArray(g_gpu.attrPos);
                    glVertexAttribPointer(g_gpu.attrPos, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(0));
                }
                if (g_gpu.attrUv >= 0) {
                    glEnableVertexAttribArray(g_gpu.attrUv);
                    glVertexAttribPointer(g_gpu.attrUv, 2, GL_FLOAT, GL_FALSE, 4 * sizeof(GLfloat), reinterpret_cast<void*>(2 * sizeof(GLfloat)));
                }
            }

            glActiveTexture(GL_TEXTURE0);
            glBindTexture(GL_TEXTURE_2D, g_gpu.cursorTexture);
            glUniform1i(g_gpu.locShaderMode, 0);
            if (g_gpu.locAlphaMode >= 0) {
                glUniform1i(g_gpu.locAlphaMode, 1);
            }
            glEnable(GL_BLEND);
            glBlendFunc(GL_SRC_ALPHA, GL_ONE_MINUS_SRC_ALPHA);
            glDrawArrays(GL_TRIANGLE_STRIP, 0, 4);
            glDisable(GL_BLEND);
            glBindBuffer(GL_ARRAY_BUFFER, 0);
        }
    }

    if (g_gpu.glesMajor < 3) {
        if (g_gpu.attrPos >= 0) glDisableVertexAttribArray(g_gpu.attrPos);
        if (g_gpu.attrUv >= 0) glDisableVertexAttribArray(g_gpu.attrUv);
        glBindBuffer(GL_ARRAY_BUFFER, 0);
    }

    if (!eglSwapBuffers(g_gpu.display, g_gpu.surface)) {
        EGLint err = eglGetError();
        if (err == EGL_BAD_SURFACE || err == EGL_CONTEXT_LOST) {
            LOGW("RGE v3.0 GPU: eglSwapBuffers error 0x%x; detaching surface for clean rebuild", err);
            rge_gpu_detach_surface();
            rge_gpu_active.store(false, std::memory_order_release);
            rge_window_dirty.store(true, std::memory_order_release);
        }
        return false;
    }

    uint64_t swaps = rge_gpu_swap_count.fetch_add(1, std::memory_order_relaxed) + 1;
    if (!rge_gpu_active.exchange(true, std::memory_order_acq_rel)) {
        char rname[128];
        redbox_rge_get_renderer_name(rname, sizeof(rname));
        LOGI("RGE v3.0 GPU VERIFIED ACTIVE: first real eglSwapBuffers succeeded on '%s' (%dx%d -> %dx%d)",
             rname, g_gpu.texW, g_gpu.texH, surfW, surfH);
    } else if (swaps == 60) {
        LOGI("RGE v3.0 GPU sustained hardware presentation verified (60 EGL frames swapped)");
    }

    rge_window_dirty.store(false, std::memory_order_release);
    rge_shader_dirty.store(false, std::memory_order_release);
    return true;
}

// ---------------- Render Frame Path B: RGE v2.2 NEON CPU Fallback ----------------

bool rge_render_frame_neon(ANativeWindow* window, int lastWinW, int lastWinH) {
    rge_gpu_active.store(false, std::memory_order_release);
    rge_set_renderer_label("RGE v2.2 NEON CPU");

    int sw = rge_cached_width.load(std::memory_order_relaxed);
    int sh = rge_cached_height.load(std::memory_order_relaxed);
    if (sw <= 0 || sh <= 0) {
        int stride = 0;
        const uint8_t* data = nullptr;
        pthread_mutex_lock(&rge_surface_mutex);
        bool ok = rge_surface_info_locked(&sw, &sh, &stride, &data);
        pthread_mutex_unlock(&rge_surface_mutex);
        if (!ok) {
            return false;
        }
        rge_cached_width.store(sw, std::memory_order_relaxed);
        rge_cached_height.store(sh, std::memory_order_relaxed);
    }

    bool geometryChanged = rge_window_dirty.load(std::memory_order_acquire) ||
                           sw != lastWinW || sh != lastWinH;
    if (geometryChanged) {
        ANativeWindow_setBuffersGeometry(window, sw, sh, WINDOW_FORMAT_RGBX_8888);
        pthread_mutex_lock(&rge_window_mutex);
        if (rge_native_window == window) {
            rge_window_w = sw;
            rge_window_h = sh;
            rge_window_dirty.store(false, std::memory_order_release);
        }
        pthread_mutex_unlock(&rge_window_mutex);
        LOGI("RGE NEON fallback window geometry -> %dx%d", sw, sh);
    }

    ANativeWindow_Buffer buffer;
    int lockResult = ANativeWindow_lock(window, &buffer, nullptr);
    if (lockResult != 0) {
        static int failures = 0;
        if ((failures++ % 120) == 0) {
            LOGW("RGE ANativeWindow_lock failed: %d", lockResult);
        }
        usleep(12000);
        return false;
    }

    bool blitted = false;
    int curW = 0, curH = 0, stride = 0;
    const uint8_t* data = nullptr;
    pthread_mutex_lock(&rge_surface_mutex);
    if (rge_acquire_bgrx32_locked(&curW, &curH, &stride, &data, nullptr)) {
        if (buffer.bits != nullptr && buffer.width > 0 && buffer.height > 0 && buffer.stride > 0) {
            const int copyW = std::min(std::min(curW, buffer.width),
                                       std::min(stride / 4, buffer.stride));
            const int copyH = std::min(curH, buffer.height);
            if (copyW > 0 && copyH > 0) {
                uint8_t* dst = reinterpret_cast<uint8_t*>(buffer.bits);
                const size_t dstStride = static_cast<size_t>(buffer.stride) * 4u;
                for (int y = 0; y < copyH; ++y) {
                    convert_bgrx_to_rgba_row(
                            data + static_cast<size_t>(y) * static_cast<size_t>(stride),
                            dst + static_cast<size_t>(y) * dstStride,
                            copyW
                    );
                }
                rge_blend_cursor_onto_rgba(dst, dstStride, copyW, copyH);
                blitted = true;
            }
        }
    }
    pthread_mutex_unlock(&rge_surface_mutex);

    ANativeWindow_unlockAndPost(window);
    return blitted;
}

bool rge_render_frame() {
    ANativeWindow* window = nullptr;
    int lastWinW = 0;
    int lastWinH = 0;
    uint64_t seq = 0;

    pthread_mutex_lock(&rge_window_mutex);
    if (rge_native_window) {
        window = rge_native_window;
        ANativeWindow_acquire(window);
        lastWinW = rge_window_w;
        lastWinH = rge_window_h;
        seq = rge_window_seq.load(std::memory_order_acquire);
    }
    pthread_mutex_unlock(&rge_window_mutex);

    if (!window) {
        if (g_gpu.surface != EGL_NO_SURFACE) {
            rge_gpu_detach_surface();
        }
        return false;
    }

    bool presented = false;
    if (rge_gpu_enabled.load(std::memory_order_relaxed) && !g_gpu.permanentFallbackToCpu) {
        presented = rge_render_frame_gpu(window, seq);
        if (!presented && (g_gpu.permanentFallbackToCpu || (g_gpu.failedWindowSeq == seq && g_gpu.surfaceFailCount >= 3))) {
            presented = rge_render_frame_neon(window, lastWinW, lastWinH);
        }
    } else {
        if (g_gpu.surface != EGL_NO_SURFACE) {
            rge_gpu_detach_surface();
        }
        presented = rge_render_frame_neon(window, lastWinW, lastWinH);
    }

    ANativeWindow_release(window);
    return presented;
}

void* rge_render_worker(void*) {
    setpriority(PRIO_PROCESS, 0, 2);
    LOGI("RGE v3.0 GPU render thread started (EGL/GLES 3.0 + dirty-rect + shaders)");

    uint64_t lastGen = 0;
    int fpsFrames = 0;
    int64_t fpsWindowStart = monotonic_ms();
    int64_t lastPresentMs = 0;

    while (rge_running.load(std::memory_order_relaxed)) {
        // Honor synchronous surface-detach requests immediately so old EGLSurface is destroyed
        // before Android releases or swaps the BufferQueue producer!
        if (rge_detach_requested.load(std::memory_order_acquire)) {
            rge_gpu_detach_surface();
            rge_gpu_active.store(false, std::memory_order_release);
            pthread_mutex_lock(&rge_detach_mutex);
            rge_detach_requested.store(false, std::memory_order_release);
            rge_detach_ack = true;
            pthread_cond_broadcast(&rge_detach_cond);
            pthread_mutex_unlock(&rge_detach_mutex);
            continue;
        }

        int64_t nowMs = monotonic_ms();
        if (nowMs - fpsWindowStart >= 1000) {
            int measured = static_cast<int>((fpsFrames * 1000LL) / std::max<int64_t>(1, nowMs - fpsWindowStart));
            rge_measured_fps.store(measured, std::memory_order_relaxed);
            fpsFrames = 0;
            fpsWindowStart = nowMs;
        }

        uint64_t gen = rge_generation.load(std::memory_order_acquire);
        bool winDirty = rge_window_dirty.load(std::memory_order_acquire);
        bool shaderDirty = rge_shader_dirty.load(std::memory_order_acquire);

        if (gen == lastGen && !winDirty && !shaderDirty && !rge_detach_requested.load(std::memory_order_acquire)) {
            pthread_mutex_lock(&rge_wake_mutex);
            rge_render_sleeping.store(true, std::memory_order_release);
            if (rge_generation.load(std::memory_order_acquire) == lastGen &&
                !rge_window_dirty.load(std::memory_order_acquire) &&
                !rge_shader_dirty.load(std::memory_order_acquire) &&
                !rge_detach_requested.load(std::memory_order_acquire) &&
                rge_running.load(std::memory_order_relaxed)) {
                struct timespec ts;
                clock_gettime(CLOCK_REALTIME, &ts);
                ts.tv_nsec += 120 * 1000000L;
                if (ts.tv_nsec >= 1000000000L) {
                    ts.tv_sec += 1;
                    ts.tv_nsec -= 1000000000L;
                }
                pthread_cond_timedwait(&rge_wake_cond, &rge_wake_mutex, &ts);
            }
            rge_render_sleeping.store(false, std::memory_order_release);
            pthread_mutex_unlock(&rge_wake_mutex);
            continue;
        }

        int targetIntervalMs = std::max(8, rge_interval_ms.load(std::memory_order_relaxed));
        int64_t elapsedSincePresent = nowMs - lastPresentMs;
        if (!winDirty && !shaderDirty && lastPresentMs > 0 && elapsedSincePresent < targetIntervalMs) {
            int64_t sleepMs = targetIntervalMs - elapsedSincePresent;
            if (sleepMs > 0 && sleepMs <= 100) {
                usleep(static_cast<useconds_t>(sleepMs * 1000));
            }
            if (!rge_running.load(std::memory_order_relaxed)) break;
        }

        lastGen = rge_generation.load(std::memory_order_acquire);
        if (rge_render_frame()) {
            fpsFrames++;
            lastPresentMs = monotonic_ms();
        }
    }

    rge_gpu_shutdown();
    rge_measured_fps.store(0, std::memory_order_relaxed);
    LOGI("RGE v3.0 GPU render thread exited cleanly");
    return nullptr;
}

template <typename T>
T rge_sym(void* handle, const char* name) {
    return reinterpret_cast<T>(dlsym(handle, name));
}

} // namespace

extern "C" {

bool redbox_rge_init(void* qemu_handle) {
    if (!qemu_handle) {
        LOGE("redbox_rge_init failed: NULL qemu_handle");
        return false;
    }

    fn_lookup_by_index = rge_sym<QemuConsoleLookupByIndexFunc>(qemu_handle, "qemu_console_lookup_by_index");
    fn_is_graphic = rge_sym<QemuConsoleIsGraphicFunc>(qemu_handle, "qemu_console_is_graphic");
    fn_register_listener = rge_sym<QemuConsoleRegisterListenerFunc>(qemu_handle, "qemu_console_register_listener");
    fn_hw_update = rge_sym<QemuConsoleHwUpdateFunc>(qemu_handle, "qemu_console_hw_update");
    fn_console_surface = rge_sym<QemuConsoleSurfaceFunc>(qemu_handle, "qemu_console_surface");

    fn_pix_data = rge_sym<PixmanImageGetDataFunc>(qemu_handle, "pixman_image_get_data");
    fn_pix_width = rge_sym<PixmanImageGetIntFunc>(qemu_handle, "pixman_image_get_width");
    fn_pix_height = rge_sym<PixmanImageGetIntFunc>(qemu_handle, "pixman_image_get_height");
    fn_pix_stride = rge_sym<PixmanImageGetIntFunc>(qemu_handle, "pixman_image_get_stride");
    fn_pix_format = rge_sym<PixmanImageGetFormatFunc>(qemu_handle, "pixman_image_get_format");
    fn_pix_create_bits = rge_sym<PixmanImageCreateBitsFunc>(qemu_handle, "pixman_image_create_bits");
    fn_pix_composite = rge_sym<PixmanImageCompositeFunc>(qemu_handle, "pixman_image_composite");
    fn_pix_unref = rge_sym<PixmanImageUnrefFunc>(qemu_handle, "pixman_image_unref");

    fn_bh_new_full = rge_sym<QemuBhNewFullFunc>(qemu_handle, "qemu_bh_new_full");
    fn_bh_schedule = rge_sym<QemuBhScheduleFunc>(qemu_handle, "qemu_bh_schedule");
    fn_get_aio_context = rge_sym<QemuGetAioContextFunc>(qemu_handle, "qemu_get_aio_context");

    fn_timer_init_full = rge_sym<TimerInitFullFunc>(qemu_handle, "timer_init_full");
    fn_timer_mod = rge_sym<TimerModFunc>(qemu_handle, "timer_mod");
    fn_timer_del = rge_sym<TimerDelFunc>(qemu_handle, "timer_del");
    fn_clock_get_ns = rge_sym<QemuClockGetNsFunc>(qemu_handle, "qemu_clock_get_ns");

    const bool ready =
            fn_lookup_by_index && fn_register_listener && fn_hw_update &&
            fn_pix_data && fn_pix_width && fn_pix_height && fn_pix_stride &&
            fn_bh_new_full && fn_bh_schedule &&
            fn_timer_init_full && fn_timer_mod && fn_clock_get_ns;

    LOGI("RGE v3.0 GPU symbols: listener=%p hw_update=%p bh_new_full=%p bh_schedule=%p aio_ctx=%p "
         "timer_init=%p pixman_data=%p -> %s",
         fn_register_listener, fn_hw_update, fn_bh_new_full, fn_bh_schedule,
         fn_get_aio_context, fn_timer_init_full, fn_pix_data,
         ready ? "READY" : "INCOMPLETE");

    return ready;
}

void redbox_rge_cleanup(void) {
    redbox_rge_stop();
    pthread_mutex_lock(&rge_window_mutex);
    if (rge_native_window) {
        ANativeWindow_release(rge_native_window);
        rge_native_window = nullptr;
    }
    pthread_mutex_unlock(&rge_window_mutex);
}

void redbox_rge_set_surface(JNIEnv* env, jobject surface) {
    ANativeWindow* oldWindow = nullptr;
    ANativeWindow* newWindow = nullptr;
    if (surface != nullptr && env != nullptr) {
        newWindow = ANativeWindow_fromSurface(env, surface);
    }

    // If the render thread is live, synchronously detach any bound EGLSurface FIRST so Android's
    // BufferQueue never sees two concurrent producers (fixes Adreno 710 EGL_BAD_ALLOC/BAD_NATIVE_WINDOW)!
    if (rge_running.load(std::memory_order_acquire) && rge_render_thread_started) {
        pthread_mutex_lock(&rge_window_mutex);
        oldWindow = rge_native_window;
        rge_native_window = nullptr;
        pthread_mutex_unlock(&rge_window_mutex);

        pthread_mutex_lock(&rge_detach_mutex);
        rge_detach_ack = false;
        rge_detach_requested.store(true, std::memory_order_release);
        pthread_mutex_unlock(&rge_detach_mutex);

        rge_wake_render_force();

        pthread_mutex_lock(&rge_detach_mutex);
        if (!rge_detach_ack && rge_running.load(std::memory_order_acquire)) {
            struct timespec ts;
            clock_gettime(CLOCK_REALTIME, &ts);
            ts.tv_nsec += 250 * 1000000L;
            if (ts.tv_nsec >= 1000000000L) {
                ts.tv_sec += 1;
                ts.tv_nsec -= 1000000000L;
            }
            pthread_cond_timedwait(&rge_detach_cond, &rge_detach_mutex, &ts);
        }
        pthread_mutex_unlock(&rge_detach_mutex);

        if (oldWindow) {
            ANativeWindow_release(oldWindow);
            oldWindow = nullptr;
        }
    }

    pthread_mutex_lock(&rge_window_mutex);
    oldWindow = rge_native_window;
    rge_native_window = newWindow;
    rge_window_w = 0;
    rge_window_h = 0;
    rge_window_seq.fetch_add(1, std::memory_order_release);
    rge_window_dirty.store(true, std::memory_order_release);
    rge_mark_full_dirty();
    pthread_mutex_unlock(&rge_window_mutex);

    if (oldWindow) {
        ANativeWindow_release(oldWindow);
    }

    if (newWindow) {
        LOGI("RGE v3.0 ANativeWindow acquired (%p) after clean EGL detach", newWindow);
    } else if (surface != nullptr) {
        LOGW("RGE v3.0 ANativeWindow_fromSurface FAILED");
    } else {
        LOGI("RGE v3.0 ANativeWindow cleared cleanly");
    }
    rge_wake_render_force();
}

void redbox_rge_start(void) {
    if (rge_running.exchange(true)) {
        return;
    }
    rge_registered.store(false);
    rge_timer_armed.store(false, std::memory_order_release);
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    rge_window_dirty.store(true, std::memory_order_release);
    rge_mark_full_dirty();
    rge_measured_fps.store(0, std::memory_order_relaxed);
    rge_cached_width.store(0, std::memory_order_relaxed);
    rge_cached_height.store(0, std::memory_order_relaxed);
    rge_gpu_active.store(false, std::memory_order_release);
    rge_gpu_swap_count.store(0, std::memory_order_relaxed);
    rge_detach_requested.store(false, std::memory_order_release);
    rge_set_renderer_label("Initializing GPU...");

    if (pthread_create(&rge_render_thread, nullptr, rge_render_worker, nullptr) == 0) {
        rge_render_thread_started = true;
    } else {
        LOGE("RGE v3.0: failed to start render thread");
    }

    if (fn_bh_new_full && fn_bh_schedule && fn_register_listener) {
        if (pthread_create(&rge_setup_thread, nullptr, rge_setup_worker, nullptr) == 0) {
            rge_setup_thread_started = true;
        }
    } else {
        LOGE("RGE v3.0: required QEMU symbols missing; cannot attach display");
    }
    LOGI("RGE v3.0 GPU started (EGL/GLES 3.0 dirty-rect + shaders, %d ms target, NEON fallback ready)",
         rge_interval_ms.load());
}

void redbox_rge_stop(void) {
    if (!rge_running.exchange(false)) {
        return;
    }
    rge_wake_render_force();

    if (rge_setup_thread_started) {
        pthread_join(rge_setup_thread, nullptr);
        rge_setup_thread_started = false;
    }
    if (rge_render_thread_started) {
        pthread_join(rge_render_thread, nullptr);
        rge_render_thread_started = false;
    }
    if (rge_timer_armed.exchange(false, std::memory_order_acq_rel) && fn_timer_del) {
        fn_timer_del(rge_timer_storage);
    }

    pthread_mutex_lock(&rge_surface_mutex);
    rge_surface = nullptr;
    rge_staging_bgrx.clear();
    rge_last_logged_format = 0u;
    pthread_mutex_unlock(&rge_surface_mutex);
    pthread_mutex_lock(&rge_cursor_mutex);
    rge_cursor_w = 0;
    rge_cursor_h = 0;
    rge_cursor_argb.clear();
    pthread_mutex_unlock(&rge_cursor_mutex);
    rge_cursor_visible.store(false, std::memory_order_release);
    rge_cursor_dirty.store(true, std::memory_order_release);
    rge_console = nullptr;
    rge_bh = nullptr;
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_registered.store(false);
    rge_gpu_active.store(false, std::memory_order_release);
    rge_measured_fps.store(0, std::memory_order_relaxed);
    rge_cached_width.store(0, std::memory_order_relaxed);
    rge_cached_height.store(0, std::memory_order_relaxed);
    LOGI("RGE v3.0 GPU stopped");
}

bool redbox_rge_is_active(void) {
    return rge_active.load(std::memory_order_relaxed);
}

void redbox_rge_set_active(bool active) {
    rge_active.store(active, std::memory_order_relaxed);
    LOGI("RGE v3.0 active state set to %s", active ? "TRUE" : "FALSE");
}

int redbox_rge_get_width(void) {
    return rge_cached_width.load(std::memory_order_relaxed);
}

int redbox_rge_get_height(void) {
    return rge_cached_height.load(std::memory_order_relaxed);
}

int redbox_rge_get_fps(void) {
    return rge_measured_fps.load(std::memory_order_relaxed);
}

uint64_t redbox_rge_get_generation(void) {
    return rge_generation.load(std::memory_order_relaxed);
}

int redbox_rge_copy_frame(void* dst, int dst_stride, int max_w, int max_h) {
    if (!dst || dst_stride <= 0 || max_w <= 0 || max_h <= 0) {
        return 0;
    }
    int gen = 0;
    int sw = 0, sh = 0, stride = 0;
    const uint8_t* data = nullptr;
    pthread_mutex_lock(&rge_surface_mutex);
    if (rge_acquire_bgrx32_locked(&sw, &sh, &stride, &data, nullptr)) {
        const int copyW = std::min(std::min(sw, max_w), std::min(stride / 4, dst_stride / 4));
        const int copyH = std::min(sh, max_h);
        if (copyW > 0 && copyH > 0) {
            uint8_t* out = reinterpret_cast<uint8_t*>(dst);
            for (int y = 0; y < copyH; y++) {
                convert_bgrx_to_rgba_row(
                        data + static_cast<size_t>(y) * static_cast<size_t>(stride),
                        out + static_cast<size_t>(y) * static_cast<size_t>(dst_stride),
                        copyW
                );
            }
            rge_blend_cursor_onto_rgba(out, static_cast<size_t>(dst_stride), copyW, copyH);
            gen = static_cast<int>(rge_generation.load(std::memory_order_relaxed));
        }
    }
    pthread_mutex_unlock(&rge_surface_mutex);
    return gen;
}

void redbox_rge_set_refresh_rate(int hz) {
    int effectiveHz = (hz <= 0) ? 30 : hz;
    if (effectiveHz < 15) effectiveHz = 15;
    if (effectiveHz > 120) effectiveHz = 120;
    int ms = 1000 / effectiveHz;
    if (ms < 8) ms = 8;
    rge_interval_ms.store(ms, std::memory_order_relaxed);
    LOGI("RGE v3.0 refresh rate set to %d Hz (%d ms)", effectiveHz, ms);
}

void redbox_rge_notify_input(void) {
    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
}

void redbox_rge_kick_on_input(void) {
    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    if (!rge_running.load(std::memory_order_acquire) ||
        !rge_registered.load(std::memory_order_acquire) ||
        !rge_timer_armed.load(std::memory_order_acquire)) {
        return;
    }
    if (rge_in_idle_mode.exchange(false, std::memory_order_relaxed)) {
        if (fn_timer_mod && fn_clock_get_ns) {
            int64_t now_ms = fn_clock_get_ns(QEMU_CLOCK_REALTIME) / SCALE_MS;
            int baseInterval = std::max(8, rge_interval_ms.load(std::memory_order_relaxed));
            fn_timer_mod(rge_timer_storage, now_ms + baseInterval);
        }
    }
}

void redbox_rge_disarm_timer_on_mainloop(void) {
    if (rge_timer_armed.exchange(false, std::memory_order_acq_rel) && fn_timer_del) {
        fn_timer_del(rge_timer_storage);
        LOGI("RGE v3.0 refresh timer disarmed cleanly on QEMU main loop");
    }
}

void redbox_rge_set_shader_mode(int mode) {
    int clamped = (mode < 0 || mode > 5) ? 0 : mode;
    rge_shader_mode.store(clamped, std::memory_order_release);
    rge_shader_dirty.store(true, std::memory_order_release);
    rge_wake_render_force();
    LOGI("RGE v3.0 GPU shader mode -> %d", clamped);
}

int redbox_rge_get_shader_mode(void) {
    return rge_shader_mode.load(std::memory_order_relaxed);
}

void redbox_rge_set_gpu_enabled(bool enabled) {
    if (enabled) {
        g_gpu.permanentFallbackToCpu = false;
        g_gpu.surfaceFailCount = 0;
        g_gpu.failedWindowSeq = 0;
    }
    rge_gpu_enabled.store(enabled, std::memory_order_release);
    rge_window_dirty.store(true, std::memory_order_release);
    rge_mark_full_dirty();
    rge_wake_render_force();
    LOGI("RGE v3.0 GPU hardware mode -> %s", enabled ? "ENABLED" : "CPU NEON FALLBACK");
}

bool redbox_rge_is_gpu_active(void) {
    return rge_gpu_active.load(std::memory_order_acquire);
}

void redbox_rge_get_renderer_name(char* out_buf, size_t buf_size) {
    if (!out_buf || buf_size == 0) return;
    pthread_mutex_lock(&rge_renderer_name_mutex);
    std::snprintf(out_buf, buf_size, "%s", rge_renderer_name);
    pthread_mutex_unlock(&rge_renderer_name_mutex);
}

uint64_t redbox_rge_get_gpu_swap_count(void) {
    return rge_gpu_swap_count.load(std::memory_order_relaxed);
}

JNIEXPORT jint JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeGetWidth(JNIEnv*, jclass) {
    return redbox_rge_get_width();
}

JNIEXPORT jint JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeGetHeight(JNIEnv*, jclass) {
    return redbox_rge_get_height();
}

JNIEXPORT jint JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeGetFps(JNIEnv*, jclass) {
    return redbox_rge_get_fps();
}

JNIEXPORT jint JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeCopyFrame(JNIEnv* env, jclass, jobject bitmap) {
    if (!bitmap) return 0;
    AndroidBitmapInfo info;
    if (AndroidBitmap_getInfo(env, bitmap, &info) < 0 ||
        info.format != ANDROID_BITMAP_FORMAT_RGBA_8888) {
        return 0;
    }
    void* pixels = nullptr;
    if (AndroidBitmap_lockPixels(env, bitmap, &pixels) < 0 || !pixels) {
        return 0;
    }
    int gen = redbox_rge_copy_frame(pixels, static_cast<int>(info.stride),
                                    static_cast<int>(info.width), static_cast<int>(info.height));
    AndroidBitmap_unlockPixels(env, bitmap);
    return gen;
}

JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeSetRefreshRate(JNIEnv*, jclass, jint hz) {
    redbox_rge_set_refresh_rate(hz);
}

JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeIsRgeActive(JNIEnv*, jclass) {
    return redbox_rge_is_active() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeSetShaderMode(JNIEnv*, jclass, jint mode) {
    redbox_rge_set_shader_mode(mode);
}

JNIEXPORT jint JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeGetShaderMode(JNIEnv*, jclass) {
    return redbox_rge_get_shader_mode();
}

JNIEXPORT void JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeSetGpuEnabled(JNIEnv*, jclass, jboolean enabled) {
    redbox_rge_set_gpu_enabled(enabled == JNI_TRUE);
}

JNIEXPORT jboolean JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeIsGpuActive(JNIEnv*, jclass) {
    return redbox_rge_is_gpu_active() ? JNI_TRUE : JNI_FALSE;
}

JNIEXPORT jstring JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeGetRendererName(JNIEnv* env, jclass) {
    char buf[128];
    redbox_rge_get_renderer_name(buf, sizeof(buf));
    return env->NewStringUTF(buf);
}

JNIEXPORT jlong JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeGetGeneration(JNIEnv*, jclass) {
    return static_cast<jlong>(redbox_rge_get_generation());
}

JNIEXPORT jlong JNICALL
Java_com_rimvydop_redboxpcemulator_rge_RedBoxGfx_nativeGetGpuSwapCount(JNIEnv*, jclass) {
    return static_cast<jlong>(redbox_rge_get_gpu_swap_count());
}

} // extern "C"

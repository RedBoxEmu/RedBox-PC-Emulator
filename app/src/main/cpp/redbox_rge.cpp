#include "redbox_rge.h"

#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/bitmap.h>
#include <dlfcn.h>
#include <pthread.h>
#include <unistd.h>
#include <time.h>
#include <errno.h>
#include <atomic>
#include <cstring>
#include <cstdlib>
#include <algorithm>

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#endif

#define TAG "RedBoxRGE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

/*
 * RGE - RedBox Graphics Engine
 *
 * Architecture (modelled on QubeVM's QGE):
 *   - QEMU runs with "-display none" (no SDL at all).
 *   - A QEMU Bottom Half registers our DisplayChangeListener and a QEMU
 *     timer ON QEMU'S MAIN LOOP THREAD (BQL held).
 *   - The QEMU timer only pokes the guest display device
 *     (qemu_console_hw_update). dpy_gfx_update only bumps a counter.
 *     Nothing slow ever runs inside QEMU's main loop.
 *   - A dedicated RGE render thread copies the DisplaySurface to the
 *     Android ANativeWindow (NEON BGRX->RGBA) paced by vsync.
 */

namespace {

// pixman format codes accepted without conversion by RGE
constexpr uint32_t PIXMAN_X8R8G8B8 = 0x20020888u;
constexpr uint32_t PIXMAN_A8R8G8B8 = 0x20028888u;

constexpr int QEMU_CLOCK_REALTIME = 0;
constexpr int SCALE_MS = 1000000;

/*
 * QEMU's DisplayChangeListenerOps has many more members (text + GL ops)
 * after the ones we use. The trailing reserved block guarantees every
 * member QEMU may read is NULL instead of garbage memory.
 */
struct RgeDisplayChangeListenerOps {
    const char *dpy_name;
    void (*dpy_refresh)(void *dcl);
    void (*dpy_gfx_update)(void *dcl, int x, int y, int w, int h);
    void (*dpy_gfx_switch)(void *dcl, void *new_surface);
    bool (*dpy_gfx_check_format)(void *dcl, uint32_t format);
    void *reserved[64];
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

QemuBhNewFullFunc fn_bh_new_full = nullptr;
QemuBhScheduleFunc fn_bh_schedule = nullptr;
QemuGetAioContextFunc fn_get_aio_context = nullptr;

TimerInitFullFunc fn_timer_init_full = nullptr;
TimerModFunc fn_timer_mod = nullptr;
TimerDelFunc fn_timer_del = nullptr;
QemuClockGetNsFunc fn_clock_get_ns = nullptr;

// ---- state ----
std::atomic_bool rge_active{false};
std::atomic_bool rge_running{false};
std::atomic_bool rge_registered{false};
std::atomic_uint_fast64_t rge_generation{1};
std::atomic_int rge_interval_ms{16};

// Protects rge_surface (DisplaySurface lifetime is owned by QEMU).
pthread_mutex_t rge_surface_mutex = PTHREAD_MUTEX_INITIALIZER;
// Protects rge_native_window.
pthread_mutex_t rge_window_mutex = PTHREAD_MUTEX_INITIALIZER;
// Wakes the render thread.
pthread_mutex_t rge_wake_mutex = PTHREAD_MUTEX_INITIALIZER;
pthread_cond_t rge_wake_cond = PTHREAD_COND_INITIALIZER;

void* rge_console = nullptr;
void* rge_surface = nullptr;
void* rge_bh = nullptr;
alignas(16) unsigned char rge_timer_storage[256];
bool rge_timer_armed = false;

ANativeWindow* rge_native_window = nullptr;
int rge_window_w = 0;
int rge_window_h = 0;
std::atomic_bool rge_window_dirty{true};

pthread_t rge_render_thread;
bool rge_render_thread_started = false;
pthread_t rge_setup_thread;
bool rge_setup_thread_started = false;

const char RGE_NAME[] = "redbox-rge";

inline void convert_bgrx_to_rgba_row(const uint8_t* src, uint8_t* dst, int count) {
#if defined(__ARM_NEON) || defined(__aarch64__)
    int i = 0;
    const uint8x16_t alpha16 = vdupq_n_u8(0xFF);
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

void rge_wake_render() {
    pthread_mutex_lock(&rge_wake_mutex);
    pthread_cond_signal(&rge_wake_cond);
    pthread_mutex_unlock(&rge_wake_mutex);
}

// Reads surface geometry. Caller must hold rge_surface_mutex.
bool rge_surface_info_locked(int* w, int* h, int* stride, const uint8_t** data) {
    if (!rge_surface || !fn_pix_data || !fn_pix_width || !fn_pix_height || !fn_pix_stride) {
        return false;
    }
    // DisplaySurface's first member is "pixman_image_t *image".
    void* image = *reinterpret_cast<void**>(rge_surface);
    if (!image) return false;
    *w = fn_pix_width(image);
    *h = fn_pix_height(image);
    *stride = fn_pix_stride(image);
    *data = reinterpret_cast<const uint8_t*>(fn_pix_data(image));
    if (fn_pix_format) {
        uint32_t fmt = fn_pix_format(image);
        if (fmt != PIXMAN_X8R8G8B8 && fmt != PIXMAN_A8R8G8B8) {
            return false;
        }
    }
    return *w > 0 && *h > 0 && *stride > 0 && *data != nullptr;
}

// ---------------- QEMU main-loop callbacks (must stay fast) ----------------

void rge_dpy_gfx_update(void*, int, int, int, int) {
    rge_generation.fetch_add(1, std::memory_order_relaxed);
    rge_wake_render();
}

void rge_dpy_gfx_switch(void*, void* new_surface) {
    pthread_mutex_lock(&rge_surface_mutex);
    rge_surface = new_surface;
    pthread_mutex_unlock(&rge_surface_mutex);
    rge_window_dirty.store(true);
    rge_generation.fetch_add(1, std::memory_order_relaxed);
    rge_wake_render();
}

bool rge_dpy_gfx_check_format(void*, uint32_t format) {
    // Anything else makes QEMU render into a 32bpp shadow surface for us.
    return format == PIXMAN_X8R8G8B8 || format == PIXMAN_A8R8G8B8;
}

RgeDisplayChangeListenerOps rge_ops = {
    RGE_NAME,
    nullptr,
    rge_dpy_gfx_update,
    rge_dpy_gfx_switch,
    rge_dpy_gfx_check_format,
    {}
};

RgeDisplayChangeListener rge_dcl = {};

void rge_timer_cb(void*) {
    if (!rge_running.load(std::memory_order_relaxed)) {
        return;
    }
    if (rge_console && fn_hw_update) {
        fn_hw_update(rge_console);
    }
    if (fn_timer_mod && fn_clock_get_ns) {
        int64_t now_ms = fn_clock_get_ns(QEMU_CLOCK_REALTIME) / SCALE_MS;
        fn_timer_mod(rge_timer_storage, now_ms + rge_interval_ms.load(std::memory_order_relaxed));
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
        return; // setup thread will schedule us again
    }

    rge_console = con;
    std::memset(&rge_dcl, 0, sizeof(rge_dcl));
    rge_dcl.con = con;
    rge_dcl.ops = &rge_ops;

    fn_register_listener(con, &rge_dcl, &rge_ops);

    if (fn_console_surface) {
        void* s = fn_console_surface(con);
        pthread_mutex_lock(&rge_surface_mutex);
        if (s) rge_surface = s;
        pthread_mutex_unlock(&rge_surface_mutex);
    }

    if (fn_timer_init_full && fn_timer_mod && fn_clock_get_ns) {
        std::memset(rge_timer_storage, 0, sizeof(rge_timer_storage));
        fn_timer_init_full(rge_timer_storage, nullptr, QEMU_CLOCK_REALTIME, SCALE_MS, 0,
                           rge_timer_cb, nullptr);
        int64_t now_ms = fn_clock_get_ns(QEMU_CLOCK_REALTIME) / SCALE_MS;
        fn_timer_mod(rge_timer_storage, now_ms + rge_interval_ms.load());
        rge_timer_armed = true;
    }

    rge_registered.store(true);
    rge_window_dirty.store(true);
    rge_wake_render();
    LOGI("RGE listener + %d ms refresh timer registered on QEMU main loop (console=%p)",
         rge_interval_ms.load(), con);
}

// ---------------- Setup thread: schedules the BH safely ----------------

void* rge_setup_worker(void*) {
    // Wait until QEMU's main AioContext exists.
    while (rge_running.load() && fn_get_aio_context && fn_get_aio_context() == nullptr) {
        usleep(10000);
    }
    if (!rge_running.load()) return nullptr;

    rge_bh = fn_bh_new_full(rge_setup_bh_cb, nullptr, RGE_NAME, nullptr);
    if (!rge_bh) {
        LOGE("RGE: qemu_bh_new_full failed");
        return nullptr;
    }

    // The BH runs on QEMU's main loop. If the graphic console doesn't
    // exist yet it simply returns, and we schedule it again.
    while (rge_running.load() && !rge_registered.load()) {
        fn_bh_schedule(rge_bh);
        usleep(50000);
    }
    LOGI("RGE setup worker finished (registered=%d)", rge_registered.load() ? 1 : 0);
    return nullptr;
}

// ---------------- Render thread: all Android presentation ----------------

void rge_render_frame() {
    pthread_mutex_lock(&rge_window_mutex);
    ANativeWindow* window = rge_native_window;
    if (!window) {
        pthread_mutex_unlock(&rge_window_mutex);
        return;
    }

    int sw = 0, sh = 0, stride = 0;
    const uint8_t* data = nullptr;
    pthread_mutex_lock(&rge_surface_mutex);
    bool ok = rge_surface_info_locked(&sw, &sh, &stride, &data);
    pthread_mutex_unlock(&rge_surface_mutex);
    if (!ok) {
        pthread_mutex_unlock(&rge_window_mutex);
        return;
    }

    if (rge_window_dirty.load() || sw != rge_window_w || sh != rge_window_h) {
        ANativeWindow_setBuffersGeometry(window, sw, sh, WINDOW_FORMAT_RGBX_8888);
        rge_window_w = sw;
        rge_window_h = sh;
        rge_window_dirty.store(false);
        LOGI("RGE window geometry -> %dx%d", sw, sh);
    }

    // May block until a buffer is free (vsync pacing). QEMU is NOT blocked.
    ANativeWindow_Buffer buffer;
    int lockResult = ANativeWindow_lock(window, &buffer, nullptr);
    if (lockResult != 0) {
        static int failures = 0;
        if ((failures++ % 120) == 0) {
            LOGW("RGE ANativeWindow_lock failed: %d", lockResult);
        }
        pthread_mutex_unlock(&rge_window_mutex);
        usleep(8000);
        return;
    }

    pthread_mutex_lock(&rge_surface_mutex);
    if (rge_surface_info_locked(&sw, &sh, &stride, &data)) {
        uint8_t* dst = reinterpret_cast<uint8_t*>(buffer.bits);
        const int dstStride = buffer.stride * 4;
        const int copyW = std::min(sw, buffer.width);
        const int copyH = std::min(sh, buffer.height);
        for (int y = 0; y < copyH; y++) {
            convert_bgrx_to_rgba_row(data + y * stride, dst + y * dstStride, copyW);
        }
    }
    pthread_mutex_unlock(&rge_surface_mutex);

    ANativeWindow_unlockAndPost(window);
    pthread_mutex_unlock(&rge_window_mutex);
}

void* rge_render_worker(void*) {
    LOGI("RGE render thread started");
    uint64_t lastGen = 0;

    while (rge_running.load()) {
        uint64_t gen = rge_generation.load(std::memory_order_relaxed);
        if (gen == lastGen && !rge_window_dirty.load()) {
            pthread_mutex_lock(&rge_wake_mutex);
            if (rge_generation.load() == lastGen && !rge_window_dirty.load() && rge_running.load()) {
                struct timespec ts;
                clock_gettime(CLOCK_REALTIME, &ts);
                ts.tv_nsec += 100 * 1000000L;
                if (ts.tv_nsec >= 1000000000L) {
                    ts.tv_sec += 1;
                    ts.tv_nsec -= 1000000000L;
                }
                pthread_cond_timedwait(&rge_wake_cond, &rge_wake_mutex, &ts);
            }
            pthread_mutex_unlock(&rge_wake_mutex);
            continue;
        }
        lastGen = gen;
        rge_render_frame();
    }

    LOGI("RGE render thread exited");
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

    LOGI("RGE symbols: listener=%p hw_update=%p bh_new_full=%p bh_schedule=%p aio_ctx=%p "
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
    pthread_mutex_lock(&rge_window_mutex);
    if (rge_native_window) {
        ANativeWindow_release(rge_native_window);
        rge_native_window = nullptr;
    }
    if (surface != nullptr && env != nullptr) {
        rge_native_window = ANativeWindow_fromSurface(env, surface);
        LOGI("RGE ANativeWindow %s (%p)", rge_native_window ? "acquired" : "FAILED",
             rge_native_window);
    } else {
        LOGI("RGE ANativeWindow cleared");
    }
    rge_window_w = 0;
    rge_window_h = 0;
    rge_window_dirty.store(true);
    pthread_mutex_unlock(&rge_window_mutex);
    rge_wake_render();
}

void redbox_rge_start(void) {
    if (rge_running.exchange(true)) {
        return;
    }
    rge_registered.store(false);
    rge_window_dirty.store(true);

    if (pthread_create(&rge_render_thread, nullptr, rge_render_worker, nullptr) == 0) {
        rge_render_thread_started = true;
    } else {
        LOGE("RGE: failed to start render thread");
    }

    if (fn_bh_new_full && fn_bh_schedule && fn_register_listener) {
        if (pthread_create(&rge_setup_thread, nullptr, rge_setup_worker, nullptr) == 0) {
            rge_setup_thread_started = true;
        }
    } else {
        LOGE("RGE: required QEMU symbols missing; cannot attach display");
    }
    LOGI("RGE started (pure native, -display none, zero SDL)");
}

void redbox_rge_stop(void) {
    if (!rge_running.exchange(false)) {
        return;
    }
    rge_wake_render();

    if (rge_setup_thread_started) {
        pthread_join(rge_setup_thread, nullptr);
        rge_setup_thread_started = false;
    }
    if (rge_render_thread_started) {
        pthread_join(rge_render_thread, nullptr);
        rge_render_thread_started = false;
    }
    // QEMU's main loop has exited by now; it's safe to drop the timer.
    if (rge_timer_armed && fn_timer_del) {
        fn_timer_del(rge_timer_storage);
        rge_timer_armed = false;
    }

    pthread_mutex_lock(&rge_surface_mutex);
    rge_surface = nullptr;
    pthread_mutex_unlock(&rge_surface_mutex);
    rge_console = nullptr;
    rge_registered.store(false);
    LOGI("RGE stopped");
}

bool redbox_rge_is_active(void) {
    return rge_active.load(std::memory_order_relaxed);
}

void redbox_rge_set_active(bool active) {
    rge_active.store(active, std::memory_order_relaxed);
    LOGI("RGE active state set to %s", active ? "TRUE" : "FALSE");
}

int redbox_rge_get_width(void) {
    int w = 0, h = 0, s = 0;
    const uint8_t* d = nullptr;
    pthread_mutex_lock(&rge_surface_mutex);
    bool ok = rge_surface_info_locked(&w, &h, &s, &d);
    pthread_mutex_unlock(&rge_surface_mutex);
    return ok ? w : 0;
}

int redbox_rge_get_height(void) {
    int w = 0, h = 0, s = 0;
    const uint8_t* d = nullptr;
    pthread_mutex_lock(&rge_surface_mutex);
    bool ok = rge_surface_info_locked(&w, &h, &s, &d);
    pthread_mutex_unlock(&rge_surface_mutex);
    return ok ? h : 0;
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
    if (rge_surface_info_locked(&sw, &sh, &stride, &data)) {
        const int copyW = std::min(sw, max_w);
        const int copyH = std::min(sh, max_h);
        uint8_t* out = reinterpret_cast<uint8_t*>(dst);
        for (int y = 0; y < copyH; y++) {
            convert_bgrx_to_rgba_row(data + y * stride, out + y * dst_stride, copyW);
        }
        gen = static_cast<int>(rge_generation.load(std::memory_order_relaxed));
    }
    pthread_mutex_unlock(&rge_surface_mutex);
    return gen;
}

void redbox_rge_set_refresh_rate(int hz) {
    if (hz < 15) hz = 15;
    if (hz > 144) hz = 144;
    int ms = 1000 / hz;
    if (ms < 6) ms = 6;
    rge_interval_ms.store(ms, std::memory_order_relaxed);
    LOGI("RGE refresh rate set to %d Hz (%d ms)", hz, ms);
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

} // extern "C"

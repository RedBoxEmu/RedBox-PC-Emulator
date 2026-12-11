#include "redbox_rge.h"

#include <android/log.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <android/bitmap.h>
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

#if defined(__ARM_NEON) || defined(__aarch64__)
#include <arm_neon.h>
#endif

#define TAG "RedBoxRGE"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, TAG, __VA_ARGS__)

/*
 * RGE v2.1 - RedBox Graphics Engine (v1.4.2 Stability & Zero-Lag Overhaul)
 *
 * Key fixes & optimizations over v1.4.0:
 *   1. Single-pass direct ARM NEON BGRX->RGBX blit straight into ANativeWindow_Buffer
 *      (eliminates the redundant 8 MB shadow buffer allocation + second full-frame memcpy).
 *   2. Strict frame pacing & update coalescing in rge_render_worker (default 33 ms / 30 FPS
 *      for Auto, user-selectable 30/60/120 Hz): dozens of VGA scanline updates coalesce into
 *      ONE present instead of spinning at 100% CPU and stalling SurfaceFlinger.
 *   3. Lock-free QEMU hot path: rge_dpy_gfx_update never acquires a mutex when the render
 *      thread is already awake, keeping QEMU's Big Lock (BQL) completely unblocked.
 *   4. Crash-proof atomic dimensions: guest width/height are cached atomically inside
 *      rge_dpy_gfx_switch (under BQL) so Java telemetry threads NEVER dereference QEMU's
 *      DisplaySurface / pixman_image_t directly (eliminates SIGSEGV during mode switches).
 *   5. Deadlock-free ANativeWindow refcounting: rge_window_mutex is released BEFORE calling
 *      blocking ANativeWindow_lock / unlockAndPost so surface changes never stall :qemu.
 */

namespace {

constexpr uint32_t PIXMAN_X8R8G8B8 = 0x20020888u;
constexpr uint32_t PIXMAN_A8R8G8B8 = 0x20028888u;

constexpr int QEMU_CLOCK_REALTIME = 0;
constexpr int SCALE_MS = 1000000;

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
// Default 33 ms (~30 FPS) for Auto mode: cuts QEMU BQL VGA polling in half while keeping
// desktop interaction crisp; user can override live to 30/60/120 Hz.
std::atomic_int rge_interval_ms{33};
std::atomic_int rge_measured_fps{0};
std::atomic_int rge_cached_width{0};
std::atomic_int rge_cached_height{0};
std::atomic_bool rge_render_sleeping{false};
std::atomic_int_fast64_t rge_last_activity_ms{0};
std::atomic_bool rge_in_idle_mode{false};

// Protects rge_surface pointer during QEMU mode switch vs render blit.
pthread_mutex_t rge_surface_mutex = PTHREAD_MUTEX_INITIALIZER;
// Protects rge_native_window pointer ONLY (never held across ANativeWindow_lock!).
pthread_mutex_t rge_window_mutex = PTHREAD_MUTEX_INITIALIZER;
// Wakes the render thread only when idle.
pthread_mutex_t rge_wake_mutex = PTHREAD_MUTEX_INITIALIZER;
pthread_cond_t rge_wake_cond = PTHREAD_COND_INITIALIZER;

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

inline void convert_bgrx_to_rgba_row(const uint8_t* __restrict src, uint8_t* __restrict dst, int count) {
#if defined(__ARM_NEON) || defined(__aarch64__)
    int i = 0;
    const uint8x16_t alpha16 = vdupq_n_u8(0xFF);
    // v1.5.0: 2x unrolled 32-pixel ARM64 NEON loop for higher sustained memory throughput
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

// ---------------- QEMU main-loop callbacks (lock-free / ultra-fast) ----------------

void rge_dpy_gfx_update(void*, int, int, int, int) {
    if (!rge_running.load(std::memory_order_relaxed)) {
        return;
    }
    // Pure atomic bump — never blocks QEMU's BQL on mutexes during VGA bursts!
    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_generation.fetch_add(1, std::memory_order_release);
    rge_wake_render_if_sleeping();
}

void rge_dpy_gfx_switch(void*, void* new_surface) {
    int newW = 0;
    int newH = 0;
    pthread_mutex_lock(&rge_surface_mutex);
    rge_surface = new_surface;
    if (new_surface) {
        int stride = 0;
        const uint8_t* data = nullptr;
        if (!rge_surface_info_locked(&newW, &newH, &stride, &data)) {
            newW = 0;
            newH = 0;
        }
    }
    pthread_mutex_unlock(&rge_surface_mutex);

    rge_last_activity_ms.store(monotonic_ms(), std::memory_order_relaxed);
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_cached_width.store(newW, std::memory_order_relaxed);
    rge_cached_height.store(newH, std::memory_order_relaxed);
    rge_window_dirty.store(true, std::memory_order_release);
    rge_generation.fetch_add(1, std::memory_order_release);
    if (rge_running.load(std::memory_order_relaxed)) {
        rge_wake_render_force();
    }
}

bool rge_dpy_gfx_check_format(void*, uint32_t format) {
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
        // v1.5.0 RGE v2.2 Adaptive Idle Throttling:
        // When guest display & user input have been idle > 600 ms, ease VGA polling
        // down to 125 ms (8 Hz) to free QEMU BQL cycles & reduce heat; snaps back immediately on activity!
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
    rge_window_dirty.store(true, std::memory_order_release);
    rge_wake_render_force();
    LOGI("RGE v2.2 listener + %d ms refresh timer registered on QEMU main loop (console=%p)",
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
    LOGI("RGE v2.1 setup worker finished (registered=%d)", rge_registered.load() ? 1 : 0);
    return nullptr;
}

// ---------------- Render thread: single-pass paced direct NEON blit ----------------

bool rge_render_frame() {
    // Acquire a refcounted ANativeWindow handle and release rge_window_mutex IMMEDIATELY
    // so Surface changes on :qemu's main thread never block behind ANativeWindow_lock.
    ANativeWindow* window = nullptr;
    int lastWinW = 0;
    int lastWinH = 0;
    pthread_mutex_lock(&rge_window_mutex);
    if (rge_native_window) {
        window = rge_native_window;
        ANativeWindow_acquire(window);
        lastWinW = rge_window_w;
        lastWinH = rge_window_h;
    }
    pthread_mutex_unlock(&rge_window_mutex);

    if (!window) {
        return false;
    }

    int sw = rge_cached_width.load(std::memory_order_relaxed);
    int sh = rge_cached_height.load(std::memory_order_relaxed);
    if (sw <= 0 || sh <= 0) {
        int stride = 0;
        const uint8_t* data = nullptr;
        pthread_mutex_lock(&rge_surface_mutex);
        bool ok = rge_surface_info_locked(&sw, &sh, &stride, &data);
        pthread_mutex_unlock(&rge_surface_mutex);
        if (!ok) {
            ANativeWindow_release(window);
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
        LOGI("RGE v2.1 window geometry -> %dx%d", sw, sh);
    }

    ANativeWindow_Buffer buffer;
    int lockResult = ANativeWindow_lock(window, &buffer, nullptr);
    if (lockResult != 0) {
        static int failures = 0;
        if ((failures++ % 120) == 0) {
            LOGW("RGE ANativeWindow_lock failed: %d", lockResult);
        }
        ANativeWindow_release(window);
        usleep(12000);
        return false;
    }

    bool blitted = false;
    int curW = 0, curH = 0, stride = 0;
    const uint8_t* data = nullptr;
    pthread_mutex_lock(&rge_surface_mutex);
    if (rge_surface_info_locked(&curW, &curH, &stride, &data)) {
        if (buffer.bits != nullptr && buffer.width > 0 && buffer.height > 0 && buffer.stride > 0) {
            const int copyW = std::min(std::min(curW, buffer.width),
                                       std::min(stride / 4, buffer.stride));
            const int copyH = std::min(curH, buffer.height);
            if (copyW > 0 && copyH > 0) {
                uint8_t* dst = reinterpret_cast<uint8_t*>(buffer.bits);
                const size_t dstStride = static_cast<size_t>(buffer.stride) * 4u;

                // Single-pass direct ARM NEON BGRX -> RGBX blit (zero shadow buffer, zero extra memcpy!)
                for (int y = 0; y < copyH; ++y) {
                    convert_bgrx_to_rgba_row(
                            data + static_cast<size_t>(y) * static_cast<size_t>(stride),
                            dst + static_cast<size_t>(y) * dstStride,
                            copyW
                    );
                }
                blitted = true;
            }
        }
    }
    pthread_mutex_unlock(&rge_surface_mutex);

    ANativeWindow_unlockAndPost(window);
    ANativeWindow_release(window);
    return blitted;
}

void* rge_render_worker(void*) {
    // Slightly lower priority than QEMU vCPU threads so presentation never preempts emulation,
    // without hard-pinning to LITTLE cores (letting Android EAS schedule smoothly).
    setpriority(PRIO_PROCESS, 0, 2);
    LOGI("RGE v2.1 paced direct-NEON render thread started");

    uint64_t lastGen = 0;
    int fpsFrames = 0;
    int64_t fpsWindowStart = monotonic_ms();
    int64_t lastPresentMs = 0;

    while (rge_running.load(std::memory_order_relaxed)) {
        int64_t nowMs = monotonic_ms();
        if (nowMs - fpsWindowStart >= 1000) {
            int measured = static_cast<int>((fpsFrames * 1000LL) / std::max<int64_t>(1, nowMs - fpsWindowStart));
            rge_measured_fps.store(measured, std::memory_order_relaxed);
            fpsFrames = 0;
            fpsWindowStart = nowMs;
        }

        uint64_t gen = rge_generation.load(std::memory_order_acquire);
        bool winDirty = rge_window_dirty.load(std::memory_order_acquire);

        if (gen == lastGen && !winDirty) {
            pthread_mutex_lock(&rge_wake_mutex);
            rge_render_sleeping.store(true, std::memory_order_release);
            if (rge_generation.load(std::memory_order_acquire) == lastGen &&
                !rge_window_dirty.load(std::memory_order_acquire) &&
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

        // Strict frame pacing: coalesce multiple VGA updates within one interval into ONE present!
        int targetIntervalMs = std::max(8, rge_interval_ms.load(std::memory_order_relaxed));
        int64_t elapsedSincePresent = nowMs - lastPresentMs;
        if (!winDirty && lastPresentMs > 0 && elapsedSincePresent < targetIntervalMs) {
            int64_t sleepMs = targetIntervalMs - elapsedSincePresent;
            if (sleepMs > 0 && sleepMs <= 100) {
                usleep(static_cast<useconds_t>(sleepMs * 1000));
            }
            if (!rge_running.load(std::memory_order_relaxed)) break;
        }

        // Capture the latest generation AFTER pacing so all coalesced updates count as presented.
        lastGen = rge_generation.load(std::memory_order_acquire);
        if (rge_render_frame()) {
            fpsFrames++;
            lastPresentMs = monotonic_ms();
        }
    }

    rge_measured_fps.store(0, std::memory_order_relaxed);
    LOGI("RGE v2.1 render thread exited");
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

    LOGI("RGE v2.1 symbols: listener=%p hw_update=%p bh_new_full=%p bh_schedule=%p aio_ctx=%p "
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

    pthread_mutex_lock(&rge_window_mutex);
    oldWindow = rge_native_window;
    rge_native_window = newWindow;
    rge_window_w = 0;
    rge_window_h = 0;
    rge_window_dirty.store(true, std::memory_order_release);
    pthread_mutex_unlock(&rge_window_mutex);

    if (oldWindow) {
        ANativeWindow_release(oldWindow);
    }

    if (newWindow) {
        LOGI("RGE v2.1 ANativeWindow acquired (%p)", newWindow);
    } else if (surface != nullptr) {
        LOGW("RGE v2.1 ANativeWindow_fromSurface FAILED");
    } else {
        LOGI("RGE v2.1 ANativeWindow cleared");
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
    rge_measured_fps.store(0, std::memory_order_relaxed);
    rge_cached_width.store(0, std::memory_order_relaxed);
    rge_cached_height.store(0, std::memory_order_relaxed);

    if (pthread_create(&rge_render_thread, nullptr, rge_render_worker, nullptr) == 0) {
        rge_render_thread_started = true;
    } else {
        LOGE("RGE v2.2: failed to start render thread");
    }

    if (fn_bh_new_full && fn_bh_schedule && fn_register_listener) {
        if (pthread_create(&rge_setup_thread, nullptr, rge_setup_worker, nullptr) == 0) {
            rge_setup_thread_started = true;
        }
    } else {
        LOGE("RGE v2.2: required QEMU symbols missing; cannot attach display");
    }
    LOGI("RGE v2.2 started (paced direct NEON blit, %d ms target, zero shadow copy)", rge_interval_ms.load());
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
    pthread_mutex_unlock(&rge_surface_mutex);
    rge_console = nullptr;
    rge_bh = nullptr;
    rge_in_idle_mode.store(false, std::memory_order_relaxed);
    rge_registered.store(false);
    rge_measured_fps.store(0, std::memory_order_relaxed);
    rge_cached_width.store(0, std::memory_order_relaxed);
    rge_cached_height.store(0, std::memory_order_relaxed);
    LOGI("RGE v2.2 stopped");
}

bool redbox_rge_is_active(void) {
    return rge_active.load(std::memory_order_relaxed);
}

void redbox_rge_set_active(bool active) {
    rge_active.store(active, std::memory_order_relaxed);
    LOGI("RGE v2.1 active state set to %s", active ? "TRUE" : "FALSE");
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
    if (rge_surface_info_locked(&sw, &sh, &stride, &data)) {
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
            gen = static_cast<int>(rge_generation.load(std::memory_order_relaxed));
        }
    }
    pthread_mutex_unlock(&rge_surface_mutex);
    return gen;
}

void redbox_rge_set_refresh_rate(int hz) {
    // Auto (0) -> 30 Hz (33 ms): smoothest balance of low BQL overhead and responsive desktop.
    int effectiveHz = (hz <= 0) ? 30 : hz;
    if (effectiveHz < 15) effectiveHz = 15;
    if (effectiveHz > 120) effectiveHz = 120;
    int ms = 1000 / effectiveHz;
    if (ms < 8) ms = 8;
    rge_interval_ms.store(ms, std::memory_order_relaxed);
    LOGI("RGE v2.2 refresh rate set to %d Hz (%d ms)", effectiveHz, ms);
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
        LOGI("RGE v2.2 refresh timer disarmed cleanly on QEMU main loop");
    }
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

} // extern "C"

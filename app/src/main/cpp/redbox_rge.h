#ifndef REDBOX_RGE_H
#define REDBOX_RGE_H

#include <jni.h>
#include <stdbool.h>
#include <stdint.h>
#include <stddef.h>

#ifdef __cplusplus
extern "C" {
#endif

// Initialize RGE with the loaded QEMU shared library handle
bool redbox_rge_init(void* qemu_handle);

// Cleanup RGE resources
void redbox_rge_cleanup(void);

// Set or clear the Android display surface for direct native hardware presentation
void redbox_rge_set_surface(JNIEnv* env, jobject surface);

// Start/stop RGE frame presentation loop
void redbox_rge_start(void);
void redbox_rge_stop(void);

// Check if RGE is enabled for the current VM session
bool redbox_rge_is_active(void);
void redbox_rge_set_active(bool active);

// Frame geometry, generation, and real measured guest presentation FPS
int redbox_rge_get_width(void);
int redbox_rge_get_height(void);
int redbox_rge_get_fps(void);
uint64_t redbox_rge_get_generation(void);

// Copy current guest frame into an RGBA destination buffer (returns generation counter)
int redbox_rge_copy_frame(void* dst, int dst_stride, int max_w, int max_h);

// Set guest frame refresh rate (in Hz; 0 = Auto 30 Hz)
void redbox_rge_set_refresh_rate(int hz);

// Notify RGE of user input so adaptive idle throttling snaps back to full frame rate instantly
void redbox_rge_notify_input(void);

// Called ONLY from QEMU's main-loop thread (with BQL held) after input dispatch:
// immediately re-arms the RGE refresh timer at full rate if it was in idle-throttle mode.
void redbox_rge_kick_on_input(void);

// Called ONLY from QEMU's main-loop thread (with BQL held) right before shutdown:
// disarms RGE's QEMU refresh timer without cross-thread timerlist races.
void redbox_rge_disarm_timer_on_mainloop(void);

// v2.0.0 RGE v3.0 GPU Engine controls & live GPU telemetry
// Shader modes:
//   0 = Standard GPU Bilinear
//   1 = CAS Crisp Sharpen
//   2 = Pixel-Perfect Nearest (Retro)
//   3 = CRT Scanlines + Vignette
//   4 = Warm Amber CRT
//   5 = Retro Green Phosphor CRT
void redbox_rge_set_shader_mode(int mode);
int redbox_rge_get_shader_mode(void);
void redbox_rge_set_gpu_enabled(bool enabled);
bool redbox_rge_is_gpu_active(void);
void redbox_rge_get_renderer_name(char* out_buf, size_t buf_size);
uint64_t redbox_rge_get_gpu_swap_count(void);

#ifdef __cplusplus
}
#endif

#endif // REDBOX_RGE_H

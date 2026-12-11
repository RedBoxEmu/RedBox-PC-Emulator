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

#ifdef __cplusplus
}
#endif

#endif // REDBOX_RGE_H

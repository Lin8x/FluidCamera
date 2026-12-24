// What the C++ side asks of the Rust side. Implemented in src/bridge.rs.
#pragma once
#include <cstdint>

struct FcFrame {
    const uint8_t *plane[3];
    int32_t stride[3];
    int32_t width, height;
    // Row-major 3x4: (y, u, v, 1) to red, green, blue.
    float colour[12];
    uint64_t serial;
    void *keep;
};

extern "C" {
// The newest picture of a view (0 main camera, 1 second camera, 2 player); false when there is none.
// The planes stay valid until fc_frame_release(keep).
bool fc_frame_acquire(int32_t view, uint64_t seen, FcFrame *out);
void fc_frame_release(void *keep);
// The same picture as 32-bit pixels, for computers without a working GPU.
bool fc_frame_rgb(int32_t view, uint8_t *out, int32_t stride, int32_t width, int32_t height);
bool fc_frame_size(int32_t view, int32_t *width, int32_t *height);
#ifdef FC_TESTING
int fc_test_line(char *out, int size);
#endif
}

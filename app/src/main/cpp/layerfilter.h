// Per-layer stereo filter (low-pass / high-pass state variable filter, Zavalishin TPT).
#pragma once
#include <algorithm>
#include <cmath>

struct LayerFilter {
    float ic1L = 0.f, ic2L = 0.f, ic1R = 0.f, ic2R = 0.f;

    void reset() { ic1L = ic2L = ic1R = ic2R = 0.f; }

    /** buf: interleaved stereo. type 1 = low-pass, 2 = high-pass. res 0..1. */
    void process(float* buf, int n, int type, float fc, float res, int sr) {
        const float nyq = 0.45f * (float)sr;
        fc = std::max(20.f, std::min(nyq, fc));
        const float g = std::tan(3.14159265f * fc / (float)sr);
        const float k = 1.f / (0.7f + std::max(0.f, std::min(1.f, res)) * 9.f);
        const float a1 = 1.f / (1.f + g * (g + k));
        const float a2 = g * a1;
        const float a3 = g * a2;
        for (int i = 0; i < n; i++) {
            float x = buf[2 * i];
            float v3 = x - ic2L;
            float v1 = a1 * ic1L + a2 * v3;
            float v2 = ic2L + a2 * ic1L + a3 * v3;
            ic1L = 2.f * v1 - ic1L;
            ic2L = 2.f * v2 - ic2L;
            buf[2 * i] = (type == 2) ? (x - k * v1 - v2) : v2;

            x = buf[2 * i + 1];
            v3 = x - ic2R;
            v1 = a1 * ic1R + a2 * v3;
            v2 = ic2R + a2 * ic1R + a3 * v3;
            ic1R = 2.f * v1 - ic1R;
            ic2R = 2.f * v2 - ic2R;
            buf[2 * i + 1] = (type == 2) ? (x - k * v1 - v2) : v2;
        }
        if (std::fabs(ic1L) < 1e-15f) ic1L = 0.f;
        if (std::fabs(ic2L) < 1e-15f) ic2L = 0.f;
        if (std::fabs(ic1R) < 1e-15f) ic1R = 0.f;
        if (std::fabs(ic2R) < 1e-15f) ic2R = 0.f;
    }
};

// Endpoint state machine for the pinned BloodASR Silero neural VAD.
// Probabilities arrive every 512 samples / 32 milliseconds at 16 kHz.
#ifndef ACTWIRE_VAD_H
#define ACTWIRE_VAD_H
#include <stdint.h>
#include <stdbool.h>
#define AW_FRAME_SAMPLES 512
#define AW_TAIL_FRAMES 12 // 384 ms quiet after speech
#define AW_MAX_FRAMES 375 // reject utterances exceeding 12 seconds
typedef enum { AW_VAD_IDLE, AW_VAD_START, AW_VAD_SPEECH, AW_VAD_END, AW_VAD_TOO_LONG } AwVadEvent;
typedef struct { unsigned voiced, quiet, elapsed; bool speaking; } AwVad;
static inline void aw_vad_reset(AwVad *v) { *v=(AwVad){0}; }
static inline AwVadEvent aw_vad_frame(AwVad *v, uint32_t probability) {
    // Hysteresis avoids cutting quiet phonemes; require two voiced frames.
    bool voiced=probability >= (v->speaking ? 350u : 600u);
    if (!v->speaking) {
        v->voiced=voiced?v->voiced+1:0;
        if (v->voiced<2) return AW_VAD_IDLE;
        v->speaking=true; v->elapsed=2; v->quiet=0;
        return AW_VAD_START;
    }
    v->elapsed++;
    v->quiet=voiced?0:v->quiet+1;
    if (v->elapsed>=AW_MAX_FRAMES) return AW_VAD_TOO_LONG;
    if (v->quiet>=AW_TAIL_FRAMES) return AW_VAD_END;
    return AW_VAD_SPEECH;
}
#endif

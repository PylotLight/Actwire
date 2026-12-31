// Portable test for the native streaming endpoint state machine. No microphone.
#include "../apps/macos/host/vad.h"
#include <assert.h>
#include <stdio.h>
static AwVadEvent frame(AwVad *v, unsigned probability) { return aw_vad_frame(v,probability); }
static void speech(AwVad *v) {
    assert(frame(v,950)==AW_VAD_IDLE);
    assert(frame(v,950)==AW_VAD_START);
}
static void endpoint(AwVad *v) {
    for (unsigned i=0;i<AW_TAIL_FRAMES-1;i++) assert(frame(v,80)==AW_VAD_SPEECH);
    assert(frame(v,80)==AW_VAD_END);
}
int main(void) {
    AwVad v={0};
    for(int i=0;i<200;i++) assert(frame(&v,120)==AW_VAD_IDLE);
    assert(frame(&v,1000)==AW_VAD_IDLE); // isolated click noise
    assert(frame(&v,0)==AW_VAD_IDLE);
    speech(&v);
    for (int i=0;i<30;i++) assert(frame(&v,900)==AW_VAD_SPEECH);
    for (int i=0;i<8;i++) assert(frame(&v,80)==AW_VAD_SPEECH); // mid-phrase pause
    assert(frame(&v,900)==AW_VAD_SPEECH);
    endpoint(&v); aw_vad_reset(&v);
    speech(&v); endpoint(&v); aw_vad_reset(&v); // repeat without model/recorder restart
    speech(&v);
    for(unsigned i=2;i<AW_MAX_FRAMES-1;i++) assert(frame(&v,950)==AW_VAD_SPEECH);
    assert(frame(&v,950)==AW_VAD_TOO_LONG);
    puts("PASS: silence, transient, pause, 384ms endpoint, repeat, long-phrase guard");
}

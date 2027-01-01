#ifndef ACTWIRE_ASR_VARIANT_H
#define ACTWIRE_ASR_VARIANT_H

#include <stdbool.h>

typedef enum { ASR_UNAVAILABLE, ASR_BASELINE, ASR_DOTPROD } AsrVariant;

/* A successful bind pins the entire ABI for the lifetime of the process. */
static inline AsrVariant select_asr(bool dotprod, bool (*bind_library)(const char *)) {
    if (dotprod && bind_library("libactwire_asr_dotprod.so")) return ASR_DOTPROD;
    return bind_library("libactwire_asr.so") ? ASR_BASELINE : ASR_UNAVAILABLE;
}

#endif

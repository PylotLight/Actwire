#include "../host/asr_variant.h"
#include <assert.h>
#include <string.h>

static unsigned attempts;
static AsrVariant available;

static bool probe(const char *name) {
    if (strcmp(name, "libactwire_asr_dotprod.so") == 0) {
        assert(attempts == 0);
        attempts++;
        return available == ASR_DOTPROD;
    }
    assert(strcmp(name, "libactwire_asr.so") == 0);
    attempts++;
    return available == ASR_BASELINE;
}

int main(void) {
    available = ASR_BASELINE;
    assert(select_asr(false, probe) == ASR_BASELINE && attempts == 1);
    attempts = 0;
    assert(select_asr(true, probe) == ASR_BASELINE && attempts == 2);
    attempts = 0;
    available = ASR_DOTPROD;
    assert(select_asr(true, probe) == ASR_DOTPROD && attempts == 1);
    attempts = 0;
    assert(select_asr(false, probe) == ASR_UNAVAILABLE && attempts == 1);
    attempts = 0;
    available = ASR_UNAVAILABLE;
    assert(select_asr(true, probe) == ASR_UNAVAILABLE && attempts == 2);
}

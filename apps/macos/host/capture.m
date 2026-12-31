// Actwire's macOS platform boundary. No speech framework or remote recognizer.
// The BloodASR dylib is local, and all its calls live on one native thread
// (Blood's std.hot handles are thread-pinned).
#import <Foundation/Foundation.h>
#import <AVFoundation/AVFoundation.h>
#import <CoreMedia/CoreMedia.h>
#import <AudioToolbox/AudioToolbox.h>
#import <dlfcn.h>
#import <pthread.h>
#import <stdint.h>
#import <stdbool.h>
#import <errno.h>
#import <time.h>
#import <stdlib.h>
#import <string.h>

enum { AW_IDLE, AW_REQUESTING, AW_LISTENING, AW_PROCESSING, AW_FINAL, AW_FAILED };
static pthread_mutex_t mu = PTHREAD_MUTEX_INITIALIZER;
static pthread_cond_t changed = PTHREAD_COND_INITIALIZER;
static unsigned state = AW_IDLE;
static uint64_t generation = 0;
static bool worker_active = false, stop_requested = false, canceled = false, input_failed = false;
static NSString *message = @"";
static NSMutableData *pending;
static float level;
static const NSUInteger model_size = 30389548;
static const NSUInteger sample_limit = 16000 * 30;  // bounded backlog
static const NSUInteger utterance_limit = 16000 * 120; // 2 minutes per POC take
static const NSUInteger live_chunk = 8000;
static const NSUInteger output_cap = 256 * 1024;
static NSString * const model_key = @"english-c713954c2c20783b";

typedef uint32_t (*Prepare)(const uint8_t *, size_t, uint32_t, uint32_t);
typedef uint64_t (*Open)(const uint8_t *, size_t, uint32_t, uint32_t);
typedef void (*Begin)(uint64_t, uint32_t, uint32_t);
typedef uint32_t (*Hear)(uint64_t, const int16_t *, size_t, uint32_t, uint8_t *, size_t);
typedef void (*Close)(uint64_t);
typedef int32_t (*ThreadEnter)(void);
typedef void (*ThreadLeave)(void);
typedef int32_t (*TrapCode)(void);

static bool should_abort(void) {
    pthread_mutex_lock(&mu);
    bool result = canceled || input_failed;
    pthread_mutex_unlock(&mu);
    return result;
}

static void publish(unsigned next, NSString *text) {
    pthread_mutex_lock(&mu);
    if (!canceled && !(next == AW_LISTENING && stop_requested)) {
        state = next;
        message = [text copy] ?: @"";
    }
    pthread_mutex_unlock(&mu);
}

static void input_error(void) {
    pthread_mutex_lock(&mu);
    input_failed = true;
    pthread_cond_signal(&changed);
    pthread_mutex_unlock(&mu);
}

@interface ActwireCapture : NSObject <AVCaptureAudioDataOutputSampleBufferDelegate>
@end
@implementation ActwireCapture
- (void)captureOutput:(AVCaptureOutput *)output
didOutputSampleBuffer:(CMSampleBufferRef)buffer
       fromConnection:(AVCaptureConnection *)connection {
    (void)output; (void)connection;
    CMAudioFormatDescriptionRef desc = CMSampleBufferGetFormatDescription(buffer);
    const AudioStreamBasicDescription *fmt = desc ? CMAudioFormatDescriptionGetStreamBasicDescription(desc) : NULL;
    size_t count = (size_t)CMSampleBufferGetNumSamples(buffer);
    CMBlockBufferRef block = CMSampleBufferGetDataBuffer(buffer);
    if (!fmt || fmt->mFormatID != kAudioFormatLinearPCM ||
        fmt->mSampleRate != 16000 || fmt->mChannelsPerFrame != 1 ||
        fmt->mBitsPerChannel != 16 || fmt->mBytesPerFrame != 2 ||
        !(fmt->mFormatFlags & kAudioFormatFlagIsSignedInteger) ||
        (fmt->mFormatFlags & (kAudioFormatFlagIsFloat | kAudioFormatFlagIsBigEndian)) ||
        !block || count > 16000 || CMBlockBufferGetDataLength(block) < count * sizeof(int16_t)) {
        input_error();
        return;
    }
    if (count == 0) return;
    NSMutableData *pcm = [NSMutableData dataWithLength:count * sizeof(int16_t)];
    if (CMBlockBufferCopyDataBytes(block, 0, pcm.length, pcm.mutableBytes) != kCMBlockBufferNoErr) {
        input_error();
        return;
    }
    int peak = 0;
    const int16_t *samples = pcm.bytes;
    for (size_t i = 0; i < count; i++) {
        int v = abs((int)samples[i]);
        if (v > peak) peak = v;
    }
    pthread_mutex_lock(&mu);
    if (!stop_requested && !canceled && !input_failed) {
        if (pending.length + pcm.length > sample_limit * sizeof(int16_t)) {
            input_failed = true;
        } else {
            [pending appendData:pcm];
            level = (float)peak / 32768.0f;
        }
        pthread_cond_signal(&changed);
    }
    pthread_mutex_unlock(&mu);
}
@end

static AVCaptureSession *open_capture(ActwireCapture *delegate, dispatch_queue_t queue) {
    AVCaptureDevice *device = [AVCaptureDevice defaultDeviceWithMediaType:AVMediaTypeAudio];
    NSError *error = nil;
    AVCaptureDeviceInput *input = device ? [AVCaptureDeviceInput deviceInputWithDevice:device error:&error] : nil;
    if (!input) return nil;
    AVCaptureAudioDataOutput *output = [AVCaptureAudioDataOutput new];
    output.audioSettings = @{
        AVFormatIDKey: @(kAudioFormatLinearPCM), AVSampleRateKey: @16000,
        AVNumberOfChannelsKey: @1, AVLinearPCMBitDepthKey: @16,
        AVLinearPCMIsFloatKey: @NO, AVLinearPCMIsBigEndianKey: @NO,
        AVLinearPCMIsNonInterleaved: @NO
    };
    AVCaptureSession *session = [AVCaptureSession new];
    if (![session canAddInput:input] || ![session canAddOutput:output]) return nil;
    [session addInput:input];
    [session addOutput:output];
    [output setSampleBufferDelegate:delegate queue:queue];
    [session startRunning];
    return session.isRunning ? session : nil;
}

static bool update_words(const uint8_t *bytes, size_t n, NSMutableArray<NSString *> *words, NSString **open) {
    if (!n || n > output_cap) return false;
    NSData *data = [NSData dataWithBytes:bytes length:n];
    id parsed = [NSJSONSerialization JSONObjectWithData:data options:0 error:nil];
    if (![parsed isKindOfClass:NSDictionary.class]) return false;
    NSDictionary *obj = parsed;
    NSArray *new_words = obj[@"words"];
    NSNumber *from = obj[@"from"];
    NSString *tail = obj[@"open"];
    if (![from isKindOfClass:NSNumber.class] || from.longLongValue < 0 ||
        from.unsignedLongLongValue > words.count || ![new_words isKindOfClass:NSArray.class] ||
        ![tail isKindOfClass:NSString.class]) return false;
    for (id word in new_words) {
        if (![word isKindOfClass:NSArray.class] || [word count] != 3 ||
            ![word[0] isKindOfClass:NSString.class]) return false;
    }
    NSUInteger start = from.unsignedIntegerValue;
    [words removeObjectsInRange:NSMakeRange(start, words.count - start)];
    for (NSArray *word in new_words) [words addObject:word[0]];
    *open = tail;
    return true;
}

static NSString *transcript(NSArray<NSString *> *words, NSString *open) {
    NSString *fixed = [words componentsJoinedByString:@" "];
    if (!open.length) return fixed;
    if (!fixed.length) return open;
    return [NSString stringWithFormat:@"%@ %@", fixed, open];
}

static uint32_t file_size(NSString *path) {
    unsigned long long n = [[[NSFileManager defaultManager] attributesOfItemAtPath:path error:nil] fileSize];
    return n > UINT32_MAX ? 0 : (uint32_t)n;
}

static NSString *model_folder(Prepare prepare, uint32_t *ready_size) {
    NSFileManager *fm = NSFileManager.defaultManager;
    NSURL *base = [fm URLsForDirectory:NSApplicationSupportDirectory inDomains:NSUserDomainMask].firstObject;
    if (!base) return nil;
    NSString *dir = [[base.path stringByAppendingPathComponent:@"Actwire/Models"] stringByAppendingPathComponent:model_key];
    if (![fm createDirectoryAtPath:dir withIntermediateDirectories:YES attributes:@{NSFilePosixPermissions:@0700} error:nil]) return nil;
    NSString *small = [dir stringByAppendingPathComponent:@"small"];
    NSString *ready = [dir stringByAppendingPathComponent:@"ready1"];
    NSString *marker = [dir stringByAppendingPathComponent:@"ready-size"];
    uint32_t existing = file_size(ready);
    NSString *saved = [NSString stringWithContentsOfFile:marker encoding:NSUTF8StringEncoding error:nil];
    if (existing > 0 && saved.longLongValue == existing) {
        *ready_size = existing;
        return dir;
    }
    [fm removeItemAtPath:ready error:nil];
    [fm removeItemAtPath:marker error:nil];
    if (file_size(small) != model_size) {
        [fm removeItemAtPath:small error:nil];
        NSString *bundled = [NSBundle.mainBundle.resourcePath stringByAppendingPathComponent:@"small"];
        if (file_size(bundled) != model_size || ![fm copyItemAtPath:bundled toPath:small error:nil]) return nil;
    }
    if (should_abort()) return nil;
    uint32_t size = prepare((const uint8_t *)dir.UTF8String, strlen(dir.UTF8String), (uint32_t)model_size, 1);
    if (!size || file_size(ready) != size ||
        ![[NSString stringWithFormat:@"%u", size] writeToFile:marker atomically:YES encoding:NSUTF8StringEncoding error:nil]) {
        [fm removeItemAtPath:ready error:nil];
        [fm removeItemAtPath:marker error:nil];
        return nil;
    }
    *ready_size = size;
    return dir;
}

static void session_worker(void *dll, TrapCode trap) {
    // Do not unload the Blood runtime; its internal workers may remain resident.
    Prepare prepare = (Prepare)dlsym(dll, "asr_prepare");
    Open open = (Open)dlsym(dll, "asr_open");
    Begin begin = (Begin)dlsym(dll, "asr_begin");
    Hear hear = (Hear)dlsym(dll, "asr_hear");
    Close close = (Close)dlsym(dll, "asr_close");
    if (!prepare || !open || !begin || !hear || !close) {
        publish(AW_FAILED, @"BloodASR ABI mismatch"); return;
    }
    publish(AW_REQUESTING, @"Preparing local English model");
    uint32_t size = 0;
    NSString *dir = model_folder(prepare, &size);
    if (should_abort()) return;
    if (!dir) { publish(AW_FAILED, @"Local model couldn't be prepared"); return; }
    uint64_t handle = open((const uint8_t *)dir.UTF8String, strlen(dir.UTF8String), size, 1);
    if (!handle) {
        [NSFileManager.defaultManager removeItemAtPath:[dir stringByAppendingPathComponent:@"ready-size"] error:nil];
        publish(AW_FAILED, @"Local model couldn't be opened"); return;
    }
    if (should_abort()) { close(handle); return; }
    begin(handle, 1, 0);
    if (trap() != 0 || should_abort()) { close(handle); publish(AW_FAILED, @"BloodASR couldn't initialise"); return; }
    __attribute__((objc_precise_lifetime)) ActwireCapture *delegate = [ActwireCapture new];
    dispatch_queue_t capture_queue = dispatch_queue_create("actwire.microphone", DISPATCH_QUEUE_SERIAL);
    AVCaptureSession *session = open_capture(delegate, capture_queue);
    if (!session) { close(handle); publish(AW_FAILED, @"Microphone couldn't start"); return; }
    id runtime_error = [NSNotificationCenter.defaultCenter addObserverForName:AVCaptureSessionRuntimeErrorNotification object:session queue:nil usingBlock:^(__unused NSNotification *note) { input_error(); }];
    publish(AW_LISTENING, @"Speak now");
    NSMutableArray<NSString *> *words = [NSMutableArray array];
    NSString *tail = @"";
    NSMutableData *output = [NSMutableData dataWithLength:output_cap];
    NSUInteger total = 0;
    bool bad = false;
    while (true) {
        @autoreleasepool {
            pthread_mutex_lock(&mu);
            struct timespec deadline;
            clock_gettime(CLOCK_REALTIME, &deadline);
            deadline.tv_sec += 8;
            while (!stop_requested && !canceled && !input_failed && pending.length < live_chunk * sizeof(int16_t)) {
                if (pthread_cond_timedwait(&changed, &mu, &deadline) == ETIMEDOUT) { input_failed = true; break; }
            }
            bool ending = stop_requested || canceled || input_failed;
            bool discard = canceled || input_failed;
            NSData *chunk = [pending copy];
            [pending setLength:0];
            pthread_mutex_unlock(&mu);
            if (discard) break;
            if (ending) {
                [session stopRunning];
                dispatch_sync(capture_queue, ^{});
                publish(AW_PROCESSING, @"Finishing transcription");
            }
            int16_t empty = 0;
            const int16_t *pcm = chunk.length ? chunk.bytes : &empty;
            uint32_t n = hear(handle, pcm, chunk.length / sizeof(int16_t), ending ? 2 : 1, output.mutableBytes, output.length);
            if (trap() != 0) { bad = true; break; }
            bool valid = update_words(output.bytes, n, words, &tail);
            if (ending) {
                if (!valid) bad = true;
                else {
                    NSString *text = transcript(words, @"");
                    publish(AW_FINAL, text.length ? text : @"No speech recognised");
                }
                break;
            }
            if (valid) {
                NSString *text = transcript(words, tail);
                publish(AW_LISTENING, text.length ? text : @"Speak now");
            }
            total += chunk.length / sizeof(int16_t);
            if (total >= utterance_limit) {
                pthread_mutex_lock(&mu); stop_requested = true; pthread_mutex_unlock(&mu);
            }
        }
    }
    [session stopRunning];
    dispatch_sync(capture_queue, ^{});
    [NSNotificationCenter.defaultCenter removeObserver:runtime_error];
    close(handle);
    pthread_mutex_lock(&mu);
    bool failed = input_failed;
    pthread_mutex_unlock(&mu);
    if (failed) publish(AW_FAILED, @"Microphone interrupted or unsupported PCM format");
    else if (bad) publish(AW_FAILED, @"BloodASR couldn't finish transcription");
}

static void run_with_runtime(void) {
    NSString *library = [NSBundle.mainBundle.privateFrameworksPath stringByAppendingPathComponent:@"libactwire_asr.dylib"];
    static void *dll = NULL;
    if (!dll && library) dll = dlopen(library.fileSystemRepresentation, RTLD_NOW | RTLD_LOCAL);
    if (!dll) { publish(AW_FAILED, @"Local BloodASR library unavailable"); return; }
    ThreadEnter enter = (ThreadEnter)dlsym(dll, "blood_thread_enter");
    ThreadLeave leave = (ThreadLeave)dlsym(dll, "blood_thread_leave");
    TrapCode trap = (TrapCode)dlsym(dll, "blood_last_trap_code");
    if (!enter || !leave || !trap) { publish(AW_FAILED, @"BloodASR runtime ABI mismatch"); return; }
    // The same dedicated pthread opens, uses and closes the thread-pinned handle.
    if (enter() != 0) { publish(AW_FAILED, @"BloodASR runtime thread unavailable"); return; }
    session_worker(dll, trap);
    leave();
}

static void *worker(void *unused) {
    (void)unused;
    @autoreleasepool {
        run_with_runtime();
        pthread_mutex_lock(&mu);
        pending = nil;
        level = 0;
        worker_active = false;
        if (canceled) { state = AW_IDLE; message = @""; }
        else if (state == AW_REQUESTING || state == AW_LISTENING || state == AW_PROCESSING) {
            state = AW_FAILED; message = @"Transcription stopped unexpectedly";
        }
        pthread_cond_broadcast(&changed);
        pthread_mutex_unlock(&mu);
    }
    return NULL;
}

static void launch(uint64_t token, BOOL granted) {
    pthread_mutex_lock(&mu);
    if (generation != token || state != AW_REQUESTING || canceled) { pthread_mutex_unlock(&mu); return; }
    if (!granted) { state = AW_FAILED; message = @"Allow Actwire in Privacy > Microphone"; pthread_mutex_unlock(&mu); return; }
    pending = [NSMutableData data];
    worker_active = true;
    pthread_t thread;
    if (pthread_create(&thread, NULL, worker, NULL) != 0) {
        worker_active = false; state = AW_FAILED; message = @"Couldn't start transcription worker"; pending = nil;
    } else pthread_detach(thread);
    pthread_mutex_unlock(&mu);
}

uint32_t actwire_mac_start(void) {
    pthread_mutex_lock(&mu);
    if (worker_active || state == AW_REQUESTING) { pthread_mutex_unlock(&mu); return 0; }
    state = AW_REQUESTING;
    message = @"Waiting for microphone permission";
    generation++;
    uint64_t token = generation;
    level = 0; canceled = false; stop_requested = false; input_failed = false;
    pthread_mutex_unlock(&mu);
    AVAuthorizationStatus auth = [AVCaptureDevice authorizationStatusForMediaType:AVMediaTypeAudio];
    if (auth == AVAuthorizationStatusNotDetermined)
        [AVCaptureDevice requestAccessForMediaType:AVMediaTypeAudio completionHandler:^(BOOL granted) { launch(token, granted); }];
    else launch(token, auth == AVAuthorizationStatusAuthorized);
    return 1;
}

void actwire_mac_stop(void) {
    pthread_mutex_lock(&mu);
    if (state == AW_LISTENING && worker_active) {
        stop_requested = true;
        state = AW_PROCESSING;
        message = @"Finishing transcription";
        pthread_cond_signal(&changed);
    } else if (state == AW_REQUESTING || state == AW_PROCESSING) {
        canceled = true; generation++; pthread_cond_signal(&changed);
        state = worker_active ? AW_PROCESSING : AW_IDLE; message = worker_active ? @"Cancelling" : @"";
    } else if (!worker_active) { state = AW_IDLE; message = @""; }
    pthread_mutex_unlock(&mu);
}

void actwire_mac_shutdown(void) {
    pthread_mutex_lock(&mu);
    generation++; canceled = true; stop_requested = true;
    pthread_cond_broadcast(&changed);
    while (worker_active) pthread_cond_wait(&changed, &mu);
    pthread_mutex_unlock(&mu);
}

// Snapshot is atomic with respect to the worker. Return a UTF-8 suffix for the
// narrow HUD, never cut inside a Unicode scalar. The whole take lives only in RAM.
uint32_t actwire_mac_snapshot(uint8_t *out, size_t cap, uint32_t *phase, float *peak) {
    pthread_mutex_lock(&mu);
    NSString *text = message;
    *phase = state;
    *peak = level;
    pthread_mutex_unlock(&mu);
    if (!cap) return 0;
    NSData *utf = [text dataUsingEncoding:NSUTF8StringEncoding];
    const uint8_t *bytes = utf.bytes;
    size_t n = utf.length;
    size_t from = n > cap ? n - cap : 0;
    while (from < n && (bytes[from] & 0xC0) == 0x80) from++;
    if (n > from) memcpy(out, bytes + from, n - from);
    return (uint32_t)(n - from);
}

// Full final string only; never reinterpret the HUD's rolling suffix as a command.
uint32_t actwire_mac_final(uint8_t *out, size_t cap) {
    @autoreleasepool {
        pthread_mutex_lock(&mu);
        NSString *text = state == AW_FINAL ? message : nil;
        pthread_mutex_unlock(&mu);
        NSData *utf = [text dataUsingEncoding:NSUTF8StringEncoding];
        if (!utf.length || utf.length > cap) return 0;
        memcpy(out,utf.bytes,utf.length);
        return (uint32_t)utf.length;
    }
}

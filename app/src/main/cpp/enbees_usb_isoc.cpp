#include <jni.h>
#include <android/log.h>
#include <errno.h>
#include <linux/usbdevice_fs.h>
#include <poll.h>
#include <stdint.h>
#include <stdlib.h>
#include <string.h>
#include <sys/ioctl.h>

#include <algorithm>
#include <atomic>
#include <chrono>
#include <mutex>
#include <thread>
#include <vector>

#define LOG_TAG "EnbeesUsbIsoc"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace {

constexpr int kNumUrbs = 4;
constexpr int kPacketsPerUrb = 8;
constexpr int kFeedbackUrbPackets = 1;
constexpr size_t kRingBufferBytes = 1024 * 1024; // 1 MiB lock-guarded PCM ring buffer

struct IsocSession {
    int fd = -1;
    int outEndpoint = 0;
    int feedbackEndpoint = -1;
    int maxPacketSize = 0;
    int sampleRateHz = 44100;
    int bytesPerSample = 2;
    int channels = 2;
    int frameBytes = 4;
    // Isochronous packet interval from the endpoint bInterval and bus
    // speed (1000 us full-speed, 125 us high-speed, scaled by bInterval).
    int packetIntervalUs = 1000;

    std::atomic<bool> running{false};
    std::atomic<bool> paused{false};
    std::atomic<uint64_t> flushGeneration{0};
    std::atomic<uint64_t> framesSubmitted{0};
    std::atomic<double> feedbackFramesPerPacket{0.0};
    std::atomic<float> volumeGain{1.0f};

    std::mutex ringMutex;
    std::vector<uint8_t> ringBuffer;
    size_t readPos = 0;
    size_t writePos = 0;
    size_t bufferedBytes = 0;

    std::thread ioThread;

    IsocSession() : ringBuffer(kRingBufferBytes, 0) {}

    size_t writePcm(const uint8_t* data, size_t len) {
        std::lock_guard<std::mutex> lock(ringMutex);
        size_t freeBytes = ringBuffer.size() - bufferedBytes;
        size_t toWrite = std::min(len, freeBytes);
        if (toWrite == 0) return 0;

        size_t first = std::min(toWrite, ringBuffer.size() - writePos);
        memcpy(ringBuffer.data() + writePos, data, first);
        size_t remaining = toWrite - first;
        if (remaining > 0) {
            memcpy(ringBuffer.data(), data + first, remaining);
        }
        writePos = (writePos + toWrite) % ringBuffer.size();
        bufferedBytes += toWrite;
        return toWrite;
    }

    size_t readPcm(uint8_t* dst, size_t len) {
        std::lock_guard<std::mutex> lock(ringMutex);
        size_t toRead = std::min(len, bufferedBytes);
        if (toRead > 0) {
            size_t first = std::min(toRead, ringBuffer.size() - readPos);
            memcpy(dst, ringBuffer.data() + readPos, first);
            size_t remaining = toRead - first;
            if (remaining > 0) {
                memcpy(dst + first, ringBuffer.data(), remaining);
            }
            readPos = (readPos + toRead) % ringBuffer.size();
            bufferedBytes -= toRead;
        }
        if (toRead < len) {
            // Pad underrun tail with silence to keep DAC clock locked without pops.
            memset(dst + toRead, 0, len - toRead);
        }
        // Apply user volume at consumption time, not write time:
        // the ring holds seconds of PCM, so write-time scaling made
        // volume changes lag seconds behind (2026-12-31).
        float gain = volumeGain.load(std::memory_order_relaxed);
        if (gain < 0.999f && toRead > 0) {
            float perceptual = gain * gain;
            int slot = bytesPerSample < 2 ? 2 : (bytesPerSample > 4 ? 4 : bytesPerSample);
            for (size_t i = 0; i + slot <= toRead; i += slot) {
                int32_t sample = 0;
                for (int b = slot - 1; b >= 0; b--) {
                    sample = (sample << 8) | dst[i + b];
                }
                int shift = 32 - slot * 8;
                sample = (sample << shift) >> shift;
                int32_t out = static_cast<int32_t>(sample * perceptual);
                for (int b = 0; b < slot; b++) {
                    dst[i + b] = static_cast<uint8_t>((out >> (b * 8)) & 0xFF);
                }
            }
        }
        return toRead;
    }

    void flushRing() {
        {
            std::lock_guard<std::mutex> lock(ringMutex);
            readPos = 0;
            writePos = 0;
            bufferedBytes = 0;
        }
        // Position must restart from the seek target: reset the frame
        // counter and tell the IO thread to drop its fractional packet
        // accumulator, otherwise position stays offset after every seek.
        framesSubmitted.store(0, std::memory_order_release);
        feedbackFramesPerPacket.store(0.0, std::memory_order_release);
        flushGeneration.fetch_add(1, std::memory_order_acq_rel);
    }

    size_t getBufferedBytes() {
        std::lock_guard<std::mutex> lock(ringMutex);
        return bufferedBytes;
    }
};

struct UrbSlot {
    struct usbdevfs_urb* urb = nullptr;
    std::vector<uint8_t> data;
    bool inFlight = false;
};

struct usbdevfs_urb* allocIsocUrb(int numPackets) {
    size_t sz = sizeof(struct usbdevfs_urb) +
                static_cast<size_t>(numPackets) * sizeof(struct usbdevfs_iso_packet_desc);
    auto* urb = static_cast<struct usbdevfs_urb*>(calloc(1, sz));
    return urb;
}

// Returns feedback frames per isochronous packet. Both UAC feedback
// formats report samples per 1 ms; scale by the real packet interval
// (bInterval) instead of assuming UAC2 means high-speed microframes.
double parseUacFeedback(const uint8_t* data, int len, int packetIntervalUs) {
    double perMs = 0.0;
    if (len == 3) {
        // UAC 1.0: 10.14 fixed point (samples per 1ms frame)
        uint32_t raw = static_cast<uint32_t>(data[0]) |
                       (static_cast<uint32_t>(data[1]) << 8) |
                       (static_cast<uint32_t>(data[2]) << 16);
        perMs = static_cast<double>(raw) / 16384.0;
    } else if (len >= 4) {
        // UAC 2.0: 16.16 fixed point (samples per 1ms)
        uint32_t raw = static_cast<uint32_t>(data[0]) |
                       (static_cast<uint32_t>(data[1]) << 8) |
                       (static_cast<uint32_t>(data[2]) << 16) |
                       (static_cast<uint32_t>(data[3]) << 24);
        perMs = static_cast<double>(raw) / 65536.0;
    }
    return perMs * static_cast<double>(packetIntervalUs) / 1000.0;
}

void fillAndSubmitOutUrb(IsocSession* s, UrbSlot& slot, double& fracAccum) {
    const double nominalFramesPerPkt =
        s->feedbackFramesPerPacket.load(std::memory_order_relaxed) > 0.0
            ? s->feedbackFramesPerPacket.load(std::memory_order_relaxed)
            : static_cast<double>(s->sampleRateHz) *
                  static_cast<double>(s->packetIntervalUs) / 1000000.0;

    size_t offset = 0;
    int totalFramesInUrb = 0;
    for (int i = 0; i < kPacketsPerUrb; ++i) {
        fracAccum += nominalFramesPerPkt;
        int frames = static_cast<int>(fracAccum);
        fracAccum -= frames;
        int packetBytes = frames * s->frameBytes;
        if (packetBytes > s->maxPacketSize) {
            packetBytes = (s->maxPacketSize / s->frameBytes) * s->frameBytes;
            frames = packetBytes / s->frameBytes;
        }
        if (packetBytes < 0) packetBytes = 0;
        slot.urb->iso_frame_desc[i].length = packetBytes;
        slot.urb->iso_frame_desc[i].actual_length = 0;
        slot.urb->iso_frame_desc[i].status = 0;
        offset += static_cast<size_t>(packetBytes);
        totalFramesInUrb += frames;
    }

    const bool paused = s->paused.load(std::memory_order_acquire);
    if (paused) {
        // Real pause: keep the DAC clock locked with silence, consume
        // nothing from the ring, and do not advance the position.
        memset(slot.data.data(), 0, offset);
    } else {
        s->readPcm(slot.data.data(), offset);
    }

    slot.urb->type = USBDEVFS_URB_TYPE_ISO;
    slot.urb->endpoint = static_cast<unsigned char>(s->outEndpoint);
    slot.urb->flags = USBDEVFS_URB_ISO_ASAP;
    slot.urb->buffer = slot.data.data();
    slot.urb->buffer_length = static_cast<int>(offset);
    slot.urb->number_of_packets = kPacketsPerUrb;
    slot.urb->usercontext = &slot;

    if (ioctl(s->fd, USBDEVFS_SUBMITURB, slot.urb) == 0) {
        slot.inFlight = true;
        if (!paused) {
            s->framesSubmitted.fetch_add(static_cast<uint64_t>(totalFramesInUrb), std::memory_order_relaxed);
        }
    } else {
        LOGW("SUBMITURB OUT failed errno=%d", errno);
        slot.inFlight = false;
    }
}

void submitFeedbackUrb(IsocSession* s, UrbSlot& fbSlot) {
    if (s->feedbackEndpoint < 0) return;
    fbSlot.urb->type = USBDEVFS_URB_TYPE_ISO;
    fbSlot.urb->endpoint = static_cast<unsigned char>(s->feedbackEndpoint);
    fbSlot.urb->flags = USBDEVFS_URB_ISO_ASAP;
    fbSlot.urb->buffer = fbSlot.data.data();
    fbSlot.urb->buffer_length = static_cast<int>(fbSlot.data.size());
    fbSlot.urb->number_of_packets = kFeedbackUrbPackets;
    fbSlot.urb->iso_frame_desc[0].length = static_cast<unsigned int>(fbSlot.data.size());
    fbSlot.urb->iso_frame_desc[0].actual_length = 0;
    fbSlot.urb->iso_frame_desc[0].status = 0;
    fbSlot.urb->usercontext = &fbSlot;

    if (ioctl(s->fd, USBDEVFS_SUBMITURB, fbSlot.urb) == 0) {
        fbSlot.inFlight = true;
    } else {
        fbSlot.inFlight = false;
    }
}

void ioLoop(IsocSession* s) {
    std::vector<UrbSlot> outSlots(kNumUrbs);
    const size_t maxUrbBytes = static_cast<size_t>(kPacketsPerUrb) * static_cast<size_t>(s->maxPacketSize);
    for (int i = 0; i < kNumUrbs; ++i) {
        outSlots[i].urb = allocIsocUrb(kPacketsPerUrb);
        outSlots[i].data.assign(std::max<size_t>(maxUrbBytes, 64), 0);
    }

    UrbSlot fbSlot;
    if (s->feedbackEndpoint >= 0) {
        fbSlot.urb = allocIsocUrb(kFeedbackUrbPackets);
        fbSlot.data.assign(8, 0);
    }

    double fracAccum = 0.0;
    uint64_t seenFlushGeneration = s->flushGeneration.load(std::memory_order_acquire);
    for (auto& slot : outSlots) {
        if (slot.urb != nullptr) {
            fillAndSubmitOutUrb(s, slot, fracAccum);
        }
    }
    if (fbSlot.urb != nullptr) {
        submitFeedbackUrb(s, fbSlot);
    }

    struct pollfd pfd;
    pfd.fd = s->fd;
    pfd.events = POLLOUT;

    while (s->running.load(std::memory_order_acquire)) {
        uint64_t generation = s->flushGeneration.load(std::memory_order_acquire);
        if (generation != seenFlushGeneration) {
            seenFlushGeneration = generation;
            fracAccum = 0.0;
        }
        struct usbdevfs_urb* reaped = nullptr;
        int rc = ioctl(s->fd, USBDEVFS_REAPURBNDELAY, &reaped);
        if (rc == 0 && reaped != nullptr) {
            auto* slot = static_cast<UrbSlot*>(reaped->usercontext);
            if (slot != nullptr) {
                slot->inFlight = false;
                if (slot == &fbSlot) {
                    int actual = reaped->iso_frame_desc[0].actual_length;
                    if (reaped->status == 0 && (actual == 3 || actual >= 4)) {
                        double fb = parseUacFeedback(fbSlot.data.data(), actual, s->packetIntervalUs);
                        double nominal = static_cast<double>(s->sampleRateHz) *
                                         static_cast<double>(s->packetIntervalUs) / 1000000.0;
                        if (fb > nominal * 0.85 && fb < nominal * 1.15) {
                            s->feedbackFramesPerPacket.store(fb, std::memory_order_relaxed);
                        }
                    }
                    if (s->running.load(std::memory_order_acquire)) {
                        submitFeedbackUrb(s, fbSlot);
                    }
                } else {
                    if (s->running.load(std::memory_order_acquire)) {
                        fillAndSubmitOutUrb(s, *slot, fracAccum);
                    }
                }
            }
        } else if (errno == EAGAIN) {
            poll(&pfd, 1, 5);
        } else if (errno == ENODEV) {
            LOGW("USB DAC disconnected (ENODEV)");
            s->running.store(false, std::memory_order_release);
            break;
        } else {
            std::this_thread::sleep_for(std::chrono::milliseconds(1));
        }
    }

    for (auto& slot : outSlots) {
        if (slot.inFlight && slot.urb != nullptr) {
            ioctl(s->fd, USBDEVFS_DISCARDURB, slot.urb);
        }
    }
    if (fbSlot.inFlight && fbSlot.urb != nullptr) {
        ioctl(s->fd, USBDEVFS_DISCARDURB, fbSlot.urb);
    }

    // Drain discarded URBs briefly before freeing memory.
    for (int tries = 0; tries < 16; ++tries) {
        struct usbdevfs_urb* reaped = nullptr;
        if (ioctl(s->fd, USBDEVFS_REAPURBNDELAY, &reaped) != 0) break;
    }

    for (auto& slot : outSlots) {
        free(slot.urb);
        slot.urb = nullptr;
    }
    free(fbSlot.urb);
    fbSlot.urb = nullptr;
}

} // namespace

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeStart(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jint fd,
        jint outEndpoint,
        jint feedbackEndpoint,
        jint maxPacketSize,
        jint sampleRateHz,
        jint bytesPerSample,
        jint channels,
        jint packetIntervalUs) {
    if (fd < 0 || maxPacketSize <= 0 || sampleRateHz <= 0 || bytesPerSample <= 0 ||
        channels <= 0 || packetIntervalUs <= 0) {
        LOGE("Invalid USB isoc parameters");
        return 0L;
    }

    auto* session = new IsocSession();
    session->fd = fd;
    session->outEndpoint = outEndpoint;
    session->feedbackEndpoint = feedbackEndpoint;
    session->maxPacketSize = maxPacketSize;
    session->sampleRateHz = sampleRateHz;
    session->bytesPerSample = bytesPerSample;
    session->channels = channels;
    session->frameBytes = std::max(1, bytesPerSample * channels);
    session->packetIntervalUs = packetIntervalUs;
    session->running.store(true, std::memory_order_release);

    LOGI("Starting USB isoc session: ep=0x%x fb=0x%x mps=%d rate=%d %dB x %dch interval=%dus",
         outEndpoint, feedbackEndpoint, maxPacketSize, sampleRateHz, bytesPerSample, channels,
         session->packetIntervalUs);
    session->ioThread = std::thread(ioLoop, session);
    return reinterpret_cast<jlong>(session);
}

extern "C" JNIEXPORT jint JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeWrite(
        JNIEnv* env,
        jobject /* thiz */,
        jlong handle,
        jbyteArray data,
        jint offset,
        jint length) {
    if (handle == 0L || data == nullptr || length <= 0 || offset < 0) return 0;
    auto* session = reinterpret_cast<IsocSession*>(handle);
    if (!session->running.load(std::memory_order_acquire)) return -1;

    jint arrayLen = env->GetArrayLength(data);
    if (offset >= arrayLen) return 0;
    jint safeLen = std::min(length, arrayLen - offset);

    jbyte* ptr = env->GetByteArrayElements(data, nullptr);
    if (ptr == nullptr) return 0;
    size_t written = session->writePcm(reinterpret_cast<const uint8_t*>(ptr + offset), static_cast<size_t>(safeLen));
    env->ReleaseByteArrayElements(data, ptr, JNI_ABORT);
    return static_cast<jint>(written);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeSetVolumeGain(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handle,
        jfloat gain) {
    if (handle == 0L) return;
    auto* session = reinterpret_cast<IsocSession*>(handle);
    float clamped = gain < 0.0f ? 0.0f : (gain > 1.0f ? 1.0f : gain);
    session->volumeGain.store(clamped, std::memory_order_release);
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeFlush(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handle) {
    if (handle == 0L) return;
    auto* session = reinterpret_cast<IsocSession*>(handle);
    session->flushRing();
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeSetPaused(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handle,
        jboolean paused) {
    if (handle == 0L) return;
    auto* session = reinterpret_cast<IsocSession*>(handle);
    session->paused.store(paused == JNI_TRUE, std::memory_order_release);
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeGetFramesSubmitted(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handle) {
    if (handle == 0L) return 0L;
    auto* session = reinterpret_cast<IsocSession*>(handle);
    return static_cast<jlong>(session->framesSubmitted.load(std::memory_order_relaxed));
}

extern "C" JNIEXPORT jlong JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeGetBufferedBytes(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handle) {
    if (handle == 0L) return 0L;
    auto* session = reinterpret_cast<IsocSession*>(handle);
    return static_cast<jlong>(session->getBufferedBytes());
}

extern "C" JNIEXPORT void JNICALL
Java_com_example_player_usb_UsbUserSpaceDriver_nativeStop(
        JNIEnv* /* env */,
        jobject /* thiz */,
        jlong handle) {
    if (handle == 0L) return;
    auto* session = reinterpret_cast<IsocSession*>(handle);
    session->running.store(false, std::memory_order_release);
    if (session->ioThread.joinable()) {
        session->ioThread.join();
    }
    delete session;
    LOGI("Stopped USB isoc session");
}

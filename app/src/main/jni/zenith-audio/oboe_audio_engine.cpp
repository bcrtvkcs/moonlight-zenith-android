#include "oboe_audio_engine.h"

#include <algorithm>
#include <cstring>
#include <sstream>

#include <android/log.h>
#include <oboe/OboeExtensions.h>

#define LOG_TAG "ZenithOboeAudio"
#define LOGI(...) __android_log_print(ANDROID_LOG_INFO, LOG_TAG, __VA_ARGS__)
#define LOGW(...) __android_log_print(ANDROID_LOG_WARN, LOG_TAG, __VA_ARGS__)
#define LOGE(...) __android_log_print(ANDROID_LOG_ERROR, LOG_TAG, __VA_ARGS__)

namespace zenith {

namespace {

uint32_t nextPowerOfTwo(uint32_t value) {
    uint32_t p = 1;
    while (p < value && p < (1u << 20)) {
        p <<= 1;
    }
    return p;
}

const char* audioApiToString(oboe::AudioApi api) {
    switch (api) {
        case oboe::AudioApi::AAudio: return "AAudio";
        case oboe::AudioApi::OpenSLES: return "OpenSLES";
        default: return "Unspecified";
    }
}

const char* sharingModeToString(oboe::SharingMode mode) {
    switch (mode) {
        case oboe::SharingMode::Exclusive: return "Exclusive";
        case oboe::SharingMode::Shared: return "Shared";
        default: return "Unknown";
    }
}

const char* perfModeToString(oboe::PerformanceMode mode) {
    switch (mode) {
        case oboe::PerformanceMode::LowLatency: return "LowLatency";
        case oboe::PerformanceMode::PowerSaving: return "PowerSaving";
        case oboe::PerformanceMode::PowerSavingOffloaded: return "Offloaded";
        default: return "None";
    }
}

} // namespace

OboeAudioEngine::OboeAudioEngine(int32_t sampleRate, int32_t channelCount, int32_t samplesPerFrame,
                                 bool enableAudioFx, int32_t sdkInt)
        : sampleRate_(sampleRate > 0 ? sampleRate : 48000),
          channelCount_(std::max(1, channelCount)),
          samplesPerFrame_(samplesPerFrame > 0 ? samplesPerFrame : 240),
          enableAudioFx_(enableAudioFx),
          sdkInt_(sdkInt) {
    // Allocate >= ~170 ms ring buffer (power of two frames) so producer/consumer wrap cheaply.
    const uint32_t minFrames = static_cast<uint32_t>((sampleRate_ * 170LL) / 1000LL);
    capacityFrames_ = nextPowerOfTwo(std::max<uint32_t>(4096u, minFrames));
    capacityMask_ = capacityFrames_ - 1u;

    // Default latency cap: 40 ms (matches AndroidAudioRenderer upper bound), refined after open()
    // using actual hardware burst size.
    maxBufferedFrames_ = std::max<uint32_t>(
            static_cast<uint32_t>((sampleRate_ * 40LL) / 1000LL),
            static_cast<uint32_t>(samplesPerFrame_ * 4));
    maxBufferedFrames_ = std::min(maxBufferedFrames_, capacityFrames_ - static_cast<uint32_t>(samplesPerFrame_));

    // Prime with 1 decoded Opus frame (~5 ms) before reading to avoid initial zero-frame underrun.
    primeFrames_ = static_cast<uint32_t>(samplesPerFrame_);

    ringBuffer_.assign(static_cast<size_t>(capacityFrames_) * static_cast<size_t>(channelCount_), 0);
}

OboeAudioEngine::~OboeAudioEngine() {
    close();
}

bool OboeAudioEngine::isMMapSupported() {
    return oboe::OboeExtensions::isMMapSupported();
}

oboe::ChannelMask OboeAudioEngine::resolveChannelMask() const {
    switch (channelCount_) {
        case 2: return oboe::ChannelMask::Stereo;
        case 4: return oboe::ChannelMask::Quad;
        case 6: return oboe::ChannelMask::CM5Point1;
        case 8: return oboe::ChannelMask::CM7Point1;
        default: return oboe::ChannelMask::Unspecified;
    }
}

void OboeAudioEngine::resetRingBufferLocked() {
    std::lock_guard<std::mutex> producerLock(producerMutex_);
    writeFrame_.store(0, std::memory_order_relaxed);
    readFrame_.store(0, std::memory_order_relaxed);
    primed_.store(false, std::memory_order_relaxed);
}

int32_t OboeAudioEngine::open() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (closed_) {
        return -1;
    }
    resetRingBufferLocked();
    return openStreamLocked();
}

int32_t OboeAudioEngine::openStreamLocked() {
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }

    struct AttemptConfig {
        oboe::PerformanceMode perfMode;
        oboe::SharingMode sharingMode;
        bool useChannelMask;
    };

    const bool useSurroundMask = (sdkInt_ >= 32 && channelCount_ > 2 &&
                                  resolveChannelMask() != oboe::ChannelMask::Unspecified);

    std::vector<AttemptConfig> attempts;
    if (enableAudioFx_) {
        // AudioEffect sessions require SessionId::Allocate and shared non-low-latency path
        attempts.push_back({oboe::PerformanceMode::None, oboe::SharingMode::Shared, useSurroundMask});
        if (useSurroundMask) {
            attempts.push_back({oboe::PerformanceMode::None, oboe::SharingMode::Shared, false});
        }
    } else {
        attempts.push_back({oboe::PerformanceMode::LowLatency, oboe::SharingMode::Exclusive, useSurroundMask});
        attempts.push_back({oboe::PerformanceMode::LowLatency, oboe::SharingMode::Shared, useSurroundMask});
        if (useSurroundMask) {
            attempts.push_back({oboe::PerformanceMode::LowLatency, oboe::SharingMode::Shared, false});
        }
        attempts.push_back({oboe::PerformanceMode::None, oboe::SharingMode::Shared, false});
    }

    auto self = shared_from_this();
    oboe::Result lastResult = oboe::Result::ErrorInternal;

    for (size_t i = 0; i < attempts.size(); ++i) {
        const auto& cfg = attempts[i];
        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
                ->setFormat(oboe::AudioFormat::I16)
                ->setSampleRate(sampleRate_)
                ->setSampleRateConversionQuality(oboe::SampleRateConversionQuality::Medium)
                ->setPerformanceMode(cfg.perfMode)
                ->setSharingMode(cfg.sharingMode)
                ->setUsage(oboe::Usage::Game)
                ->setContentType(oboe::ContentType::Music)
                ->setDataCallback(self)
                ->setErrorCallback(self);

        if (cfg.useChannelMask) {
            builder.setChannelMask(resolveChannelMask());
        } else {
            builder.setChannelCount(channelCount_);
        }

        if (enableAudioFx_) {
            builder.setSessionId(oboe::SessionId::Allocate);
        }

        std::shared_ptr<oboe::AudioStream> candidate;
        lastResult = builder.openStream(candidate);
        if (lastResult == oboe::Result::OK && candidate) {
            // Verify channel count matches decoded Opus layout
            if (candidate->getChannelCount() != channelCount_) {
                LOGW("Oboe attempt %zu opened with channelCount=%d (expected %d); retrying",
                     i, candidate->getChannelCount(), channelCount_);
                candidate->close();
                lastResult = oboe::Result::ErrorInvalidFormat;
                continue;
            }

            const int32_t burst = candidate->getFramesPerBurst();
            if (burst > 0 && candidate->getPerformanceMode() == oboe::PerformanceMode::LowLatency) {
                // Google Oboe recommended low-latency starting buffer: 2 bursts
                int32_t targetBuf = burst * 2;
                int32_t capacity = candidate->getBufferCapacityInFrames();
                if (capacity > 0 && targetBuf > capacity) {
                    targetBuf = capacity;
                }
                auto setBufRes = candidate->setBufferSizeInFrames(targetBuf);
                if (!setBufRes) {
                    LOGW("Oboe setBufferSizeInFrames(%d) failed: %s",
                         targetBuf, oboe::convertToText(setBufRes.error()));
                }
            }

            stream_ = std::move(candidate);
            actualFramesPerBurst_ = stream_->getFramesPerBurst();
            actualBufferSizeInFrames_ = stream_->getBufferSizeInFrames();
            actualAudioApi_ = stream_->getAudioApi();
            actualSharingMode_ = stream_->getSharingMode();
            actualPerformanceMode_ = stream_->getPerformanceMode();
            actualMMapUsed_ = oboe::OboeExtensions::isMMapUsed(stream_.get());
            sessionId_.store(stream_->getSessionId(), std::memory_order_relaxed);

            // Ensure ring buffer ceiling accommodates at least 4 hardware bursts or 40 ms
            const uint32_t fortyMsFrames = static_cast<uint32_t>((sampleRate_ * 40LL) / 1000LL);
            const uint32_t burstCap = actualFramesPerBurst_ > 0
                    ? static_cast<uint32_t>(actualFramesPerBurst_ * 4)
                    : fortyMsFrames;
            maxBufferedFrames_ = std::min(
                    capacityFrames_ - static_cast<uint32_t>(samplesPerFrame_),
                    std::max(fortyMsFrames, burstCap));
            primeFrames_ = std::min<uint32_t>(
                    maxBufferedFrames_ / 2u,
                    std::max<uint32_t>(static_cast<uint32_t>(samplesPerFrame_),
                                       actualFramesPerBurst_ > 0 ? static_cast<uint32_t>(actualFramesPerBurst_) : 0u));

            LOGI("Oboe stream opened (attempt %zu): api=%s, perf=%s, sharing=%s, mmap=%d, "
                 "rate=%d, ch=%d, burst=%d, buf=%d, cap=%d, sessionId=%d",
                 i,
                 audioApiToString(actualAudioApi_),
                 perfModeToString(actualPerformanceMode_),
                 sharingModeToString(actualSharingMode_),
                 actualMMapUsed_ ? 1 : 0,
                 stream_->getSampleRate(),
                 stream_->getChannelCount(),
                 actualFramesPerBurst_,
                 actualBufferSizeInFrames_,
                 stream_->getBufferCapacityInFrames(),
                 sessionId_.load(std::memory_order_relaxed));
            return 0;
        }

        LOGW("Oboe open attempt %zu failed: %s", i, oboe::convertToText(lastResult));
    }

    LOGE("All Oboe openStream attempts failed (last error: %s)", oboe::convertToText(lastResult));
    return static_cast<int32_t>(lastResult) != 0 ? static_cast<int32_t>(lastResult) : -1;
}

int32_t OboeAudioEngine::start() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (closed_ || !stream_) {
        return -1;
    }
    started_ = true;
    oboe::Result res = stream_->requestStart();
    if (res != oboe::Result::OK) {
        LOGE("Oboe requestStart failed: %s", oboe::convertToText(res));
        return static_cast<int32_t>(res);
    }
    return 0;
}

void OboeAudioEngine::stop() {
    std::shared_ptr<oboe::AudioStream> streamToStop;
    {
        std::lock_guard<std::mutex> lock(streamMutex_);
        started_ = false;
        streamToStop = stream_;
    }
    if (streamToStop) {
        oboe::Result res = streamToStop->stop();
        if (res != oboe::Result::OK && res != oboe::Result::ErrorClosed) {
            LOGW("Oboe stop returned: %s", oboe::convertToText(res));
        }
    }
}

void OboeAudioEngine::close() {
    std::shared_ptr<oboe::AudioStream> streamToClose;
    {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (closed_) {
            return;
        }
        closed_ = true;
        started_ = false;
        streamToClose = std::move(stream_);
    }
    // Stop and close outside streamMutex_ to avoid any deadlock with onErrorAfterClose()
    if (streamToClose) {
        streamToClose->stop();
        streamToClose->close();
        streamToClose.reset();
    }
    resetRingBufferLocked();
    LOGI("Oboe closed (underruns=%llu, droppedPackets=%llu)",
         static_cast<unsigned long long>(underrunCount_.load(std::memory_order_relaxed)),
         static_cast<unsigned long long>(droppedPackets_.load(std::memory_order_relaxed)));
}

void OboeAudioEngine::writeSamples(const int16_t* samples, int32_t numSamples) {
    if (!samples || numSamples <= 0) {
        return;
    }
    const uint32_t numFrames = static_cast<uint32_t>(numSamples / channelCount_);
    if (numFrames == 0 || numFrames > capacityFrames_) {
        return;
    }

    std::lock_guard<std::mutex> producerLock(producerMutex_);

    const uint64_t readPos = readFrame_.load(std::memory_order_acquire);
    const uint64_t writePos = writeFrame_.load(std::memory_order_relaxed);
    const uint64_t buffered = (writePos >= readPos) ? (writePos - readPos) : 0;

    // Bound playback latency cleanly (mirrors AndroidAudioRenderer 40 ms cap)
    if (buffered + numFrames > maxBufferedFrames_ || buffered + numFrames > capacityFrames_) {
        droppedPackets_.fetch_add(1, std::memory_order_relaxed);
        return;
    }

    const uint32_t startIndex = static_cast<uint32_t>(writePos & capacityMask_);
    const uint32_t firstChunkFrames = std::min(numFrames, capacityFrames_ - startIndex);
    const uint32_t secondChunkFrames = numFrames - firstChunkFrames;

    std::memcpy(&ringBuffer_[static_cast<size_t>(startIndex) * channelCount_],
                samples,
                static_cast<size_t>(firstChunkFrames) * channelCount_ * sizeof(int16_t));

    if (secondChunkFrames > 0) {
        std::memcpy(&ringBuffer_[0],
                    samples + static_cast<size_t>(firstChunkFrames) * channelCount_,
                    static_cast<size_t>(secondChunkFrames) * channelCount_ * sizeof(int16_t));
    }

    writeFrame_.store(writePos + numFrames, std::memory_order_release);
}

oboe::DataCallbackResult OboeAudioEngine::onAudioReady(
        oboe::AudioStream* /* audioStream */,
        void* audioData,
        int32_t numFrames) {
    if (!audioData || numFrames <= 0) {
        return oboe::DataCallbackResult::Continue;
    }

    auto* out = static_cast<int16_t*>(audioData);
    const uint32_t requestedFrames = static_cast<uint32_t>(numFrames);
    const uint64_t readPos = readFrame_.load(std::memory_order_relaxed);
    const uint64_t writePos = writeFrame_.load(std::memory_order_acquire);
    const uint64_t available = (writePos >= readPos) ? (writePos - readPos) : 0;

    if (!primed_.load(std::memory_order_relaxed)) {
        if (available < primeFrames_) {
            std::memset(out, 0, static_cast<size_t>(requestedFrames) * channelCount_ * sizeof(int16_t));
            return oboe::DataCallbackResult::Continue;
        }
        primed_.store(true, std::memory_order_relaxed);
    }

    const uint32_t framesToRead = static_cast<uint32_t>(
            std::min<uint64_t>(requestedFrames, available));

    if (framesToRead > 0) {
        const uint32_t startIndex = static_cast<uint32_t>(readPos & capacityMask_);
        const uint32_t firstChunkFrames = std::min(framesToRead, capacityFrames_ - startIndex);
        const uint32_t secondChunkFrames = framesToRead - firstChunkFrames;

        std::memcpy(out,
                    &ringBuffer_[static_cast<size_t>(startIndex) * channelCount_],
                    static_cast<size_t>(firstChunkFrames) * channelCount_ * sizeof(int16_t));

        if (secondChunkFrames > 0) {
            std::memcpy(out + static_cast<size_t>(firstChunkFrames) * channelCount_,
                        &ringBuffer_[0],
                        static_cast<size_t>(secondChunkFrames) * channelCount_ * sizeof(int16_t));
        }

        readFrame_.store(readPos + framesToRead, std::memory_order_release);
    }

    if (framesToRead < requestedFrames) {
        const uint32_t missingFrames = requestedFrames - framesToRead;
        std::memset(out + static_cast<size_t>(framesToRead) * channelCount_,
                    0,
                    static_cast<size_t>(missingFrames) * channelCount_ * sizeof(int16_t));
        underrunCount_.fetch_add(1, std::memory_order_relaxed);
    }

    return oboe::DataCallbackResult::Continue;
}

void OboeAudioEngine::onErrorAfterClose(oboe::AudioStream* oldStream, oboe::Result error) {
    LOGW("Oboe stream error after close: %s — attempting automatic reopen",
         oboe::convertToText(error));

    std::lock_guard<std::mutex> lock(streamMutex_);
    if (closed_) {
        return;
    }
    if (stream_ && stream_.get() != oldStream) {
        // Already reopened by another path
        return;
    }

    stream_.reset();
    resetRingBufferLocked();

    if (openStreamLocked() == 0 && started_ && stream_) {
        oboe::Result res = stream_->requestStart();
        if (res != oboe::Result::OK) {
            LOGE("Oboe restart after disconnect failed: %s", oboe::convertToText(res));
        } else {
            LOGI("Oboe stream seamlessly recovered on new audio route");
        }
    }
}

int32_t OboeAudioEngine::getSessionId() const {
    return sessionId_.load(std::memory_order_relaxed);
}

std::string OboeAudioEngine::getDiagnosticsSummary() const {
    std::lock_guard<std::mutex> lock(streamMutex_);
    std::ostringstream oss;
    oss << audioApiToString(actualAudioApi_)
        << " / " << perfModeToString(actualPerformanceMode_)
        << " / " << sharingModeToString(actualSharingMode_)
        << (actualMMapUsed_ ? " (MMAP)" : "")
        << " | burst=" << actualFramesPerBurst_
        << " buf=" << actualBufferSizeInFrames_;
    return oss.str();
}

} // namespace zenith

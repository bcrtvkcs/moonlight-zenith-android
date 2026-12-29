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

void applyFadeOut(int16_t* samples, uint32_t totalFrames, int32_t channelCount) {
    constexpr uint32_t kFadeFrames = 16;
    const uint32_t fade = std::min(totalFrames, kFadeFrames);
    if (fade == 0) {
        return;
    }
    const uint32_t startFrame = totalFrames - fade;
    for (uint32_t f = 0; f < fade; ++f) {
        const float gain = static_cast<float>(fade - 1u - f) / static_cast<float>(fade);
        int16_t* framePtr = samples + static_cast<size_t>(startFrame + f) * channelCount;
        for (int32_t c = 0; c < channelCount; ++c) {
            framePtr[c] = static_cast<int16_t>(framePtr[c] * gain);
        }
    }
}

void applyFadeIn(int16_t* samples, uint32_t totalFrames, int32_t channelCount) {
    constexpr uint32_t kFadeFrames = 16;
    const uint32_t fade = std::min(totalFrames, kFadeFrames);
    if (fade == 0) {
        return;
    }
    for (uint32_t f = 0; f < fade; ++f) {
        const float gain = static_cast<float>(f) / static_cast<float>(fade);
        int16_t* framePtr = samples + static_cast<size_t>(f) * channelCount;
        for (int32_t c = 0; c < channelCount; ++c) {
            framePtr[c] = static_cast<int16_t>(framePtr[c] * gain);
        }
    }
}

} // namespace

OboeAudioEngine::OboeAudioEngine(int32_t sampleRate, int32_t channelCount, int32_t samplesPerFrame,
                                 bool enableAudioFx, bool bluetoothRoute, int32_t sdkInt)
        : sampleRate_(sampleRate > 0 ? sampleRate : 48000),
          channelCount_(std::max(1, channelCount)),
          samplesPerFrame_(samplesPerFrame > 0 ? samplesPerFrame : 240),
          enableAudioFx_(enableAudioFx),
          sdkInt_(sdkInt),
          bluetoothRoute_(bluetoothRoute) {
    // Allocate >= ~340 ms ring buffer (16384 frames @ 48 kHz) so both ultra-low-latency MMAP
    // and jitter-heavy Bluetooth A2DP streams have ample headroom without reallocation.
    const uint32_t minFrames = static_cast<uint32_t>((sampleRate_ * 340LL) / 1000LL);
    capacityFrames_ = nextPowerOfTwo(std::max<uint32_t>(8192u, minFrames));
    capacityMask_ = capacityFrames_ - 1u;

    ringBuffer_.assign(static_cast<size_t>(capacityFrames_) * static_cast<size_t>(channelCount_), 0);
    configureBufferThresholdsLocked(bluetoothRoute, false, samplesPerFrame_);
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

void OboeAudioEngine::configureBufferThresholdsLocked(bool isBluetooth, bool mmapUsed, int32_t burstFrames) {
    const uint32_t safeBurst = burstFrames > 0 ? static_cast<uint32_t>(burstFrames)
                                               : static_cast<uint32_t>(samplesPerFrame_);
    const uint32_t opusFrame = static_cast<uint32_t>(samplesPerFrame_);
    const uint32_t maxAllowedCap = capacityFrames_ - opusFrame;

    uint32_t targetPrime;
    uint32_t targetMaxPrime;
    uint32_t targetCap;

    if (isBluetooth) {
        // Bluetooth A2DP wakes up in large, jittery wireless packet intervals and often has
        // slight clock skew against the PC. Give a generous 45 ms prime cushion and 160 ms ceiling.
        const uint32_t ms45 = static_cast<uint32_t>((sampleRate_ * 45LL) / 1000LL);
        const uint32_t ms90 = static_cast<uint32_t>((sampleRate_ * 90LL) / 1000LL);
        const uint32_t ms160 = static_cast<uint32_t>((sampleRate_ * 160LL) / 1000LL);
        targetPrime = std::max(ms45, safeBurst * 2u);
        targetCap = std::min(maxAllowedCap, std::max(ms160, safeBurst * 6u));
        targetMaxPrime = std::min(targetCap / 2u, std::max(ms90, targetPrime));
    } else if (!mmapUsed) {
        // Non-MMAP shared speaker / wired / AudioFX / OpenSL output: moderate 15 ms prime cushion, 70 ms ceiling.
        const uint32_t ms15 = static_cast<uint32_t>((sampleRate_ * 15LL) / 1000LL);
        const uint32_t ms35 = static_cast<uint32_t>((sampleRate_ * 35LL) / 1000LL);
        const uint32_t ms70 = static_cast<uint32_t>((sampleRate_ * 70LL) / 1000LL);
        targetPrime = std::max({ms15, opusFrame * 2u, safeBurst});
        targetCap = std::min(maxAllowedCap, std::max(ms70, safeBurst * 4u));
        targetMaxPrime = std::min(targetCap / 2u, std::max(ms35, targetPrime));
    } else {
        // Hardware MMAP low-latency path (built-in speakers / wired / USB-C DAC):
        // tight 10 ms prime cushion and 50 ms ceiling for minimal end-to-end audio latency.
        const uint32_t ms10 = static_cast<uint32_t>((sampleRate_ * 10LL) / 1000LL);
        const uint32_t ms25 = static_cast<uint32_t>((sampleRate_ * 25LL) / 1000LL);
        const uint32_t ms50 = static_cast<uint32_t>((sampleRate_ * 50LL) / 1000LL);
        targetPrime = std::max({ms10, opusFrame * 2u, safeBurst});
        targetCap = std::min(maxAllowedCap, std::max(ms50, safeBurst * 4u));
        targetMaxPrime = std::min(targetCap / 2u, std::max(ms25, targetPrime));
    }

    targetPrime = std::min(targetPrime, targetCap / 2u);
    const uint32_t quickReprime = std::min(targetPrime, std::max(safeBurst * 2u, opusFrame * 2u));
    basePrimeFrames_.store(targetPrime, std::memory_order_relaxed);
    primeFrames_.store(targetPrime, std::memory_order_relaxed);
    reprimeFrames_.store(quickReprime, std::memory_order_relaxed);
    maxPrimeFrames_.store(targetMaxPrime, std::memory_order_relaxed);
    maxBufferedFrames_.store(targetCap, std::memory_order_relaxed);
}

void OboeAudioEngine::resetRingBufferLocked() {
    std::lock_guard<std::mutex> producerLock(producerMutex_);
    writeFrame_.store(0, std::memory_order_relaxed);
    readFrame_.store(0, std::memory_order_relaxed);
    primed_.store(false, std::memory_order_relaxed);
    hadInitialPrime_.store(false, std::memory_order_relaxed);
    fadeInPending_.store(true, std::memory_order_relaxed);
    cleanFramesSinceUnderrun_ = 0;
}

int32_t OboeAudioEngine::open() {
    std::lock_guard<std::mutex> lock(streamMutex_);
    if (closed_) {
        return -1;
    }
    resetRingBufferLocked();
    return openStreamLocked();
}

void OboeAudioEngine::setBluetoothRoute(bool bluetoothRoute) {
    const bool previous = bluetoothRoute_.exchange(bluetoothRoute, std::memory_order_relaxed);
    if (previous == bluetoothRoute) {
        return;
    }
    LOGI("Audio route changed: bluetooth=%d — reconfiguring Oboe stream", bluetoothRoute ? 1 : 0);

    std::shared_ptr<oboe::AudioStream> oldStream;
    std::unique_ptr<oboe::LatencyTuner> oldTuner;
    {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (closed_ || !stream_) {
            return;
        }
        oldStream = std::move(stream_);
        oldTuner = std::move(latencyTuner_);
    }

    // Stop & close old stream FIRST so RT audio callback fully quiesces BEFORE destroying LatencyTuner
    if (oldStream) {
        oldStream->stop();
        oldStream->close();
        oldStream.reset();
    }
    oldTuner.reset();

    std::lock_guard<std::mutex> lock(streamMutex_);
    if (closed_) {
        return;
    }
    resetRingBufferLocked();
    if (openStreamLocked() == 0 && started_ && stream_) {
        oboe::Result res = stream_->requestStart();
        if (res != oboe::Result::OK) {
            LOGE("Oboe restart after Bluetooth route switch failed: %s", oboe::convertToText(res));
        }
    }
}

int32_t OboeAudioEngine::openStreamLocked() {
    if (stream_) {
        stream_->stop();
        stream_->close();
        stream_.reset();
    }
    // Safe to reset LatencyTuner only after stream_->stop()/close() has quiesced onAudioReady()
    latencyTuner_.reset();

    struct AttemptConfig {
        oboe::PerformanceMode perfMode;
        oboe::SharingMode sharingMode;
        oboe::SampleRateConversionQuality srcQuality;
        bool useChannelMask;
    };

    const bool isBluetooth = bluetoothRoute_.load(std::memory_order_relaxed);
    const bool useSurroundMask = (sdkInt_ >= 32 && channelCount_ > 2 &&
                                  resolveChannelMask() != oboe::ChannelMask::Unspecified);

    std::vector<AttemptConfig> attempts;
    if (enableAudioFx_ || isBluetooth) {
        // Bluetooth A2DP and AudioEffect sessions work best on the standard shared mixer path
        // where AudioFlinger manages A2DP packetization & sample-rate conversion without fighting
        // a tight 2-burst fast mixer.
        attempts.push_back({oboe::PerformanceMode::None, oboe::SharingMode::Shared,
                            oboe::SampleRateConversionQuality::None, useSurroundMask});
        if (useSurroundMask) {
            attempts.push_back({oboe::PerformanceMode::None, oboe::SharingMode::Shared,
                                oboe::SampleRateConversionQuality::None, false});
        }
    } else {
        attempts.push_back({oboe::PerformanceMode::LowLatency, oboe::SharingMode::Exclusive,
                            oboe::SampleRateConversionQuality::Medium, useSurroundMask});
        attempts.push_back({oboe::PerformanceMode::LowLatency, oboe::SharingMode::Shared,
                            oboe::SampleRateConversionQuality::Medium, useSurroundMask});
        if (useSurroundMask) {
            attempts.push_back({oboe::PerformanceMode::LowLatency, oboe::SharingMode::Shared,
                                oboe::SampleRateConversionQuality::Medium, false});
        }
        attempts.push_back({oboe::PerformanceMode::None, oboe::SharingMode::Shared,
                            oboe::SampleRateConversionQuality::None, false});
    }

    auto self = shared_from_this();
    oboe::Result lastResult = oboe::Result::ErrorInternal;

    for (size_t i = 0; i < attempts.size(); ++i) {
        const auto& cfg = attempts[i];
        oboe::AudioStreamBuilder builder;
        builder.setDirection(oboe::Direction::Output)
                ->setFormat(oboe::AudioFormat::I16)
                ->setSampleRate(sampleRate_)
                ->setSampleRateConversionQuality(cfg.srcQuality)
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
            if (candidate->getChannelCount() != channelCount_) {
                LOGW("Oboe attempt %zu opened with channelCount=%d (expected %d); retrying",
                     i, candidate->getChannelCount(), channelCount_);
                candidate->close();
                lastResult = oboe::Result::ErrorInvalidFormat;
                continue;
            }

            const bool mmapUsed = oboe::OboeExtensions::isMMapUsed(candidate.get());
            const int32_t burst = candidate->getFramesPerBurst();
            const int32_t capacity = candidate->getBufferCapacityInFrames();

            if (burst > 0) {
                int32_t targetBuf;
                if (isBluetooth) {
                    // Preserve generous A2DP buffer (at least ~60 ms or 4 bursts) so BT radio jitter never xruns
                    const int32_t ms60 = static_cast<int32_t>((sampleRate_ * 60LL) / 1000LL);
                    targetBuf = std::max(burst * 4, ms60);
                } else if (mmapUsed && candidate->getSharingMode() == oboe::SharingMode::Exclusive) {
                    // True hardware MMAP Exclusive fast track: start at 2 bursts
                    targetBuf = burst * 2;
                } else if (candidate->getPerformanceMode() == oboe::PerformanceMode::LowLatency) {
                    // Shared low-latency fast track: start at 3 bursts for stability
                    targetBuf = burst * 3;
                } else {
                    targetBuf = candidate->getBufferSizeInFrames();
                }

                if (capacity > 0 && targetBuf > capacity) {
                    targetBuf = capacity;
                }
                if (targetBuf > 0) {
                    auto setBufRes = candidate->setBufferSizeInFrames(targetBuf);
                    if (!setBufRes) {
                        LOGW("Oboe setBufferSizeInFrames(%d) failed: %s",
                             targetBuf, oboe::convertToText(setBufRes.error()));
                    }
                }
            }

            stream_ = std::move(candidate);
            actualFramesPerBurst_ = stream_->getFramesPerBurst();
            actualBufferSizeInFrames_ = stream_->getBufferSizeInFrames();
            actualAudioApi_ = stream_->getAudioApi();
            actualSharingMode_ = stream_->getSharingMode();
            actualPerformanceMode_ = stream_->getPerformanceMode();
            actualMMapUsed_ = mmapUsed;
            sessionId_.store(stream_->getSessionId(), std::memory_order_relaxed);

            // Attach LatencyTuner ONLY for wired/speaker LowLatency AAudio streams and clamp its
            // minimum floor to actualBufferSizeInFrames_ so it NEVER crushes Bluetooth 60 ms
            // or Shared 3-burst buffers back down to 1-2 bursts on startup.
            if (!isBluetooth &&
                actualAudioApi_ == oboe::AudioApi::AAudio &&
                actualPerformanceMode_ == oboe::PerformanceMode::LowLatency) {
                latencyTuner_ = std::make_unique<oboe::LatencyTuner>(*stream_);
                if (actualBufferSizeInFrames_ > 0) {
                    latencyTuner_->setMinimumBufferSize(actualBufferSizeInFrames_);
                }
            }

            configureBufferThresholdsLocked(isBluetooth, actualMMapUsed_, actualFramesPerBurst_);

            LOGI("Oboe stream opened (attempt %zu): api=%s, perf=%s, sharing=%s, mmap=%d, bt=%d, "
                 "rate=%d (hw=%d), ch=%d, burst=%d, buf=%d, cap=%d, prime=%u, ringCap=%u, sessionId=%d",
                 i,
                 audioApiToString(actualAudioApi_),
                 perfModeToString(actualPerformanceMode_),
                 sharingModeToString(actualSharingMode_),
                 actualMMapUsed_ ? 1 : 0,
                 isBluetooth ? 1 : 0,
                 stream_->getSampleRate(),
                 stream_->getHardwareSampleRate(),
                 stream_->getChannelCount(),
                 actualFramesPerBurst_,
                 actualBufferSizeInFrames_,
                 stream_->getBufferCapacityInFrames(),
                 primeFrames_.load(std::memory_order_relaxed),
                 maxBufferedFrames_.load(std::memory_order_relaxed),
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
    if (closed_) {
        return -1;
    }
    started_ = true;
    if (!stream_) {
        // setBluetoothRoute() may be in the middle of reopening the stream; it will honor started_ = true.
        return 0;
    }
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
    std::unique_ptr<oboe::LatencyTuner> tunerToDestroy;
    {
        std::lock_guard<std::mutex> lock(streamMutex_);
        if (closed_) {
            return;
        }
        closed_ = true;
        started_ = false;
        streamToClose = std::move(stream_);
        tunerToDestroy = std::move(latencyTuner_);
    }
    // Stop and close BEFORE destroying LatencyTuner so onAudioReady() cannot UAF latencyTuner_
    if (streamToClose) {
        streamToClose->stop();
        streamToClose->close();
        streamToClose.reset();
    }
    tunerToDestroy.reset();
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

    // Only drop in producer if physical ring capacity is full; consumer (onAudioReady) trims
    // clock-drift excess > maxBufferedFrames_ cleanly down to primeTarget with a smooth fade-in.
    if (buffered + numFrames > capacityFrames_) {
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
    uint64_t readPos = readFrame_.load(std::memory_order_relaxed);
    const uint64_t writePos = writeFrame_.load(std::memory_order_acquire);
    uint64_t available = (writePos >= readPos) ? (writePos - readPos) : 0;
    const uint32_t primeTarget = primeFrames_.load(std::memory_order_relaxed);
    const uint32_t maxBuffered = maxBufferedFrames_.load(std::memory_order_relaxed);

    if (!primed_.load(std::memory_order_relaxed)) {
        const uint32_t waitThreshold = hadInitialPrime_.load(std::memory_order_relaxed)
                ? std::min(primeTarget, reprimeFrames_.load(std::memory_order_relaxed))
                : primeTarget;
        if (available < waitThreshold) {
            std::memset(out, 0, static_cast<size_t>(requestedFrames) * channelCount_ * sizeof(int16_t));
            return oboe::DataCallbackResult::Continue;
        }
        primed_.store(true, std::memory_order_relaxed);
        hadInitialPrime_.store(true, std::memory_order_relaxed);
        fadeInPending_.store(true, std::memory_order_relaxed);
    }

    // Clock-drift / burst relief (consumer-side SPSC safe): if buffered audio exceeds ceiling,
    // trim oldest excess back down to primeTarget with a smooth fade-in instead of staying
    // pinned at maxBufferedFrames_ forever.
    if (maxBuffered > 0 && available > maxBuffered && available > primeTarget + requestedFrames) {
        const uint64_t targetKeep = std::max<uint64_t>(primeTarget, requestedFrames);
        const uint64_t trimFrames = available - targetKeep;
        readPos += trimFrames;
        available = targetKeep;
        droppedPackets_.fetch_add(1, std::memory_order_relaxed);
        fadeInPending_.store(true, std::memory_order_relaxed);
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

        if (fadeInPending_.exchange(false, std::memory_order_relaxed)) {
            applyFadeIn(out, framesToRead, channelCount_);
        }
    }

    if (framesToRead < requestedFrames) {
        if (framesToRead > 0) {
            applyFadeOut(out, framesToRead, channelCount_);
        }
        const uint32_t missingFrames = requestedFrames - framesToRead;
        std::memset(out + static_cast<size_t>(framesToRead) * channelCount_,
                    0,
                    static_cast<size_t>(missingFrames) * channelCount_ * sizeof(int16_t));
        underrunCount_.fetch_add(1, std::memory_order_relaxed);
        cleanFramesSinceUnderrun_ = 0;

        // Adaptively grow prime cushion up to maxPrimeFrames_, and re-prime at the shorter
        // reprimeFrames_ threshold so a brief 1-frame miss never causes a 25-90 ms mute.
        const uint32_t step = static_cast<uint32_t>((sampleRate_ * 10LL) / 1000LL);
        const uint32_t capPrime = maxPrimeFrames_.load(std::memory_order_relaxed);
        const uint32_t nextPrime = std::min(capPrime, primeTarget + step);
        if (nextPrime > primeTarget) {
            primeFrames_.store(nextPrime, std::memory_order_relaxed);
        }
        primed_.store(false, std::memory_order_relaxed);
        fadeInPending_.store(true, std::memory_order_relaxed);
    } else {
        // Gradually decay primeFrames_ back down toward basePrimeFrames_ (-2 ms per 30 s clean)
        // so transient early Wi-Fi hiccups do not permanently inflate session audio latency.
        cleanFramesSinceUnderrun_ += framesToRead;
        const uint64_t decayWindow = static_cast<uint64_t>(sampleRate_) * 30ULL;
        if (cleanFramesSinceUnderrun_ >= decayWindow) {
            cleanFramesSinceUnderrun_ = 0;
            const uint32_t basePrime = basePrimeFrames_.load(std::memory_order_relaxed);
            if (primeTarget > basePrime) {
                const uint32_t decayStep = static_cast<uint32_t>((sampleRate_ * 2LL) / 1000LL);
                const uint32_t decayed = (primeTarget > basePrime + decayStep)
                        ? (primeTarget - decayStep)
                        : basePrime;
                primeFrames_.store(decayed, std::memory_order_relaxed);
            }
        }
    }

    if (latencyTuner_) {
        latencyTuner_->tune();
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
    if (!stream_ || stream_.get() != oldStream) {
        return;
    }

    latencyTuner_.reset();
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
    const int32_t currentBuf = stream_ ? stream_->getBufferSizeInFrames() : actualBufferSizeInFrames_;
    std::ostringstream oss;
    oss << audioApiToString(actualAudioApi_)
        << " / " << perfModeToString(actualPerformanceMode_)
        << " / " << sharingModeToString(actualSharingMode_)
        << (actualMMapUsed_ ? " (MMAP)" : "")
        << (bluetoothRoute_.load(std::memory_order_relaxed) ? " [BT]" : "")
        << " | burst=" << actualFramesPerBurst_
        << " buf=" << currentBuf
        << " prime=" << primeFrames_.load(std::memory_order_relaxed);
    return oss.str();
}

} // namespace zenith

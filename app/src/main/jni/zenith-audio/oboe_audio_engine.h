#ifndef ZENITH_OBOE_AUDIO_ENGINE_H
#define ZENITH_OBOE_AUDIO_ENGINE_H

#include <atomic>
#include <cstdint>
#include <memory>
#include <mutex>
#include <string>
#include <vector>

#include <oboe/LatencyTuner.h>
#include <oboe/Oboe.h>

namespace zenith {

/**
 * Lock-free SPSC ring-buffered Google Oboe audio playback engine with dynamic LatencyTuner
 * and dedicated Bluetooth A2DP / non-MMAP jitter absorption.
 *
 * Threading model:
 *  - onAudioReady(): Real-time audio thread (AAudio/OpenSL ES). Strictly lock-free and allocation-free.
 *  - writeSamples(): Moonlight audio decode thread. Acquires producerMutex_ only (uncontended except during reopen/close).
 *  - open/start/stop/close/onErrorAfterClose/setBluetoothRoute(): Lifecycle threads.
 *    Strict lock order: streamMutex_ -> producerMutex_.
 */
class OboeAudioEngine : public std::enable_shared_from_this<OboeAudioEngine>,
                        public oboe::AudioStreamDataCallback,
                        public oboe::AudioStreamErrorCallback {
public:
    OboeAudioEngine(int32_t sampleRate, int32_t channelCount, int32_t samplesPerFrame,
                    bool enableAudioFx, bool bluetoothRoute, int32_t sdkInt);
    ~OboeAudioEngine() override;

    int32_t open();
    int32_t start();
    void stop();
    void close();

    void setBluetoothRoute(bool bluetoothRoute);
    void writeSamples(const int16_t* samples, int32_t numSamples);

    int32_t getSessionId() const;
    std::string getDiagnosticsSummary() const;

    static bool isMMapSupported();

    // oboe::AudioStreamDataCallback
    oboe::DataCallbackResult onAudioReady(
            oboe::AudioStream* audioStream,
            void* audioData,
            int32_t numFrames) override;

    // oboe::AudioStreamErrorCallback
    void onErrorAfterClose(oboe::AudioStream* audioStream, oboe::Result error) override;

private:
    int32_t openStreamLocked();
    void resetRingBufferLocked();
    void configureBufferThresholdsLocked(bool isBluetooth, bool mmapUsed, int32_t burstFrames);
    oboe::ChannelMask resolveChannelMask() const;

    const int32_t sampleRate_;
    const int32_t channelCount_;
    const int32_t samplesPerFrame_;
    const bool enableAudioFx_;
    const int32_t sdkInt_;

    std::atomic<bool> bluetoothRoute_{false};

    // Power-of-two ring buffer capacity in frames
    uint32_t capacityFrames_;
    uint32_t capacityMask_;
    std::atomic<uint32_t> maxBufferedFrames_{0};
    std::atomic<uint32_t> basePrimeFrames_{0};
    std::atomic<uint32_t> primeFrames_{0};
    std::atomic<uint32_t> reprimeFrames_{0};
    std::atomic<uint32_t> maxPrimeFrames_{0};
    std::vector<int16_t> ringBuffer_;

    // SPSC indices (monotonically increasing frame counters)
    std::atomic<uint64_t> writeFrame_{0};
    std::atomic<uint64_t> readFrame_{0};
    std::atomic<bool> primed_{false};
    std::atomic<bool> hadInitialPrime_{false};
    std::atomic<bool> fadeInPending_{false};
    uint64_t cleanFramesSinceUnderrun_{0};
    std::atomic<uint64_t> underrunCount_{0};
    std::atomic<uint64_t> droppedPackets_{0};

    mutable std::mutex streamMutex_;
    std::mutex producerMutex_;
    std::shared_ptr<oboe::AudioStream> stream_;
    std::unique_ptr<oboe::LatencyTuner> latencyTuner_;
    bool started_{false};
    bool closed_{false};

    // Cached stream metadata for diagnostics / AudioEffect session
    std::atomic<int32_t> sessionId_{-1};
    int32_t actualFramesPerBurst_{0};
    int32_t actualBufferSizeInFrames_{0};
    oboe::AudioApi actualAudioApi_{oboe::AudioApi::Unspecified};
    oboe::SharingMode actualSharingMode_{oboe::SharingMode::Shared};
    oboe::PerformanceMode actualPerformanceMode_{oboe::PerformanceMode::None};
    bool actualMMapUsed_{false};
};

} // namespace zenith

#endif // ZENITH_OBOE_AUDIO_ENGINE_H

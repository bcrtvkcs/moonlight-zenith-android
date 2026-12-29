package com.limelight.binding.video;

import android.os.SystemClock;

import java.util.Arrays;

class VideoStats {

    static final int MAX_FRAME_INTERVAL_SAMPLES = 512;
    private static final long MAX_VALID_FRAME_INTERVAL_NS = 2_000_000_000L;

    long decoderTimeMs;
    long decoderTimeUs;
    int decodedFramesCount;
    long displayedFrameAgeUs;
    int displayedFramesCount;
    long totalTimeMs;
    long totalTimeUs;
    int totalFrames;
    int totalFramesReceived;
    int totalFramesRendered;
    int frameLossEvents;
    int framesLost;
    char minHostProcessingLatency;
    char maxHostProcessingLatency;
    int totalHostProcessingLatency;
    int framesWithHostProcessingLatency;
    long measurementStartTimestamp;

    private long[] frameIntervalsNs;
    private int frameIntervalCount;

    VideoStats() {
        this(MAX_FRAME_INTERVAL_SAMPLES);
    }

    VideoStats(int maxIntervalSamples) {
        this.frameIntervalsNs = new long[Math.max(1, maxIntervalSamples)];
    }

    synchronized void recordFrameLoss(int lost) {
        if (lost > 0) {
            this.framesLost += lost;
            this.totalFrames += lost;
            this.frameLossEvents++;
        }
    }

    synchronized void recordHostProcessingLatency(char latency) {
        if (latency != 0) {
            if (this.minHostProcessingLatency != 0) {
                this.minHostProcessingLatency = (char) Math.min(this.minHostProcessingLatency, latency);
            } else {
                this.minHostProcessingLatency = latency;
            }
            this.framesWithHostProcessingLatency += 1;
        }
        this.maxHostProcessingLatency = (char) Math.max(this.maxHostProcessingLatency, latency);
        this.totalHostProcessingLatency += latency;
    }

    synchronized void recordFrameReceived(long receiveDelayUs) {
        this.totalFramesReceived++;
        this.totalFrames++;
        if (receiveDelayUs > 0 && receiveDelayUs < 1_000_000L) {
            this.totalTimeUs += receiveDelayUs;
            this.totalTimeMs += receiveDelayUs / 1000L;
        }
    }

    synchronized void recordFrameRendered() {
        this.totalFramesRendered++;
    }

    synchronized void recordTotalTimeUs(long durationUs) {
        if (durationUs >= 0 && durationUs < 1_000_000L) {
            this.totalTimeUs += durationUs;
            this.totalTimeMs += durationUs / 1000L;
        }
    }

    synchronized float getAverageEndToEndLatencyMs() {
        if (totalFramesReceived <= 0) {
            return 0f;
        }
        if (totalTimeUs > 0) {
            return (float) ((double) totalTimeUs / 1000.0 / totalFramesReceived);
        }
        return (float) totalTimeMs / totalFramesReceived;
    }

    synchronized void recordDecodeTimeUs(long decodeTimeUs) {
        if (decodeTimeUs >= 0 && decodeTimeUs < 1_000_000L) {
            this.decoderTimeUs += decodeTimeUs;
            this.decodedFramesCount++;
            this.decoderTimeMs += decodeTimeUs / 1000L;
        }
    }

    synchronized void recordDisplayedFrameAgeUs(long frameAgeUs) {
        if (frameAgeUs >= 0 && frameAgeUs < 1_000_000L) {
            this.displayedFrameAgeUs += frameAgeUs;
            this.displayedFramesCount++;
        }
    }

    synchronized void recordRenderIntervalNs(long intervalNs) {
        if (intervalNs <= 0 || intervalNs >= MAX_VALID_FRAME_INTERVAL_NS) {
            return;
        }
        if (frameIntervalCount < frameIntervalsNs.length) {
            frameIntervalsNs[frameIntervalCount++] = intervalNs;
        } else {
            // Keep the most recent samples in a rolling ring
            frameIntervalsNs[frameIntervalCount % frameIntervalsNs.length] = intervalNs;
            frameIntervalCount++;
        }
    }

    synchronized int getFrameIntervalSampleCount() {
        return Math.min(frameIntervalCount, frameIntervalsNs.length);
    }

    synchronized float getAverageDecoderTimeMs() {
        if (decodedFramesCount > 0) {
            return (float) ((double) decoderTimeUs / 1000.0 / decodedFramesCount);
        }
        if (totalFramesReceived > 0) {
            return (float) decoderTimeMs / totalFramesReceived;
        }
        return 0f;
    }

    synchronized float getAverageDisplayedFrameAgeMs() {
        if (displayedFramesCount > 0) {
            return (float) ((double) displayedFrameAgeUs / 1000.0 / displayedFramesCount);
        }
        return getAverageDecoderTimeMs();
    }

    synchronized float getOnePercentLowFps() {
        int count = Math.min(frameIntervalCount, frameIntervalsNs.length);
        if (count == 0) {
            return 0f;
        }

        long[] sorted = Arrays.copyOf(frameIntervalsNs, count);
        Arrays.sort(sorted);

        int worstCount = Math.max(1, (int) Math.ceil(count * 0.01));
        double worstSumNs = 0.0;
        for (int i = count - worstCount; i < count; i++) {
            worstSumNs += sorted[i];
        }
        double avgWorstIntervalNs = worstSumNs / worstCount;
        if (avgWorstIntervalNs <= 0.0) {
            return 0f;
        }
        return (float) (1_000_000_000.0 / avgWorstIntervalNs);
    }

    synchronized void add(VideoStats other) {
        synchronized (other) {
            this.decoderTimeMs += other.decoderTimeMs;
            this.decoderTimeUs += other.decoderTimeUs;
            this.decodedFramesCount += other.decodedFramesCount;
            this.displayedFrameAgeUs += other.displayedFrameAgeUs;
            this.displayedFramesCount += other.displayedFramesCount;
            this.totalTimeMs += other.totalTimeMs;
            this.totalTimeUs += other.totalTimeUs;
            this.totalFrames += other.totalFrames;
            this.totalFramesReceived += other.totalFramesReceived;
            this.totalFramesRendered += other.totalFramesRendered;
            this.frameLossEvents += other.frameLossEvents;
            this.framesLost += other.framesLost;

            if (this.minHostProcessingLatency == 0) {
                this.minHostProcessingLatency = other.minHostProcessingLatency;
            } else if (other.minHostProcessingLatency != 0) {
                this.minHostProcessingLatency = (char) Math.min(this.minHostProcessingLatency, other.minHostProcessingLatency);
            }
            this.maxHostProcessingLatency = (char) Math.max(this.maxHostProcessingLatency, other.maxHostProcessingLatency);
            this.totalHostProcessingLatency += other.totalHostProcessingLatency;
            this.framesWithHostProcessingLatency += other.framesWithHostProcessingLatency;

            if (this.measurementStartTimestamp == 0) {
                this.measurementStartTimestamp = other.measurementStartTimestamp;
            }

            int otherSamples = Math.min(other.frameIntervalCount, other.frameIntervalsNs.length);
            for (int i = 0; i < otherSamples; i++) {
                recordRenderIntervalNs(other.frameIntervalsNs[i]);
            }
        }
    }

    synchronized void copy(VideoStats other) {
        synchronized (other) {
            this.decoderTimeMs = other.decoderTimeMs;
            this.decoderTimeUs = other.decoderTimeUs;
            this.decodedFramesCount = other.decodedFramesCount;
            this.displayedFrameAgeUs = other.displayedFrameAgeUs;
            this.displayedFramesCount = other.displayedFramesCount;
            this.totalTimeMs = other.totalTimeMs;
            this.totalTimeUs = other.totalTimeUs;
            this.totalFrames = other.totalFrames;
            this.totalFramesReceived = other.totalFramesReceived;
            this.totalFramesRendered = other.totalFramesRendered;
            this.frameLossEvents = other.frameLossEvents;
            this.framesLost = other.framesLost;
            this.minHostProcessingLatency = other.minHostProcessingLatency;
            this.maxHostProcessingLatency = other.maxHostProcessingLatency;
            this.totalHostProcessingLatency = other.totalHostProcessingLatency;
            this.framesWithHostProcessingLatency = other.framesWithHostProcessingLatency;
            this.measurementStartTimestamp = other.measurementStartTimestamp;

            int otherSamples = Math.min(other.frameIntervalCount, other.frameIntervalsNs.length);
            if (this.frameIntervalsNs.length < otherSamples) {
                this.frameIntervalsNs = new long[otherSamples];
            }
            System.arraycopy(other.frameIntervalsNs, 0, this.frameIntervalsNs, 0, otherSamples);
            this.frameIntervalCount = otherSamples;
        }
    }

    synchronized void clear() {
        this.decoderTimeMs = 0;
        this.decoderTimeUs = 0;
        this.decodedFramesCount = 0;
        this.displayedFrameAgeUs = 0;
        this.displayedFramesCount = 0;
        this.totalTimeMs = 0;
        this.totalTimeUs = 0;
        this.totalFrames = 0;
        this.totalFramesReceived = 0;
        this.totalFramesRendered = 0;
        this.frameLossEvents = 0;
        this.framesLost = 0;
        this.minHostProcessingLatency = 0;
        this.maxHostProcessingLatency = 0;
        this.totalHostProcessingLatency = 0;
        this.framesWithHostProcessingLatency = 0;
        this.measurementStartTimestamp = 0;
        this.frameIntervalCount = 0;
    }

    VideoStatsFps getFps() {
        return getFps(SystemClock.uptimeMillis());
    }

    synchronized VideoStatsFps getFps(long nowMs) {
        float elapsed = (nowMs - this.measurementStartTimestamp) / 1000.0f;

        VideoStatsFps fps = new VideoStatsFps();
        if (elapsed > 0) {
            fps.totalFps = this.totalFrames / elapsed;
            fps.receivedFps = this.totalFramesReceived / elapsed;
            fps.renderedFps = this.totalFramesRendered / elapsed;
        }
        float onePctLow = getOnePercentLowFps();
        fps.onePercentLowFps = onePctLow > 0f ? Math.min(onePctLow, fps.renderedFps > 0f ? fps.renderedFps : onePctLow) : fps.renderedFps;
        return fps;
    }
}

class VideoStatsFps {

    float totalFps;
    float receivedFps;
    float renderedFps;
    float onePercentLowFps;
}

package com.limelight.binding.input;

import java.util.ArrayDeque;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * Strictly-ordered, paced FIFO dispatcher for host keyboard and UTF-8 text packets.
 *
 * moonlight-common-c bounds its native input packet queue to 150 packets (LBQ_BOUND_EXCEEDED = 2).
 * Short bursts (typical typing, glide words, small corrections) are dispatched immediately with
 * zero added latency. Large bursts (clipboard pastes of thousands or 100,000+ characters, big
 * diffs, repeated deletes) smoothly spill into a background paced drain loop so no packet is
 * ever silently dropped and modifier keys (Shift) can never get stuck down.
 */
public class HostInputDispatcher {
    public static final int RESULT_OK = 0;
    public static final int RESULT_QUEUE_FULL = 2; // Matches LBQ_BOUND_EXCEEDED in moonlight-common-c

    private static final short VK_LSHIFT_GFE = (short) 0x80A0;
    private static final byte KEY_DOWN = 0x03;
    private static final byte KEY_UP = 0x04;

    // Native queue is 150 packets; keeping burst <= 40 leaves generous headroom for mouse/gamepad
    // packets and ensures fast pacing without tripping LBQ_BOUND_EXCEEDED.
    static final int FAST_BURST_PACKETS = 40;
    static final int DRAIN_BATCH_PACKETS = 40;
    static final long DRAIN_INTERVAL_MS = 6L;
    static final long RETRY_BACKOFF_MS = 12L;
    static final int SNAPPY_FAST_BURST_PACKETS = 60;
    static final long SNAPPY_DRAIN_INTERVAL_MS = 2L;
    static final long SNAPPY_RETRY_BACKOFF_MS = 4L;
    private static final long FAST_WINDOW_MS = 16L;

    public interface Transport {
        int sendKeyboardInput(short keyCode, byte keyAction, byte modifiers, byte flags);
        int sendUtf8Text(String text);
        boolean isReady();
    }

    private static final class Op {
        final boolean isUtf8;
        final short keyCode;
        final byte keyAction;
        final byte modifiers;
        final byte flags;
        final String text;
        final boolean syntheticShift;

        static Op key(short keyCode, byte keyAction, byte modifiers, byte flags, boolean syntheticShift) {
            return new Op(false, keyCode, keyAction, modifiers, flags, null, syntheticShift);
        }

        static Op utf8(String text) {
            return new Op(true, (short) 0, (byte) 0, (byte) 0, (byte) 0, text, false);
        }

        private Op(boolean isUtf8, short keyCode, byte keyAction, byte modifiers, byte flags, String text, boolean syntheticShift) {
            this.isUtf8 = isUtf8;
            this.keyCode = keyCode;
            this.keyAction = keyAction;
            this.modifiers = modifiers;
            this.flags = flags;
            this.text = text;
            this.syntheticShift = syntheticShift;
        }
    }

    private final Transport transport;
    private final ScheduledExecutorService executor;
    private final boolean ownsExecutor;
    private final int fastBurstPackets;
    private final long drainIntervalMs;
    private final long retryBackoffMs;

    private final Object lock = new Object();
    private final ArrayDeque<Op> queue = new ArrayDeque<>();
    private ScheduledFuture<?> drainTask;
    private boolean syntheticShiftDown = false;
    private boolean closed = false;

    private long burstWindowStartMs = 0L;
    private int packetsInCurrentWindow = 0;

    public HostInputDispatcher(Transport transport) {
        this(transport, false);
    }

    public HostInputDispatcher(Transport transport, final boolean snappyInput) {
        this(transport, Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "HostInputDispatcher");
            t.setDaemon(true);
            if (snappyInput) {
                t.setPriority(Thread.MAX_PRIORITY);
            }
            return t;
        }), true, snappyInput);
    }

    // Visible for unit testing with deterministic schedulers
    public HostInputDispatcher(Transport transport, ScheduledExecutorService executor, boolean ownsExecutor) {
        this(transport, executor, ownsExecutor, false);
    }

    public HostInputDispatcher(Transport transport, ScheduledExecutorService executor,
                               boolean ownsExecutor, boolean snappyInput) {
        this.transport = transport;
        this.executor = executor;
        this.ownsExecutor = ownsExecutor;
        this.fastBurstPackets = snappyInput ? SNAPPY_FAST_BURST_PACKETS : FAST_BURST_PACKETS;
        this.drainIntervalMs = snappyInput ? SNAPPY_DRAIN_INTERVAL_MS : DRAIN_INTERVAL_MS;
        this.retryBackoffMs = snappyInput ? SNAPPY_RETRY_BACKOFF_MS : RETRY_BACKOFF_MS;
    }

    public void enqueueKey(short keyCode, byte keyAction, byte modifiers, byte flags) {
        enqueueOp(Op.key(keyCode, keyAction, modifiers, flags, false));
    }

    public void enqueueSyntheticShift(byte keyAction, byte modifiers) {
        enqueueOp(Op.key(VK_LSHIFT_GFE, keyAction, modifiers, (byte) 0, true));
    }

    public void enqueueUtf8Text(String text) {
        if (text == null || text.isEmpty()) {
            return;
        }
        // Split very large UTF-8 strings into 256-char pieces (never splitting surrogate pairs)
        // so cancelPending() can interrupt promptly and individual allocations stay tiny.
        final int chunkSize = 256;
        if (text.length() <= chunkSize) {
            enqueueOp(Op.utf8(text));
            return;
        }
        for (int i = 0; i < text.length(); ) {
            int end = Math.min(text.length(), i + chunkSize);
            if (end < text.length() && Character.isHighSurrogate(text.charAt(end - 1))) {
                end--;
            }
            if (end <= i) {
                end = Math.min(text.length(), i + 1);
            }
            enqueueOp(Op.utf8(text.substring(i, end)));
            i = end;
        }
    }

    public int getPendingCount() {
        synchronized (lock) {
            return queue.size();
        }
    }

    /**
     * Cancels all queued pending operations (e.g. on disconnect or stream reset) and releases
     * synthetic Shift if an interrupted burst left it pressed on the host.
     */
    public void cancelPending() {
        synchronized (lock) {
            queue.clear();
            if (drainTask != null) {
                drainTask.cancel(false);
                drainTask = null;
            }
            if (syntheticShiftDown) {
                if (transport.isReady()) {
                    transport.sendKeyboardInput(VK_LSHIFT_GFE, KEY_UP, (byte) 0, (byte) 0);
                }
                syntheticShiftDown = false;
            }
        }
    }

    public void shutdown() {
        synchronized (lock) {
            closed = true;
            cancelPending();
        }
        if (ownsExecutor) {
            executor.shutdownNow();
        }
    }

    private void enqueueOp(Op op) {
        synchronized (lock) {
            if (closed || !transport.isReady()) {
                return;
            }

            long now = System.nanoTime() / 1_000_000L;
            if (now - burstWindowStartMs >= FAST_WINDOW_MS || now < burstWindowStartMs) {
                burstWindowStartMs = now;
                packetsInCurrentWindow = 0;
            }

            if (queue.isEmpty() && packetsInCurrentWindow < fastBurstPackets) {
                int res = dispatchSingle(op);
                if (res == RESULT_OK) {
                    packetsInCurrentWindow++;
                    return;
                }
                if (res != RESULT_QUEUE_FULL) {
                    // Non-retryable error (e.g. stream not initialized)
                    return;
                }
            }

            queue.addLast(op);
            scheduleDrainLocked(drainIntervalMs);
        }
    }

    private void scheduleDrainLocked(long delayMs) {
        if (closed || drainTask != null) {
            return;
        }
        drainTask = executor.schedule(this::drainBatch, delayMs, TimeUnit.MILLISECONDS);
    }

    private void drainBatch() {
        synchronized (lock) {
            drainTask = null;
            if (closed || queue.isEmpty()) {
                return;
            }
            if (!transport.isReady()) {
                queue.clear();
                syntheticShiftDown = false;
                return;
            }

            int sent = 0;
            while (!queue.isEmpty() && sent < fastBurstPackets) {
                Op op = queue.peekFirst();
                int res = dispatchSingle(op);
                if (res == RESULT_OK) {
                    queue.removeFirst();
                    sent++;
                } else if (res == RESULT_QUEUE_FULL) {
                    scheduleDrainLocked(retryBackoffMs);
                    return;
                } else {
                    // Stream terminated or invalid state: stop draining cleanly
                    queue.clear();
                    syntheticShiftDown = false;
                    return;
                }
            }

            if (!queue.isEmpty()) {
                scheduleDrainLocked(drainIntervalMs);
            }
        }
    }

    private int dispatchSingle(Op op) {
        int res;
        if (op.isUtf8) {
            res = transport.sendUtf8Text(op.text);
        } else {
            res = transport.sendKeyboardInput(op.keyCode, op.keyAction, op.modifiers, op.flags);
            if (res == RESULT_OK && op.syntheticShift) {
                if (op.keyAction == KEY_DOWN) {
                    syntheticShiftDown = true;
                } else if (op.keyAction == KEY_UP) {
                    syntheticShiftDown = false;
                }
            }
        }
        return res;
    }
}

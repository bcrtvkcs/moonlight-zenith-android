package com.limelight.binding.input;

import org.junit.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

public class HostInputDispatcherTest {

    @Test
    public void testFastPathImmediateDeliveryForSmallBursts() {
        List<String> sent = new ArrayList<>();
        HostInputDispatcher.Transport transport = new HostInputDispatcher.Transport() {
            @Override
            public int sendKeyboardInput(short keyCode, byte keyAction, byte modifiers, byte flags) {
                sent.add(String.format("K:%04X:%d", keyCode & 0xFFFF, keyAction));
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public int sendUtf8Text(String text) {
                sent.add("U:" + text);
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public boolean isReady() {
                return true;
            }
        };

        HostInputDispatcher dispatcher = new HostInputDispatcher(transport);
        try {
            dispatcher.enqueueKey((short) 0x8041, (byte) 0x03, (byte) 0, (byte) 0);
            dispatcher.enqueueKey((short) 0x8041, (byte) 0x04, (byte) 0, (byte) 0);
            dispatcher.enqueueUtf8Text("😀");

            assertEquals(0, dispatcher.getPendingCount());
            assertEquals(3, sent.size());
            assertEquals("K:8041:3", sent.get(0));
            assertEquals("K:8041:4", sent.get(1));
            assertEquals("U:😀", sent.get(2));
        } finally {
            dispatcher.shutdown();
        }
    }

    @Test
    public void testQueueFullBackoffRetriesWithoutDroppingPackets() throws Exception {
        List<Integer> receivedOrder = new ArrayList<>();
        final int[] failNextCount = { 3 };

        HostInputDispatcher.Transport transport = new HostInputDispatcher.Transport() {
            @Override
            public int sendKeyboardInput(short keyCode, byte keyAction, byte modifiers, byte flags) {
                if (failNextCount[0] > 0) {
                    failNextCount[0]--;
                    return HostInputDispatcher.RESULT_QUEUE_FULL;
                }
                synchronized (receivedOrder) {
                    receivedOrder.add(keyCode & 0xFFFF);
                }
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public int sendUtf8Text(String text) {
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public boolean isReady() {
                return true;
            }
        };

        ScheduledExecutorService exec = Executors.newSingleThreadScheduledExecutor();
        HostInputDispatcher dispatcher = new HostInputDispatcher(transport, exec, true);
        try {
            int total = 200;
            for (int i = 0; i < total; i++) {
                dispatcher.enqueueKey((short) (0x8000 + i), (byte) 0x03, (byte) 0, (byte) 0);
            }

            long deadline = System.currentTimeMillis() + 3000;
            while (dispatcher.getPendingCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }

            assertEquals(0, dispatcher.getPendingCount());
            synchronized (receivedOrder) {
                assertEquals(total, receivedOrder.size());
                for (int i = 0; i < total; i++) {
                    assertEquals(0x8000 + i, (int) receivedOrder.get(i));
                }
            }
        } finally {
            dispatcher.shutdown();
        }
    }

    @Test
    public void testCancelPendingReleasesSyntheticShift() {
        List<String> events = new ArrayList<>();
        HostInputDispatcher.Transport transport = new HostInputDispatcher.Transport() {
            @Override
            public int sendKeyboardInput(short keyCode, byte keyAction, byte modifiers, byte flags) {
                events.add(String.format("%04X:%d", keyCode & 0xFFFF, keyAction));
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public int sendUtf8Text(String text) {
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public boolean isReady() {
                return true;
            }
        };

        HostInputDispatcher dispatcher = new HostInputDispatcher(transport);
        try {
            dispatcher.enqueueSyntheticShift((byte) 0x03, (byte) 0x01);
            // Cancel before Shift UP is sent
            dispatcher.cancelPending();

            assertTrue(events.contains("80A0:3"));
            assertEquals("80A0:4", events.get(events.size() - 1));
        } finally {
            dispatcher.shutdown();
        }
    }

    @Test
    public void testLargeUtf8TextSplitsWithoutBreakingSurrogatePairs() throws Exception {
        StringBuilder reassembled = new StringBuilder();
        HostInputDispatcher.Transport transport = new HostInputDispatcher.Transport() {
            @Override
            public int sendKeyboardInput(short keyCode, byte keyAction, byte modifiers, byte flags) {
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public int sendUtf8Text(String text) {
                // Verify no chunk starts with a low surrogate or ends with a high surrogate
                if (!text.isEmpty()) {
                    assertTrue(!Character.isLowSurrogate(text.charAt(0)));
                    assertTrue(!Character.isHighSurrogate(text.charAt(text.length() - 1)));
                }
                synchronized (reassembled) {
                    reassembled.append(text);
                }
                return HostInputDispatcher.RESULT_OK;
            }

            @Override
            public boolean isReady() {
                return true;
            }
        };

        HostInputDispatcher dispatcher = new HostInputDispatcher(transport);
        try {
            StringBuilder input = new StringBuilder();
            for (int i = 0; i < 600; i++) {
                input.append("a\uD83D\uDE00");
            }
            dispatcher.enqueueUtf8Text(input.toString());

            long deadline = System.currentTimeMillis() + 2000;
            while (dispatcher.getPendingCount() > 0 && System.currentTimeMillis() < deadline) {
                Thread.sleep(10);
            }
            assertEquals(input.toString(), reassembled.toString());
        } finally {
            dispatcher.shutdown();
        }
    }
}

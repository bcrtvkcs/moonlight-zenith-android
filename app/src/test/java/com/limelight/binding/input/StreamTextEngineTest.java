package com.limelight.binding.input;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class StreamTextEngineTest {

    /**
     * Simulates a real remote host text field that only receives keystrokes, backspaces,
     * forward deletes, cursor moves, and Enter.
     */
    private static final class SimulatedHost implements StreamTextEngine.TextSink {
        final StringBuilder text = new StringBuilder();
        int caret = 0; // UTF-16 index

        @Override
        public void sendText(String s) {
            text.insert(caret, s);
            caret += s.length();
        }

        @Override
        public void sendBackspaces(int count) {
            for (int i = 0; i < count && caret > 0; i++) {
                int start = Character.offsetByCodePoints(text, caret, -1);
                text.delete(start, caret);
                caret = start;
            }
        }

        @Override
        public void sendForwardDeletes(int count) {
            for (int i = 0; i < count && caret < text.length(); i++) {
                int end = Character.offsetByCodePoints(text, caret, 1);
                text.delete(caret, end);
            }
        }

        @Override
        public void sendCursorMoves(int delta) {
            if (delta < 0) {
                for (int i = 0; i < -delta && caret > 0; i++) {
                    caret = Character.offsetByCodePoints(text, caret, -1);
                }
            } else {
                for (int i = 0; i < delta && caret < text.length(); i++) {
                    caret = Character.offsetByCodePoints(text, caret, 1);
                }
            }
        }

        @Override
        public void sendEnter() {
            sendText("\n");
        }
    }

    private static void applyMutation(StringBuilder editable, StreamTextEngine engine,
                                      int start, int end, String replacement) {
        engine.onEditableMutated(start, end - start, replacement.length());
        editable.replace(start, end, replacement);
    }

    @Test
    public void testGlideTypingAndAutocorrect() {
        StreamTextEngine engine = new StreamTextEngine();
        SimulatedHost host = new SimulatedHost();
        StringBuilder editable = new StringBuilder();

        // User types "teh "
        applyMutation(editable, engine, 0, 0, "teh ");
        engine.syncToHost(editable, 4, 4, host);
        assertEquals("teh ", host.text.toString());
        assertEquals(4, host.caret);

        // Gboard autocorrects "teh" -> "the" in a batch
        applyMutation(editable, engine, 0, 3, "the");
        engine.syncToHost(editable, 4, 4, host);
        assertEquals("the ", host.text.toString());
        assertEquals(4, host.caret);
        assertEquals("the ", engine.getSentText());
    }

    @Test
    public void testAmbiguousInsertionAtCaret() {
        StreamTextEngine engine = new StreamTextEngine();
        SimulatedHost host = new SimulatedHost();
        StringBuilder editable = new StringBuilder();

        applyMutation(editable, engine, 0, 0, "aa");
        engine.syncToHost(editable, 2, 2, host);

        // Move caret between the two 'a's
        engine.syncToHost(editable, 1, 1, host);
        assertEquals(1, host.caret);

        // Insert another 'a' at index 1
        applyMutation(editable, engine, 1, 1, "a");
        engine.syncToHost(editable, 2, 2, host);
        assertEquals("aaa", host.text.toString());
        assertEquals(2, host.caret);
    }

    @Test
    public void testEmojiSurrogatePairsCursorAndDelete() {
        StreamTextEngine engine = new StreamTextEngine();
        SimulatedHost host = new SimulatedHost();
        StringBuilder editable = new StringBuilder();

        String initial = "hi \uD83D\uDE00 ok"; // "hi 😀 ok"
        applyMutation(editable, engine, 0, 0, initial);
        engine.syncToHost(editable, initial.length(), initial.length(), host);
        assertEquals(initial, host.text.toString());

        // Replace 😀 with 😁 (shared high surrogate \uD83D must NOT be split)
        applyMutation(editable, engine, 3, 5, "\uD83D\uDE01");
        engine.syncToHost(editable, 5, 5, host);
        assertEquals("hi \uD83D\uDE01 ok", host.text.toString());
        assertEquals(5, host.caret);
    }

    @Test
    public void testExtraDeletesWithActiveSelection() {
        StreamTextEngine engine = new StreamTextEngine();
        SimulatedHost host = new SimulatedHost();
        // Pre-existing host text outside our shadow buffer: "PRE" before buffer, "POST" after buffer
        host.text.append("PREPOST");
        host.caret = 3;

        StringBuilder editable = new StringBuilder();
        applyMutation(editable, engine, 0, 0, "hello");
        engine.syncToHost(editable, 5, 5, host);
        assertEquals("PREhelloPOST", host.text.toString());

        // Selection is [0, 5] ("hello" selected) and IME deletes 2 chars before and 2 chars after
        engine.syncToHost(editable, 0, 5, host);
        engine.applyExtraDeletes(2, 2, 5, host);

        // "PR" was NOT deleted, "RE" before "hello" WAS deleted, "PO" after "hello" WAS deleted,
        // and "hello" itself MUST remain intact!
        assertEquals("PhelloST", host.text.toString());
        assertEquals("hello", engine.getSentText());
        assertEquals(5, engine.getHostCursor());
        // Host caret should be right after "hello" (index 6 in "PhelloST")
        assertEquals(6, host.caret);
    }

    @Test
    public void testMultipleBatchedMutationsInSingleSync() {
        StreamTextEngine engine = new StreamTextEngine();
        SimulatedHost host = new SimulatedHost();
        StringBuilder editable = new StringBuilder();

        applyMutation(editable, engine, 0, 0, "alpha beta gamma delta");
        engine.syncToHost(editable, editable.length(), editable.length(), host);
        assertEquals("alpha beta gamma delta", host.text.toString());

        // Batch edit touching multiple disjoint places before a single syncToHost
        applyMutation(editable, engine, 6, 10, "BETA");      // "alpha BETA gamma delta"
        applyMutation(editable, engine, 17, 22, "DELTA!");   // "alpha BETA gamma DELTA!"
        applyMutation(editable, engine, 0, 5, "A");          // "A BETA gamma DELTA!"
        engine.syncToHost(editable, editable.length(), editable.length(), host);

        assertEquals("A BETA gamma DELTA!", host.text.toString());
        assertEquals(editable.toString(), engine.getSentText());
        assertEquals(editable.length(), host.caret);
    }

    @Test
    public void test100kCharacterBufferPerformanceAndIpcWindowing() {
        StreamTextEngine engine = new StreamTextEngine();
        SimulatedHost host = new SimulatedHost();
        StringBuilder editable = new StringBuilder();

        // Seed 100,000 characters
        StringBuilder seed = new StringBuilder(100_000);
        for (int i = 0; i < 10_000; i++) {
            seed.append("abcdefghij");
        }
        applyMutation(editable, engine, 0, 0, seed.toString());
        engine.syncToHost(editable, editable.length(), editable.length(), host);
        assertEquals(100_000, host.text.length());
        assertEquals(100_000, engine.getSentLength());

        // Perform 500 incremental typing + autocorrect edits at the end of the 100K buffer
        long startNs = System.nanoTime();
        for (int i = 0; i < 500; i++) {
            int end = editable.length();
            applyMutation(editable, engine, end, end, "xy");
            engine.syncToHost(editable, editable.length(), editable.length(), host);
            // Correct "xy" -> "z"
            applyMutation(editable, engine, editable.length() - 2, editable.length(), "z");
            engine.syncToHost(editable, editable.length(), editable.length(), host);
        }
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        assertEquals(100_500, host.text.length());
        assertEquals(editable.toString(), host.text.toString());
        assertTrue("1000 incremental syncs on 100K buffer should be fast, took " + elapsedMs + "ms", elapsedMs < 1500);

        // Verify IPC windowing caps Binder payload to <= MAX_IPC_WINDOW_CHARS
        StreamTextEngine.IpcWindow win = StreamTextEngine.computeIpcWindow(
                editable, editable.length(), editable.length(), 0);
        assertTrue(win.endOffset - win.startOffset <= StreamTextEngine.MAX_IPC_WINDOW_CHARS);
        assertEquals(editable.length(), win.endOffset);
        assertEquals(win.endOffset - win.startOffset, win.relativeSelEnd);
    }

    @Test
    public void testSlidingTrimAboveMaxBufferLength() {
        StreamTextEngine engine = new StreamTextEngine();
        SimulatedHost host = new SimulatedHost();
        StringBuilder editable = new StringBuilder();

        int overSize = StreamTextEngine.MAX_BUFFER_LENGTH + 5_000;
        StringBuilder big = new StringBuilder(overSize);
        for (int i = 0; i < overSize; i++) {
            big.append((char) ('a' + (i % 26)));
        }
        applyMutation(editable, engine, 0, 0, big.toString());
        engine.syncToHost(editable, editable.length(), editable.length(), host);

        // Must NOT trim while composing
        assertEquals(0, engine.computeSlidingTrimCount(editable.length(), editable.length(), true));

        // When not composing, should trim down to TRIM_KEEP_LENGTH
        int trim = engine.computeSlidingTrimCount(editable.length(), editable.length(), false);
        assertEquals(overSize - StreamTextEngine.TRIM_KEEP_LENGTH, trim);

        editable.delete(0, trim);
        engine.applySlidingTrim(trim);
        assertEquals(StreamTextEngine.TRIM_KEEP_LENGTH, engine.getSentLength());
        assertEquals(StreamTextEngine.TRIM_KEEP_LENGTH, engine.getHostCursor());
        assertFalse(engine.isDirty());

        // Subsequent edits still apply accurately on host
        applyMutation(editable, engine, editable.length(), editable.length(), "!");
        engine.syncToHost(editable, editable.length(), editable.length(), host);
        assertEquals(overSize + 1, host.text.length());
        assertEquals('!', host.text.charAt(host.text.length() - 1));
    }
}

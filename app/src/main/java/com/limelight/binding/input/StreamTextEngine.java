package com.limelight.binding.input;

/**
 * Pure-Java incremental diffing, cursor tracking, IPC windowing, and sliding-trim engine
 * backing {@link StreamInputConnection}.
 *
 * Key properties:
 * - O(changed region) diffing via dirty-range tracking so buffers of 100,000+ characters
 *   remain instant (no full-buffer copies or O(N) scans per keystroke).
 * - Safe sliding trim at {@link #MAX_BUFFER_LENGTH} without restarting the IME.
 * - Safe Binder IPC windowing around the cursor so {@code getExtractedText} and surrounding
 *   text queries never trigger {@code TransactionTooLargeException}.
 */
public class StreamTextEngine {

    /**
     * Maximum retained shadow buffer length before sliding-trimming the oldest prefix.
     * Supports 100,000+ character documents comfortably while preventing unbounded RAM growth.
     */
    public static final int MAX_BUFFER_LENGTH = 250_000;

    /**
     * Number of characters kept at the tail when sliding-trimming above {@link #MAX_BUFFER_LENGTH}.
     */
    public static final int TRIM_KEEP_LENGTH = 100_000;

    /**
     * Maximum UTF-16 character window returned over Android Binder IPC in a single IME query
     * (prevents TransactionTooLargeException on 100K+ buffers while giving IMEs far more context
     * than any suggestion engine needs).
     */
    public static final int MAX_IPC_WINDOW_CHARS = 4096;

    public interface TextSink {
        void sendText(String text);
        void sendBackspaces(int count);
        void sendForwardDeletes(int count);
        void sendCursorMoves(int delta);
        void sendEnter();
    }

    public static final class IpcWindow {
        public final int startOffset;
        public final int endOffset;
        public final int relativeSelStart;
        public final int relativeSelEnd;

        public IpcWindow(int startOffset, int endOffset, int relativeSelStart, int relativeSelEnd) {
            this.startOffset = startOffset;
            this.endOffset = endOffset;
            this.relativeSelStart = relativeSelStart;
            this.relativeSelEnd = relativeSelEnd;
        }
    }

    private final StringBuilder sentText = new StringBuilder();
    private int hostCursor = 0;

    // Incremental dirty-range tracking relative to sentText (old) and Editable (new)
    private boolean dirty = false;
    private int dirtyStart = 0;
    private int dirtyOldEnd = 0;
    private int dirtyNewEnd = 0;

    public String getSentText() {
        return sentText.toString();
    }

    public int getSentLength() {
        return sentText.length();
    }

    public int getHostCursor() {
        return hostCursor;
    }

    public boolean isDirty() {
        return dirty;
    }

    /**
     * Records a mutation of the shadow Editable before it is committed to the host:
     * characters in {@code [start, start + oldCount)} are replaced by {@code newCount} characters.
     */
    public void onEditableMutated(int start, int oldCount, int newCount) {
        int editOldEnd = start + oldCount;
        int delta = newCount - oldCount;
        if (!dirty) {
            dirty = true;
            dirtyStart = start;
            dirtyOldEnd = editOldEnd;
            dirtyNewEnd = start + newCount;
        } else {
            if (start < dirtyStart) {
                dirtyStart = start;
            }
            if (editOldEnd > dirtyNewEnd) {
                dirtyOldEnd += (editOldEnd - dirtyNewEnd);
                dirtyNewEnd = editOldEnd;
            }
            dirtyNewEnd += delta;
        }
    }

    /**
     * Forces the next {@link #syncToHost} to diff the entire buffer (safety fallback if an
     * external caller mutated the Editable without notifying {@link #onEditableMutated}).
     */
    public void markFullDirty(int currentLength) {
        dirty = true;
        dirtyStart = 0;
        dirtyOldEnd = sentText.length();
        dirtyNewEnd = currentLength;
    }

    /**
     * Computes the diff between {@link #sentText} and {@code currentText}, emits the minimal
     * host cursor moves, backspaces, and text insertions to {@code sink}, and updates the
     * shadow state.
     */
    public void syncToHost(CharSequence currentText, int selA, int selB, TextSink sink) {
        int nowLen = currentText.length();
        if (selA < 0) selA = nowLen;
        if (selB < 0) selB = selA;
        int selMin = clamp(Math.min(selA, selB), 0, nowLen);
        int caretTarget = clamp(selB, 0, nowLen);

        if (dirty) {
            // Sanity check dirty bounds against actual lengths; fall back to full range if mismatched
            int dStart = clamp(dirtyStart, 0, Math.min(sentText.length(), nowLen));
            int dOldEnd = clamp(dirtyOldEnd, dStart, sentText.length());
            int dNewEnd = clamp(dirtyNewEnd, dStart, nowLen);
            if ((sentText.length() - dOldEnd) != (nowLen - dNewEnd)) {
                dStart = 0;
                dOldEnd = sentText.length();
                dNewEnd = nowLen;
            }

            // Expand dirty bounds by 1 if a surrogate pair was split at the boundary
            if (dStart > 0 && dStart < sentText.length() && Character.isHighSurrogate(sentText.charAt(dStart - 1))) {
                dStart--;
            }
            if (dOldEnd < sentText.length() && dNewEnd < nowLen && Character.isLowSurrogate(sentText.charAt(dOldEnd))) {
                dOldEnd++;
                dNewEnd++;
            }

            int oldSliceLen = dOldEnd - dStart;
            int newSliceLen = dNewEnd - dStart;
            int minSliceLen = Math.min(oldSliceLen, newSliceLen);

            // Cap common prefix at hostCursor and selMin when inside the dirty slice so ambiguous
            // edits like "aa" -> "aaa" apply at the user's caret.
            int maxPrefix = minSliceLen;
            if (hostCursor >= dStart && hostCursor <= dOldEnd) {
                maxPrefix = Math.min(maxPrefix, hostCursor - dStart);
            }
            if (selMin >= dStart && selMin <= dNewEnd) {
                maxPrefix = Math.min(maxPrefix, selMin - dStart);
            }

            int prefix = 0;
            while (prefix < maxPrefix && sentText.charAt(dStart + prefix) == currentText.charAt(dStart + prefix)) {
                prefix++;
            }
            if (prefix > 0 && Character.isHighSurrogate(sentText.charAt(dStart + prefix - 1))) {
                prefix--;
            }

            int maxSuffix = minSliceLen - prefix;
            int suffix = 0;
            while (suffix < maxSuffix &&
                    sentText.charAt(dOldEnd - 1 - suffix) == currentText.charAt(dNewEnd - 1 - suffix)) {
                suffix++;
            }
            if (suffix > 0 && Character.isLowSurrogate(sentText.charAt(dOldEnd - suffix))) {
                suffix--;
            }

            int changeStart = dStart + prefix;
            int changeOldEnd = dOldEnd - suffix;
            int changeNewEnd = dNewEnd - suffix;

            if (changeStart < changeOldEnd || changeStart < changeNewEnd) {
                moveHostCursorTo(changeOldEnd, sink);

                int deleteCount = codePointCount(sentText, changeStart, changeOldEnd);
                if (deleteCount > 0) {
                    sink.sendBackspaces(deleteCount);
                }

                String inserted = currentText.subSequence(changeStart, changeNewEnd).toString();
                if (!inserted.isEmpty()) {
                    sink.sendText(inserted);
                }

                sentText.replace(changeStart, changeOldEnd, inserted);
                hostCursor = changeNewEnd;
            }

            dirty = false;
            dirtyStart = 0;
            dirtyOldEnd = 0;
            dirtyNewEnd = 0;
        }

        moveHostCursorTo(caretTarget, sink);
    }

    /**
     * Moves the host caret to {@code target} (UTF-16 index within {@link #sentText}).
     */
    public void moveHostCursorTo(int target, TextSink sink) {
        int len = sentText.length();
        target = clamp(target, 0, len);
        int current = clamp(hostCursor, 0, len);
        if (target > current) {
            sink.sendCursorMoves(codePointCount(sentText, current, target));
        } else if (target < current) {
            sink.sendCursorMoves(-codePointCount(sentText, target, current));
        }
        hostCursor = target;
    }

    /**
     * Applies out-of-buffer deletions (text that lives on the host outside our shadow buffer).
     * Safely positions the host caret at index 0 before backspacing and at the buffer end before
     * forward-deleting, even when the Editable has an active non-collapsed selection.
     */
    public void applyExtraDeletes(int extraBefore, int extraAfter, int finalCaretTarget, TextSink sink) {
        if (extraBefore > 0) {
            moveHostCursorTo(0, sink);
            sink.sendBackspaces(extraBefore);
        }
        if (extraAfter > 0) {
            moveHostCursorTo(sentText.length(), sink);
            sink.sendForwardDeletes(extraAfter);
        }
        moveHostCursorTo(finalCaretTarget, sink);
    }

    /**
     * Mirrors a direct host-side deletion of {@code [start, end)} (already sent as a raw key).
     */
    public void mirrorDelete(int start, int end, int newCaret) {
        sentText.delete(start, end);
        hostCursor = clamp(newCaret, 0, sentText.length());
        dirty = false;
    }

    /**
     * Mirrors a direct host-side insertion of {@code ch} at {@code offset} (already sent as a raw key).
     */
    public void mirrorInsert(int offset, String ch, int newCaret) {
        sentText.insert(offset, ch);
        hostCursor = clamp(newCaret, 0, sentText.length());
        dirty = false;
    }

    /**
     * Mirrors a direct host-side cursor movement (already sent as a raw arrow key).
     */
    public void mirrorCursor(int newCaret) {
        hostCursor = clamp(newCaret, 0, sentText.length());
    }

    /**
     * Computes how many leading UTF-16 chars can be safely trimmed when the buffer exceeds
     * {@link #MAX_BUFFER_LENGTH}. Never splits a surrogate pair and never trims past the selection.
     * Returns 0 if no trim is needed or safe.
     */
    public int computeSlidingTrimCount(int selStart, int selEnd, boolean hasComposing) {
        int len = sentText.length();
        if (hasComposing || len <= MAX_BUFFER_LENGTH) {
            return 0;
        }
        int selMin = Math.max(0, Math.min(selStart, selEnd));
        int desiredTrim = len - TRIM_KEEP_LENGTH;
        // Leave at least MAX_IPC_WINDOW_CHARS before the cursor so surrounding text stays rich
        int maxSafeTrim = Math.max(0, Math.min(selMin, hostCursor) - MAX_IPC_WINDOW_CHARS);
        int trim = Math.min(desiredTrim, maxSafeTrim);
        if (trim <= 0) {
            return 0;
        }
        if (trim < len && Character.isLowSurrogate(sentText.charAt(trim))) {
            trim--;
        }
        return Math.max(0, trim);
    }

    /**
     * Applies a sliding trim of {@code trimCount} leading characters to the shadow state.
     */
    public void applySlidingTrim(int trimCount) {
        if (trimCount <= 0 || trimCount > sentText.length()) {
            return;
        }
        sentText.delete(0, trimCount);
        hostCursor = Math.max(0, hostCursor - trimCount);
        dirty = false;
    }

    /**
     * Clears the shadow buffer state.
     */
    public void reset() {
        sentText.setLength(0);
        hostCursor = 0;
        dirty = false;
        dirtyStart = 0;
        dirtyOldEnd = 0;
        dirtyNewEnd = 0;
    }

    /**
     * Computes a Binder-safe window around {@code [selStart, selEnd]} within {@code text},
     * never splitting surrogate pairs and respecting {@code maxChars}.
     */
    public static IpcWindow computeIpcWindow(CharSequence text, int selStart, int selEnd, int maxChars) {
        int len = text.length();
        int cap = maxChars > 0 ? Math.min(maxChars, MAX_IPC_WINDOW_CHARS) : MAX_IPC_WINDOW_CHARS;
        int sA = clamp(selStart < 0 ? len : selStart, 0, len);
        int sB = clamp(selEnd < 0 ? sA : selEnd, 0, len);

        if (len <= cap) {
            return new IpcWindow(0, len, sA, sB);
        }

        int selMin = Math.min(sA, sB);
        int selMax = Math.max(sA, sB);
        int center = (selMin + selMax) / 2;
        int half = cap / 2;

        int winStart = clamp(center - half, 0, Math.max(0, len - cap));
        int winEnd = Math.min(len, winStart + cap);

        // Keep at least the caret inside the window even if selection is huge
        if (sB < winStart) {
            winStart = sB;
            winEnd = Math.min(len, winStart + cap);
        } else if (sB > winEnd) {
            winEnd = sB;
            winStart = Math.max(0, winEnd - cap);
        }

        // Never split surrogate pairs at window boundaries
        if (winStart > 0 && winStart < len && Character.isLowSurrogate(text.charAt(winStart))) {
            winStart++;
        }
        if (winEnd > winStart && winEnd < len && Character.isLowSurrogate(text.charAt(winEnd))) {
            winEnd--;
        }

        int relA = clamp(sA - winStart, 0, winEnd - winStart);
        int relB = clamp(sB - winStart, 0, winEnd - winStart);
        return new IpcWindow(winStart, winEnd, relA, relB);
    }

    /**
     * Counts Unicode code points in {@code [start, end)} of any {@link CharSequence}.
     */
    public static int codePointCount(CharSequence seq, int start, int end) {
        start = clamp(start, 0, seq.length());
        end = clamp(end, start, seq.length());
        int count = 0;
        for (int i = start; i < end; i++) {
            count++;
            if (Character.isHighSurrogate(seq.charAt(i)) && (i + 1) < end && Character.isLowSurrogate(seq.charAt(i + 1))) {
                i++;
            }
        }
        return count;
    }

    public static int clamp(int v, int min, int max) {
        return Math.max(min, Math.min(max, v));
    }
}

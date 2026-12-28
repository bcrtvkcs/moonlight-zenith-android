package com.limelight.binding.input;

import android.annotation.TargetApi;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.os.Build;
import android.text.Editable;
import android.text.Selection;
import android.text.Spanned;
import android.text.TextWatcher;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.inputmethod.BaseInputConnection;
import android.view.inputmethod.ExtractedText;
import android.view.inputmethod.ExtractedTextRequest;
import android.view.inputmethod.InputMethodManager;
import android.view.inputmethod.SurroundingText;
import android.view.inputmethod.TextAttribute;

/**
 * An InputConnection that lets text-based IME features (Gboard glide typing, suggestions,
 * autocorrect, clipboard, NextBoard, etc.) work against a remote host that only understands
 * keystrokes and UTF-8 text events.
 *
 * Uses {@link StreamTextEngine} for O(changed region) incremental diffing so buffers of
 * 100,000+ characters stay fast without triggering Android Binder IPC size limits.
 */
public class StreamInputConnection extends BaseInputConnection {

    public interface HostTextSink extends StreamTextEngine.TextSink {
        /** Delivers a raw key event coming from the IME. Returns true if handled. */
        boolean sendImeKeyEvent(KeyEvent event);

        /**
         * Handles IME context menu actions (Select All, Cut, Copy, Paste, Undo, Redo).
         * Returns true if handled.
         */
        default boolean sendContextMenuAction(int actionId) {
            return false;
        }
    }

    private final View targetView;
    private final HostTextSink sink;
    private final InputMethodManager imm;
    private final StreamTextEngine engine = new StreamTextEngine();

    private Editable watchedEditable;
    private boolean suppressWatcher = false;

    private int batchDepth = 0;
    private int internalOpDepth = 0;
    private boolean pendingSync = false;
    private boolean closed = false;
    private boolean restartPending = false;

    private final TextWatcher shadowWatcher = new TextWatcher() {
        @Override
        public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            if (!suppressWatcher) {
                engine.onEditableMutated(start, count, after);
            }
        }

        @Override
        public void onTextChanged(CharSequence s, int start, int before, int count) {
        }

        @Override
        public void afterTextChanged(Editable s) {
        }
    };

    public StreamInputConnection(View targetView, HostTextSink sink) {
        super(targetView, true);
        this.targetView = targetView;
        this.sink = sink;
        this.imm = (InputMethodManager) targetView.getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        ensureWatcherAttached();
    }

    @Override
    public Editable getEditable() {
        Editable e = super.getEditable();
        attachWatcherIfNeeded(e);
        return e;
    }

    private void ensureWatcherAttached() {
        attachWatcherIfNeeded(super.getEditable());
    }

    private void attachWatcherIfNeeded(Editable e) {
        if (e != null && e != watchedEditable) {
            if (watchedEditable != null) {
                watchedEditable.removeSpan(shadowWatcher);
            }
            watchedEditable = e;
            e.setSpan(shadowWatcher, 0, e.length(), Spanned.SPAN_INCLUSIVE_INCLUSIVE);
        }
    }

    /** True if the shadow buffer holds text that could go stale. */
    public boolean hasBufferedText() {
        Editable e = getEditable();
        return e != null && e.length() > 0;
    }

    /**
     * Called when input reached the host outside of this connection (touch, click,
     * physical keyboard, Attect shortcut, IME hidden). The host caret/field may have
     * changed, so drop our state.
     */
    public void onExternalInput() {
        if (!closed && (hasBufferedText() || engine.getSentLength() > 0)) {
            resetBuffer(true);
        }
    }

    // ---------------------------------------------------------------------------------------
    // Batch handling
    // ---------------------------------------------------------------------------------------

    @Override
    public boolean beginBatchEdit() {
        if (internalOpDepth > 0) {
            return true;
        }
        batchDepth++;
        return true;
    }

    @Override
    public boolean endBatchEdit() {
        if (internalOpDepth > 0) {
            return batchDepth > 0;
        }
        if (batchDepth == 0) {
            return false;
        }
        batchDepth--;
        if (batchDepth == 0) {
            if (pendingSync) {
                syncToHost();
            }
            notifySelection();
        }
        return batchDepth > 0;
    }

    private void afterEdit() {
        if (batchDepth > 0) {
            pendingSync = true;
            return;
        }
        syncToHost();
        notifySelection();
    }

    // ---------------------------------------------------------------------------------------
    // Binder-safe read operations (protect against TransactionTooLargeException on 100K+ buffers)
    // ---------------------------------------------------------------------------------------

    @Override
    public CharSequence getTextBeforeCursor(int length, int flags) {
        int safeLen = Math.max(0, Math.min(length, StreamTextEngine.MAX_IPC_WINDOW_CHARS));
        return super.getTextBeforeCursor(safeLen, flags);
    }

    @Override
    public CharSequence getTextAfterCursor(int length, int flags) {
        int safeLen = Math.max(0, Math.min(length, StreamTextEngine.MAX_IPC_WINDOW_CHARS));
        return super.getTextAfterCursor(safeLen, flags);
    }

    @TargetApi(Build.VERSION_CODES.S)
    @Override
    public SurroundingText getSurroundingText(int beforeLength, int afterLength, int flags) {
        int safeBefore = Math.max(0, Math.min(beforeLength, StreamTextEngine.MAX_IPC_WINDOW_CHARS));
        int safeAfter = Math.max(0, Math.min(afterLength, StreamTextEngine.MAX_IPC_WINDOW_CHARS));
        return super.getSurroundingText(safeBefore, safeAfter, flags);
    }

    @Override
    public ExtractedText getExtractedText(ExtractedTextRequest request, int flags) {
        Editable e = getEditable();
        if (e == null) {
            return null;
        }
        int hintMax = request != null ? request.hintMaxChars : 0;
        StreamTextEngine.IpcWindow win = StreamTextEngine.computeIpcWindow(
                e, Selection.getSelectionStart(e), Selection.getSelectionEnd(e), hintMax);

        ExtractedText et = new ExtractedText();
        et.text = e.subSequence(win.startOffset, win.endOffset).toString();
        et.startOffset = win.startOffset;
        et.partialStartOffset = -1;
        et.partialEndOffset = -1;
        et.selectionStart = win.relativeSelStart;
        et.selectionEnd = win.relativeSelEnd;
        et.flags = 0;
        return et;
    }

    // ---------------------------------------------------------------------------------------
    // Text editing operations
    // ---------------------------------------------------------------------------------------

    @Override
    public boolean commitText(CharSequence text, int newCursorPosition) {
        if (text != null && containsLineBreak(text)) {
            commitTextWithLineBreaks(text.toString(), newCursorPosition);
            return true;
        }
        boolean ret;
        internalOpDepth++;
        try {
            ret = super.commitText(text, newCursorPosition);
        } finally {
            internalOpDepth--;
        }
        afterEdit();
        return ret;
    }

    @Override
    public boolean setComposingText(CharSequence text, int newCursorPosition) {
        if (text != null && containsLineBreak(text)) {
            commitTextWithLineBreaks(text.toString(), newCursorPosition);
            return true;
        }
        boolean ret;
        internalOpDepth++;
        try {
            ret = super.setComposingText(text, newCursorPosition);
        } finally {
            internalOpDepth--;
        }
        afterEdit();
        return ret;
    }

    @Override
    public boolean setComposingRegion(int start, int end) {
        boolean ret;
        internalOpDepth++;
        try {
            ret = super.setComposingRegion(start, end);
        } finally {
            internalOpDepth--;
        }
        afterEdit();
        return ret;
    }

    @Override
    public boolean finishComposingText() {
        boolean ret;
        internalOpDepth++;
        try {
            ret = super.finishComposingText();
        } finally {
            internalOpDepth--;
        }
        afterEdit();
        return ret;
    }

    @Override
    public boolean setSelection(int start, int end) {
        boolean ret;
        internalOpDepth++;
        try {
            ret = super.setSelection(start, end);
        } finally {
            internalOpDepth--;
        }
        afterEdit();
        return ret;
    }

    @Override
    public boolean deleteSurroundingText(int beforeLength, int afterLength) {
        if (beforeLength < 0 || afterLength < 0) {
            return false;
        }
        Editable e = getEditable();
        int extraBefore = 0, extraAfter = 0;
        if (e != null) {
            int a = Selection.getSelectionStart(e);
            int b = Selection.getSelectionEnd(e);
            int selMin = StreamTextEngine.clamp(Math.min(a < 0 ? e.length() : a, b < 0 ? e.length() : b), 0, e.length());
            int selMax = StreamTextEngine.clamp(Math.max(a < 0 ? e.length() : a, b < 0 ? e.length() : b), 0, e.length());
            extraBefore = Math.max(0, beforeLength - selMin);
            extraAfter = Math.max(0, afterLength - (e.length() - selMax));
        }

        boolean ret;
        internalOpDepth++;
        try {
            ret = super.deleteSurroundingText(beforeLength, afterLength);
        } finally {
            internalOpDepth--;
        }

        finishDeleteWithExtras(extraBefore, extraAfter);
        return ret;
    }

    @TargetApi(Build.VERSION_CODES.N)
    @Override
    public boolean deleteSurroundingTextInCodePoints(int beforeLength, int afterLength) {
        if (beforeLength < 0 || afterLength < 0) {
            return false;
        }
        Editable e = getEditable();
        int extraBefore = 0, extraAfter = 0;
        if (e != null) {
            int a = Selection.getSelectionStart(e);
            int b = Selection.getSelectionEnd(e);
            int selMin = StreamTextEngine.clamp(Math.min(a < 0 ? e.length() : a, b < 0 ? e.length() : b), 0, e.length());
            int selMax = StreamTextEngine.clamp(Math.max(a < 0 ? e.length() : a, b < 0 ? e.length() : b), 0, e.length());
            int cpBefore = StreamTextEngine.codePointCount(e, 0, selMin);
            int cpAfter = StreamTextEngine.codePointCount(e, selMax, e.length());
            extraBefore = Math.max(0, beforeLength - cpBefore);
            extraAfter = Math.max(0, afterLength - cpAfter);
        }

        boolean ret;
        internalOpDepth++;
        try {
            ret = super.deleteSurroundingTextInCodePoints(beforeLength, afterLength);
        } finally {
            internalOpDepth--;
        }

        finishDeleteWithExtras(extraBefore, extraAfter);
        return ret;
    }

    private void finishDeleteWithExtras(int extraBefore, int extraAfter) {
        if (extraBefore > 0 || extraAfter > 0) {
            // Apply any in-buffer deletion first, then position host caret safely at the buffer
            // edges for out-of-buffer deletions (even when a selection is active).
            syncToHost();
            Editable e = getEditable();
            int finalCaret = e != null ? StreamTextEngine.clamp(Selection.getSelectionEnd(e), 0, e.length()) : 0;
            engine.applyExtraDeletes(extraBefore, extraAfter, finalCaret, sink);
            if (batchDepth == 0) {
                notifySelection();
            }
        } else {
            afterEdit();
        }
    }

    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    @Override
    public boolean replaceText(int start, int end, CharSequence text, int newCursorPosition, TextAttribute textAttribute) {
        if (text != null && containsLineBreak(text)) {
            internalOpDepth++;
            try {
                super.finishComposingText();
                Editable e = getEditable();
                if (e != null) {
                    int s = StreamTextEngine.clamp(start, 0, e.length());
                    int en = StreamTextEngine.clamp(end, 0, e.length());
                    Selection.setSelection(e, Math.min(s, en), Math.max(s, en));
                }
            } finally {
                internalOpDepth--;
            }
            commitTextWithLineBreaks(text.toString(), newCursorPosition);
            return true;
        }
        boolean ret;
        internalOpDepth++;
        try {
            ret = super.replaceText(start, end, text, newCursorPosition, textAttribute);
        } finally {
            internalOpDepth--;
        }
        afterEdit();
        return ret;
    }

    @Override
    public boolean performEditorAction(int actionCode) {
        flushAll();
        sink.sendEnter();
        resetBuffer(false);
        return true;
    }

    @Override
    public boolean performContextMenuAction(int id) {
        if (closed) {
            return false;
        }
        if (id == android.R.id.paste || id == android.R.id.pasteAsPlainText) {
            CharSequence clipText = readAndroidClipboardText();
            if (clipText != null && clipText.length() > 0) {
                return commitText(clipText, 1);
            }
        }

        flushAll();
        boolean handled = sink.sendContextMenuAction(id);
        if (handled && id != android.R.id.copy) {
            // Cut, Paste (host clipboard), Select All, Undo, Redo alter host text/selection
            resetBuffer(false);
        }
        return handled;
    }

    @Override
    public boolean sendKeyEvent(KeyEvent event) {
        if (closed) {
            return super.sendKeyEvent(event);
        }

        // Make sure any pending text reaches the host before this key does
        if (event.getAction() == KeyEvent.ACTION_DOWN) {
            flushAll();
        }

        boolean handled = sink.sendImeKeyEvent(event);

        if (handled) {
            if (event.getAction() == KeyEvent.ACTION_DOWN) {
                mirrorKeyIntoBuffer(event);
            } else if (event.getAction() == KeyEvent.ACTION_MULTIPLE) {
                // Unknown text delivered as a key event; our buffer no longer matches the host
                onExternalInput();
            }
            return true;
        }

        return super.sendKeyEvent(event);
    }

    @TargetApi(Build.VERSION_CODES.N)
    @Override
    public void closeConnection() {
        // Composing text was already sent live, so there's nothing to flush. Mark closed first
        // so the finishComposingText() done by the base class doesn't talk to the IME/host.
        closed = true;
        super.closeConnection();
    }

    // ---------------------------------------------------------------------------------------
    // Internals
    // ---------------------------------------------------------------------------------------

    private CharSequence readAndroidClipboardText() {
        try {
            ClipboardManager cm = (ClipboardManager) targetView.getContext().getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm == null || !cm.hasPrimaryClip()) {
                return null;
            }
            ClipData clip = cm.getPrimaryClip();
            if (clip == null || clip.getItemCount() == 0) {
                return null;
            }
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < clip.getItemCount(); i++) {
                CharSequence itemText = clip.getItemAt(i).coerceToText(targetView.getContext());
                if (itemText != null && itemText.length() > 0) {
                    if (sb.length() > 0) {
                        sb.append('\n');
                    }
                    sb.append(itemText);
                }
            }
            return sb.length() > 0 ? sb.toString() : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static boolean containsLineBreak(CharSequence text) {
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n' || c == '\r') {
                return true;
            }
        }
        return false;
    }

    private void commitTextWithLineBreaks(String text, int newCursorPosition) {
        String normalized = text.replace("\r\n", "\n").replace('\r', '\n');
        String[] parts = normalized.split("\n", -1);
        for (int i = 0; i < parts.length; i++) {
            if (i == 0 || !parts[i].isEmpty()) {
                internalOpDepth++;
                try {
                    // The first part also replaces any active composing text
                    super.commitText(parts[i], i == parts.length - 1 ? newCursorPosition : 1);
                } finally {
                    internalOpDepth--;
                }
            }
            if (i < parts.length - 1) {
                syncToHost();
                sink.sendEnter();
                resetBufferInternal(false, false);
            }
        }
        afterEdit();
    }

    /** Sends any pending changes regardless of batch state. */
    private void flushAll() {
        syncToHost();
    }

    private void syncToHost() {
        pendingSync = false;
        Editable e = getEditable();
        if (e == null || closed) {
            return;
        }

        int selA = Selection.getSelectionStart(e);
        int selB = Selection.getSelectionEnd(e);
        engine.syncToHost(e, selA, selB, sink);

        // Soft sliding trim when exceeding MAX_BUFFER_LENGTH (250,000 chars) without restarting IME
        if (batchDepth == 0) {
            boolean hasComposing = getComposingSpanStart(e) >= 0;
            int trim = engine.computeSlidingTrimCount(
                    Selection.getSelectionStart(e), Selection.getSelectionEnd(e), hasComposing);
            if (trim > 0) {
                int newSelA = Math.max(0, Selection.getSelectionStart(e) - trim);
                int newSelB = Math.max(0, Selection.getSelectionEnd(e) - trim);
                suppressWatcher = true;
                try {
                    e.delete(0, trim);
                    Selection.setSelection(e, newSelA, newSelB);
                } finally {
                    suppressWatcher = false;
                }
                engine.applySlidingTrim(trim);
            }
        }
    }

    /**
     * The IME sent a raw key that the host has already received via sendImeKeyEvent().
     * Mirror its effect in our buffer when we can, otherwise drop the buffer.
     */
    private void mirrorKeyIntoBuffer(KeyEvent event) {
        Editable e = getEditable();
        if (e == null) {
            return;
        }

        int keyCode = event.getKeyCode();

        // Modifier keys alone never alter host text or caret
        switch (keyCode) {
            case KeyEvent.KEYCODE_SHIFT_LEFT:
            case KeyEvent.KEYCODE_SHIFT_RIGHT:
            case KeyEvent.KEYCODE_CTRL_LEFT:
            case KeyEvent.KEYCODE_CTRL_RIGHT:
            case KeyEvent.KEYCODE_ALT_LEFT:
            case KeyEvent.KEYCODE_ALT_RIGHT:
            case KeyEvent.KEYCODE_META_LEFT:
            case KeyEvent.KEYCODE_META_RIGHT:
            case KeyEvent.KEYCODE_CAPS_LOCK:
                return;
            default:
                break;
        }

        // Game.handleKeyDown swallows Android repeat events (letting the host OS handle key repeat
        // at its own rate). Our shadow buffer cannot match Windows repeat timing, so drop it.
        if (event.getRepeatCount() > 0) {
            if (e.length() > 0) {
                resetBuffer(false);
            }
            return;
        }

        int caret = StreamTextEngine.clamp(Selection.getSelectionEnd(e), 0, e.length());
        boolean hasSelection = Selection.getSelectionStart(e) != Selection.getSelectionEnd(e);
        boolean hasComboMod = event.isCtrlPressed() || event.isAltPressed() || event.isMetaPressed();
        boolean hasAnyMod = hasComboMod || event.isShiftPressed();

        switch (keyCode) {
            case KeyEvent.KEYCODE_DEL:
                if (e.length() == 0) {
                    return;
                }
                if (!hasSelection && !hasAnyMod && caret > 0) {
                    int start = Character.offsetByCodePoints(e, caret, -1);
                    suppressWatcher = true;
                    try {
                        removeComposingSpans(e);
                        e.delete(start, caret);
                        Selection.setSelection(e, start);
                    } finally {
                        suppressWatcher = false;
                    }
                    engine.mirrorDelete(start, caret, start);
                    notifySelection();
                    return;
                }
                break;

            case KeyEvent.KEYCODE_FORWARD_DEL:
                if (e.length() == 0) {
                    return;
                }
                if (!hasSelection && !hasAnyMod && caret < e.length()) {
                    int end = Character.offsetByCodePoints(e, caret, 1);
                    suppressWatcher = true;
                    try {
                        removeComposingSpans(e);
                        e.delete(caret, end);
                        Selection.setSelection(e, caret);
                    } finally {
                        suppressWatcher = false;
                    }
                    engine.mirrorDelete(caret, end, caret);
                    notifySelection();
                    return;
                }
                break;

            case KeyEvent.KEYCODE_DPAD_LEFT:
                if (e.length() == 0) {
                    return;
                }
                if (!hasSelection && !hasAnyMod && caret > 0) {
                    int pos = Character.offsetByCodePoints(e, caret, -1);
                    suppressWatcher = true;
                    try {
                        removeComposingSpans(e);
                        Selection.setSelection(e, pos);
                    } finally {
                        suppressWatcher = false;
                    }
                    engine.mirrorCursor(pos);
                    notifySelection();
                    return;
                }
                break;

            case KeyEvent.KEYCODE_DPAD_RIGHT:
                if (e.length() == 0) {
                    return;
                }
                if (!hasSelection && !hasAnyMod && caret < e.length()) {
                    int pos = Character.offsetByCodePoints(e, caret, 1);
                    suppressWatcher = true;
                    try {
                        removeComposingSpans(e);
                        Selection.setSelection(e, pos);
                    } finally {
                        suppressWatcher = false;
                    }
                    engine.mirrorCursor(pos);
                    notifySelection();
                    return;
                }
                break;

            case KeyEvent.KEYCODE_ENTER:
            case KeyEvent.KEYCODE_NUMPAD_ENTER:
            case KeyEvent.KEYCODE_TAB:
            case KeyEvent.KEYCODE_ESCAPE:
            case KeyEvent.KEYCODE_DPAD_UP:
            case KeyEvent.KEYCODE_DPAD_DOWN:
            case KeyEvent.KEYCODE_MOVE_HOME:
            case KeyEvent.KEYCODE_MOVE_END:
            case KeyEvent.KEYCODE_PAGE_UP:
            case KeyEvent.KEYCODE_PAGE_DOWN:
                break;

            default:
                if (!hasSelection && !hasComboMod) {
                    int unicode = event.getUnicodeChar();
                    if ((unicode & KeyCharacterMap.COMBINING_ACCENT) == 0) {
                        int codePoint = unicode & KeyCharacterMap.COMBINING_ACCENT_MASK;
                        if (codePoint >= 0x20) {
                            String ch = new String(Character.toChars(codePoint));
                            int newCaret = caret + ch.length();
                            suppressWatcher = true;
                            try {
                                removeComposingSpans(e);
                                e.insert(caret, ch);
                                Selection.setSelection(e, newCaret);
                            } finally {
                                suppressWatcher = false;
                            }
                            engine.mirrorInsert(caret, ch, newCaret);
                            notifySelection();
                            return;
                        }
                    }
                }
                break;
        }

        // Enter, Tab, Esc, Ctrl+Arrow, Shift+Arrow, Ctrl+A/X/V/Z, up/down arrows, caret leaving buffer, etc.
        if (e.length() > 0 || keyCode == KeyEvent.KEYCODE_ENTER || keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER) {
            resetBuffer(false);
        }
    }

    private void resetBuffer(boolean restartIme) {
        resetBufferInternal(restartIme, batchDepth == 0);
    }

    private void resetBufferInternal(boolean restartIme, boolean notifyNow) {
        Editable e = getEditable();
        if (e != null) {
            suppressWatcher = true;
            try {
                removeComposingSpans(e);
                e.clear();
                Selection.setSelection(e, 0);
            } finally {
                suppressWatcher = false;
            }
        }
        engine.reset();
        pendingSync = false;
        if (notifyNow) {
            notifySelection();
        }

        // When external input changed the host's focus/caret, also restart the input session
        // so the IME drops any active composing word or cached surrounding text.
        // Posted so we never restart in the middle of an IME call.
        if (restartIme && !restartPending && !closed) {
            restartPending = true;
            targetView.post(() -> {
                restartPending = false;
                if (!closed && imm != null && targetView.hasWindowFocus()) {
                    imm.restartInput(targetView);
                }
            });
        }
    }

    private void notifySelection() {
        if (closed || imm == null) {
            return;
        }
        Editable e = getEditable();
        if (e == null) {
            return;
        }
        imm.updateSelection(targetView,
                Selection.getSelectionStart(e), Selection.getSelectionEnd(e),
                getComposingSpanStart(e), getComposingSpanEnd(e));
    }
}

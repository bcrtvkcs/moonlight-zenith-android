package com.limelight.binding.input;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

public class HostKeyboardLayoutTranslatorTest {

    @Test
    public void testTurkishLayoutLettersAndDeadKeyCaret() {
        HostKeyboardLayoutTranslator.TranslationResult cCedilla =
                HostKeyboardLayoutTranslator.translate("tr_TR", 'ç');
        assertNotNull(cCedilla);
        assertEquals(0xBE, cCedilla.vkCode);
        assertFalse(cCedilla.requiresShift);
        assertFalse(cCedilla.sendAsUtf8);

        HostKeyboardLayoutTranslator.TranslationResult dottedUpperI =
                HostKeyboardLayoutTranslator.translate("tr_TR", 'İ');
        assertNotNull(dottedUpperI);
        assertEquals(0xDE, dottedUpperI.vkCode);
        assertTrue(dottedUpperI.requiresShift);

        HostKeyboardLayoutTranslator.TranslationResult dotlessLowerI =
                HostKeyboardLayoutTranslator.translate("tr_TR", 'ı');
        assertNotNull(dotlessLowerI);
        assertEquals(0x49, dotlessLowerI.vkCode);
        assertFalse(dotlessLowerI.requiresShift);

        // '^' is a dead key on Shift+3 in Windows TR-Q, so it MUST be sent as UTF-8
        HostKeyboardLayoutTranslator.TranslationResult caret =
                HostKeyboardLayoutTranslator.translate("tr_TR", '^');
        assertNotNull(caret);
        assertTrue(caret.sendAsUtf8);

        // AltGr symbols on TR-Q must be UTF-8
        HostKeyboardLayoutTranslator.TranslationResult at =
                HostKeyboardLayoutTranslator.translate("tr_TR", '@');
        assertNotNull(at);
        assertTrue(at.sendAsUtf8);
    }

    @Test
    public void testExplicitUsLayoutMapsPunctuationToVirtualKeys() {
        assertEquals("en_US", HostKeyboardLayoutTranslator.resolveLayout("en_US"));

        HostKeyboardLayoutTranslator.TranslationResult dot =
                HostKeyboardLayoutTranslator.translate("en_US", '.');
        assertNotNull(dot);
        assertEquals(0xBE, dot.vkCode);
        assertFalse(dot.requiresShift);
        assertFalse(dot.sendAsUtf8);

        HostKeyboardLayoutTranslator.TranslationResult question =
                HostKeyboardLayoutTranslator.translate("en_US", '?');
        assertNotNull(question);
        assertEquals(0xBF, question.vkCode);
        assertTrue(question.requiresShift);
        assertFalse(question.sendAsUtf8);

        HostKeyboardLayoutTranslator.TranslationResult at =
                HostKeyboardLayoutTranslator.translate("en_US", '@');
        assertNotNull(at);
        assertEquals(0x32, at.vkCode);
        assertTrue(at.requiresShift);
        assertFalse(at.sendAsUtf8);

        HostKeyboardLayoutTranslator.TranslationResult quote =
                HostKeyboardLayoutTranslator.translate("en_US", '"');
        assertNotNull(quote);
        assertEquals(0xDE, quote.vkCode);
        assertTrue(quote.requiresShift);
    }

    @Test
    public void testGermanAndFrenchMappings() {
        HostKeyboardLayoutTranslator.TranslationResult deZ =
                HostKeyboardLayoutTranslator.translate("de_DE", 'z');
        assertNotNull(deZ);
        assertEquals(0x59, deZ.vkCode); // VK_Y

        HostKeyboardLayoutTranslator.TranslationResult frA =
                HostKeyboardLayoutTranslator.translate("fr_FR", 'a');
        assertNotNull(frA);
        assertEquals(0x51, frA.vkCode); // VK_Q
    }
}

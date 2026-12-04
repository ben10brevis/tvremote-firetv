package com.navvora.tvaccess;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class TvAccessTest {

    @Test
    public void buildConfigDefaultPackageIsHotstar() {
        assertEquals("in.startv.hotstar", BuildConfig.DEFAULT_HOTSTAR_PACKAGE);
        assertNotNull(BuildConfig.DEFAULT_TELEGRAM_BOT_TOKEN);
        assertNotNull(BuildConfig.DEFAULT_TELEGRAM_CHAT_ID);
    }

    @Test
    public void parseCommandsPreserveExpectedBehavior() {
        TelegramService.ParsedCommand help = TelegramService.parseCommand("/help");
        assertNotNull(help.immediateReply);
        assertTrue(help.immediateReply.contains("Intiki Deepam Illalu"));

        TelegramService.ParsedCommand defSerial = TelegramService.parseCommand("/serial");
        assertEquals("SERIAL", defSerial.action);
        assertEquals("Intiki Deepam Illalu", defSerial.arg);
        assertNull(defSerial.immediateReply);

        TelegramService.ParsedCommand customSerial = TelegramService.parseCommand("/serial Karthika Deepam");
        assertEquals("SERIAL", customSerial.action);
        assertEquals("Karthika Deepam", customSerial.arg);

        assertEquals("PAUSE", TelegramService.parseCommand("/pause").action);
        assertEquals("RESUME", TelegramService.parseCommand("/resume").action);
        assertEquals("STOP", TelegramService.parseCommand("/stop").action);
        assertEquals("HOME", TelegramService.parseCommand("/home").action);
        assertEquals("STATUS", TelegramService.parseCommand("/status").action);

        TelegramService.ParsedCommand unknown = TelegramService.parseCommand("/foo");
        assertEquals("Unknown command. Send /help.", unknown.immediateReply);
    }

    @Test
    public void statusMessageReflectsTrueBindingState() {
        String connected = TelegramService.formatStatusMessage(
                true, true, "in.startv.hotstar", 12, "");
        assertTrue(connected.contains("CONNECTED (onServiceConnected active)"));
        assertTrue(connected.contains("Last accessibility event: 12s ago"));

        String notBound = TelegramService.formatStatusMessage(
                false, true, "in.startv.hotstar", -1, "");
        assertTrue(notBound.contains("NOT BOUND"));
        assertFalse(notBound.contains("CONNECTED (onServiceConnected active)"));

        String disabled = TelegramService.formatStatusMessage(
                false, false, "in.startv.hotstar", -1, "Sample error");
        assertTrue(disabled.contains("DISABLED"));
        assertTrue(disabled.contains("Last error: Sample error"));
    }

    @Test
    public void containsServiceComponentMatchesShortAndFullNames() {
        String pkg = "com.navvora.tvaccess";
        String cls = "com.navvora.tvaccess.HotstarAccessibilityService";

        assertTrue(AppConfig.containsServiceComponent(
                "com.gathin.tvhome/.HomeKeyService:com.navvora.tvaccess/.HotstarAccessibilityService",
                pkg, cls));
        assertTrue(AppConfig.containsServiceComponent(
                "com.gathin.tvhome/.HomeKeyService:com.navvora.tvaccess/com.navvora.tvaccess.HotstarAccessibilityService",
                pkg, cls));
        assertFalse(AppConfig.containsServiceComponent(
                "com.gathin.tvhome/.HomeKeyService", pkg, cls));
        assertFalse(AppConfig.containsServiceComponent("", pkg, cls));
        assertFalse(AppConfig.containsServiceComponent(null, pkg, cls));
    }

    @Test
    public void textMatchesHandlesExactAndPartialCaseInsensitively() {
        assertTrue(HotstarAccessibilityService.textMatches("J", "J", true));
        assertTrue(HotstarAccessibilityService.textMatches(" j ", "J", true));
        assertFalse(HotstarAccessibilityService.textMatches("JioHotstar", "J", true));
        assertTrue(HotstarAccessibilityService.textMatches("Intiki Deepam Illalu", "intiki deepam", false));
        assertFalse(HotstarAccessibilityService.textMatches("", "J", true));
        assertFalse(HotstarAccessibilityService.textMatches(null, "J", true));
    }
}

package com.navvora.tvaccess;

import android.content.Context;
import android.content.SharedPreferences;
import android.provider.Settings;

/**
 * Shared configuration and accessibility-setting inspection helpers for TV Access.
 * Reads user-saved SharedPreferences first, falling back to build-time BuildConfig defaults.
 */
final class AppConfig {
    static final String PREFS_NAME = "tvaccess";
    static final String KEY_TOKEN = "token";
    static final String KEY_CHAT = "chat";
    static final String KEY_PKG = "pkg";
    static final String DEFAULT_SERIAL = "Intiki Deepam Illalu";
    static final String DEFAULT_PROFILE = "J";

    private AppConfig() {
    }

    static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    static String getBotToken(Context context) {
        String saved = prefs(context).getString(KEY_TOKEN, "").trim();
        return saved.isEmpty() ? BuildConfig.DEFAULT_TELEGRAM_BOT_TOKEN : saved;
    }

    static String getChatId(Context context) {
        String saved = prefs(context).getString(KEY_CHAT, "").trim();
        return saved.isEmpty() ? BuildConfig.DEFAULT_TELEGRAM_CHAT_ID : saved;
    }

    static String getHotstarPackage(Context context) {
        String saved = prefs(context).getString(KEY_PKG, "").trim();
        return saved.isEmpty() ? BuildConfig.DEFAULT_HOTSTAR_PACKAGE : saved;
    }

    static boolean hasSavedToken(Context context) {
        return !prefs(context).getString(KEY_TOKEN, "").trim().isEmpty();
    }

    static boolean hasSavedChatId(Context context) {
        return !prefs(context).getString(KEY_CHAT, "").trim().isEmpty();
    }

    static boolean hasBuildToken() {
        return !BuildConfig.DEFAULT_TELEGRAM_BOT_TOKEN.trim().isEmpty();
    }

    static boolean hasBuildChatId() {
        return !BuildConfig.DEFAULT_TELEGRAM_CHAT_ID.trim().isEmpty();
    }

    static boolean isConfigured(Context context) {
        return !getBotToken(context).isEmpty() && !getChatId(context).isEmpty();
    }

    /**
     * Checks whether incomingChatId matches any allowed chat ID in a single or comma/whitespace-separated allowlist.
     */
    static boolean isChatAllowed(String allowedChatIds, String incomingChatId) {
        if (allowedChatIds == null || incomingChatId == null) {
            return false;
        }
        String candidate = incomingChatId.trim();
        if (candidate.isEmpty()) {
            return false;
        }
        for (String entry : allowedChatIds.split("[,;\\s]+")) {
            if (!entry.isEmpty() && entry.equals(candidate)) {
                return true;
            }
        }
        return false;
    }

    static void save(Context context, String tokenInput, String chatInput, String pkgInput) {
        SharedPreferences.Editor editor = prefs(context).edit();
        String token = tokenInput == null ? "" : tokenInput.trim();
        String chat = chatInput == null ? "" : chatInput.trim();
        String pkg = pkgInput == null ? "" : pkgInput.trim();

        if (!token.isEmpty()) {
            editor.putString(KEY_TOKEN, token);
        }
        if (!chat.isEmpty()) {
            editor.putString(KEY_CHAT, chat);
        }
        editor.putString(KEY_PKG, pkg.isEmpty() ? BuildConfig.DEFAULT_HOTSTAR_PACKAGE : pkg);
        editor.apply();
    }

    /**
     * Checks whether HotstarAccessibilityService appears in Android's enabled_accessibility_services
     * secure setting (handling both shorthand and fully-qualified component names).
     */
    static boolean isAccessibilityListedInSettings(Context context) {
        int enabled = Settings.Secure.getInt(
                context.getContentResolver(), Settings.Secure.ACCESSIBILITY_ENABLED, 0);
        if (enabled != 1) {
            return false;
        }
        String raw = Settings.Secure.getString(
                context.getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        return containsServiceComponent(
                raw, context.getPackageName(), HotstarAccessibilityService.class.getName());
    }

    static boolean containsServiceComponent(String enabledList, String pkg, String className) {
        if (enabledList == null || enabledList.trim().isEmpty() || pkg == null || className == null) {
            return false;
        }
        String normalizedTarget = normalizeComponent(pkg, className);
        for (String entry : enabledList.split(":")) {
            String trimmed = entry.trim();
            int slash = trimmed.indexOf('/');
            if (slash <= 0 || slash >= trimmed.length() - 1) {
                continue;
            }
            String entryPkg = trimmed.substring(0, slash);
            String entryCls = trimmed.substring(slash + 1);
            if (normalizedTarget.equals(normalizeComponent(entryPkg, entryCls))) {
                return true;
            }
        }
        return false;
    }

    private static String normalizeComponent(String pkg, String className) {
        String fullClass = className.startsWith(".") ? pkg + className : className;
        return pkg + "/" + fullClass;
    }
}

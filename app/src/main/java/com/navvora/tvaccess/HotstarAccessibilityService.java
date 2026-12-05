package com.navvora.tvaccess;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.accessibilityservice.GestureDescription;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.graphics.Path;
import android.graphics.Rect;
import android.media.AudioManager;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.KeyEvent;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Accessibility companion service for JioHotstar navigation and playback control on Fire OS 7 / Android 9.
 * Uses a polled UI-state machine verified against JioHotstar's Leanback hierarchy:
 * Launch -> Profile "J" -> Expand Sidebar & Open Search -> Enter/Select Serial -> Primary Action (Resume/Play).
 */
public class HotstarAccessibilityService extends AccessibilityService {
    private static final String TAG = "TVAccess.A11y";
    static final String ACTION_COMMAND = "com.navvora.tvaccess.COMMAND";
    static final String ACTION_GATEWAY_REPLY = "com.navvora.tvaccess.GATEWAY_REPLY";

    private static final long POLL_INTERVAL_MS = 700L;
    private static final long STEP_TIMEOUT_MS = 22_000L;
    private static final long SEARCH_SETTLE_MS = 2_000L;

    private static final int PHASE_IDLE = 0;
    private static final int PHASE_WAIT_LAUNCH = 1;
    private static final int PHASE_WAIT_HOME = 2;
    private static final int PHASE_OPEN_SEARCH = 3;
    private static final int PHASE_ENTER_SEARCH = 4;
    private static final int PHASE_SELECT_RESULT = 5;
    private static final int PHASE_CLICK_PLAY = 6;

    private static volatile boolean serviceConnected = false;
    private static volatile long connectedAtElapsedMs = 0L;
    private static volatile long lastEventElapsedMs = 0L;
    private static volatile String lastError = "";
    private static volatile String lastEventPackage = "";

    private Handler handler;
    private String title = AppConfig.DEFAULT_SERIAL;
    private String selectedProfile = AppConfig.DEFAULT_PROFILE;
    private String targetPackage = BuildConfig.DEFAULT_HOTSTAR_PACKAGE;
    private int phase = PHASE_IDLE;
    private long phaseStartedAtMs = 0L;
    private long nextActionAtMs = 0L;
    private boolean profileClicked = false;
    private boolean searchTextEntered = false;
    private boolean historyClicked = false;
    private boolean youtubeMode = false;
    private BroadcastReceiver receiver;
    private long lastEventLogElapsedMs = 0L;

    private final Runnable pollTask = this::stepSerialFlow;

    static boolean isConnected() {
        return serviceConnected;
    }

    static long getConnectedAtElapsedMs() {
        return connectedAtElapsedMs;
    }

    static long getLastEventElapsedMs() {
        return lastEventElapsedMs;
    }

    static String getLastError() {
        return lastError;
    }

    static String getLastEventPackage() {
        return lastEventPackage;
    }

    /**
     * Human-readable diagnostic status distinguishing true service binding from Secure Settings entries.
     */
    static String getDiagnosticSummary(Context context) {
        boolean bound = isConnected();
        boolean listed = AppConfig.isAccessibilityListedInSettings(context);
        if (bound) {
            long uptimeSec = Math.max(0L, (SystemClock.elapsedRealtime() - connectedAtElapsedMs) / 1000L);
            return "CONNECTED (bound via onServiceConnected, active " + uptimeSec + "s)";
        }
        if (listed) {
            return "NOT BOUND (listed in Secure Settings, but onServiceConnected has not fired)";
        }
        return "DISABLED (not enabled in Fire TV Accessibility settings)";
    }

    @Override
    public void onCreate() {
        super.onCreate();
        handler = new Handler(Looper.getMainLooper());
        Log.i(TAG, "onCreate: HotstarAccessibilityService created");
    }

    @Override
    public void onServiceConnected() {
        super.onServiceConnected();
        if (handler == null) {
            handler = new Handler(Looper.getMainLooper());
        }
        serviceConnected = true;
        connectedAtElapsedMs = SystemClock.elapsedRealtime();
        lastError = "";

        AccessibilityServiceInfo info = getServiceInfo();
        if (info != null) {
            info.eventTypes |= AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                    | AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    | AccessibilityEvent.TYPE_VIEW_CLICKED;
            info.flags |= AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
                    | AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS;
            try {
                setServiceInfo(info);
            } catch (RuntimeException e) {
                lastError = "setServiceInfo failed: " + e.getMessage();
                Log.w(TAG, lastError, e);
            }
            Log.i(TAG, "onServiceConnected: bound successfully; eventTypes="
                    + info.eventTypes + ", flags=" + info.flags
                    + ", capabilities=" + info.getCapabilities());
        } else {
            Log.w(TAG, "onServiceConnected: getServiceInfo() returned null");
        }

        registerCommandReceiver();
    }

    private void registerCommandReceiver() {
        unregisterCommandReceiver();
        receiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null) {
                    return;
                }
                String action = intent.getStringExtra("action");
                String arg = intent.getStringExtra("arg");
                Log.i(TAG, "Received command broadcast: action=" + action);
                try {
                    if ("SERIAL".equals(action)) {
                        startSerial(arg);
                    } else if ("YOUTUBE".equals(action)) {
                        startYouTube(arg);
                    } else if ("HOME".equals(action)) {
                        handleHomeCommand();
                    } else if ("PAUSE".equals(action)) {
                        handlePauseCommand();
                    } else if ("RESUME".equals(action)) {
                        handleResumeCommand();
                    } else if ("STOP".equals(action)) {
                        handleStopCommand();
                    } else if ("SEEK_FORWARD".equals(action)) {
                        handleSeekCommand(true, arg);
                    } else if ("SEEK_BACKWARD".equals(action)) {
                        handleSeekCommand(false, arg);
                    } else if ("VOLUME_UP".equals(action)) {
                        handleVolumeCommand(AudioManager.ADJUST_RAISE);
                    } else if ("VOLUME_DOWN".equals(action)) {
                        handleVolumeCommand(AudioManager.ADJUST_LOWER);
                    } else if ("VOLUME_MUTE".equals(action)) {
                        handleVolumeCommand(AudioManager.ADJUST_TOGGLE_MUTE);
                    }
                } catch (RuntimeException e) {
                    lastError = "Command " + action + " failed: " + e.getMessage();
                    Log.e(TAG, lastError, e);
                }
            }
        };
        registerReceiver(receiver, new IntentFilter(ACTION_COMMAND));
    }

    private void unregisterCommandReceiver() {
        if (receiver == null) {
            return;
        }
        try {
            unregisterReceiver(receiver);
        } catch (IllegalArgumentException ignored) {
        }
        receiver = null;
    }

    private void handleHomeCommand() {
        cancelPendingNavigation();
        boolean ok = performGlobalAction(GLOBAL_ACTION_HOME);
        Log.i(TAG, "HOME command: performGlobalAction(HOME)=" + ok);
        if (!ok) {
            Intent homeIntent = new Intent(Intent.ACTION_MAIN);
            homeIntent.addCategory(Intent.CATEGORY_HOME);
            homeIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(homeIntent);
        }
    }

    private void handlePauseCommand() {
        boolean mediaSent = dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PAUSE);
        if (!mediaSent) {
            clickAny(new String[]{"Pause", "pause"});
        }
    }

    private void handleResumeCommand() {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && clickById(root, id("primary_action"))) {
            return;
        }
        if (dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_PLAY)) {
            return;
        }
        clickAny(new String[]{"Resume", "Play", "Continue watching", "Watch now"});
    }

    private void handleStopCommand() {
        cancelPendingNavigation();
        dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_STOP);
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root != null && targetPackage.equals(String.valueOf(root.getPackageName()))
                && (findNodeById(root, id("fragment_player")) != null
                || findNodeById(root, id("player_view")) != null)) {
            boolean backed = performGlobalAction(GLOBAL_ACTION_BACK);
            Log.i(TAG, "STOP command: exited player via GLOBAL_ACTION_BACK=" + backed);
            return;
        }
        clickAny(new String[]{"Stop", "Close"});
    }

    private boolean dispatchMediaKey(int keyCode) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            Log.w(TAG, "AudioManager unavailable for keyCode=" + keyCode);
            return false;
        }
        long now = SystemClock.uptimeMillis();
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0));
        am.dispatchMediaKeyEvent(new KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0));
        Log.i(TAG, "Dispatched media key=" + keyCode);
        return true;
    }

    private void handleSeekCommand(boolean forward, String rawSeconds) {
        int seconds = parseSeekSeconds(rawSeconds);
        int[] counts = computeSeekKeyCounts(forward, seconds);
        int ffCount = counts[0];
        int rwCount = counts[1];
        long delayMs = 0L;
        for (int i = 0; i < ffCount; i++) {
            final long offset = delayMs;
            handler.postDelayed(() -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_FAST_FORWARD), offset);
            delayMs += 140L;
        }
        for (int i = 0; i < rwCount; i++) {
            final long offset = delayMs;
            handler.postDelayed(() -> dispatchMediaKey(KeyEvent.KEYCODE_MEDIA_REWIND), offset);
            delayMs += 140L;
        }
        Log.i(TAG, "Seek scheduled: forward=" + forward + " seconds=" + seconds + " ff=" + ffCount + " rw=" + rwCount);
    }

    static int parseSeekSeconds(String rawSeconds) {
        if (rawSeconds == null || rawSeconds.trim().isEmpty()) {
            return 15;
        }
        try {
            int parsed = Integer.parseInt(rawSeconds.trim());
            return parsed > 0 ? Math.min(parsed, 120) : 15;
        } catch (NumberFormatException e) {
            return 15;
        }
    }

    /**
     * JioHotstar advances +15s on KEYCODE_MEDIA_FAST_FORWARD and -5s on KEYCODE_MEDIA_REWIND.
     */
    static int[] computeSeekKeyCounts(boolean forward, int seconds) {
        int safe = seconds > 0 ? seconds : 15;
        if (forward) {
            int rem = safe % 15;
            int ff = safe / 15 + (rem > 0 ? 1 : 0);
            int rw = rem == 0 ? 0 : Math.round((15 - rem) / 5.0f);
            return new int[]{ff, rw};
        }
        int rw = Math.max(1, Math.round(safe / 5.0f));
        return new int[]{0, rw};
    }

    private void handleVolumeCommand(int direction) {
        AudioManager am = (AudioManager) getSystemService(Context.AUDIO_SERVICE);
        if (am == null) {
            Log.w(TAG, "AudioManager unavailable for volume adjustment");
            return;
        }
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, AudioManager.FLAG_SHOW_UI);
        Log.i(TAG, "Adjusted STREAM_MUSIC volume direction=" + direction);
    }

    private void cancelPendingNavigation() {
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
        phase = PHASE_IDLE;
        profileClicked = false;
        searchTextEntered = false;
        historyClicked = false;
    }

    private void setPhase(int nextPhase) {
        phase = nextPhase;
        phaseStartedAtMs = SystemClock.elapsedRealtime();
        Log.i(TAG, "Transitioned to phase=" + nextPhase + " title=" + title);
    }

    private String id(String shortId) {
        return targetPackage + ":id/" + shortId;
    }

    private void startSerial(String requestedTitle) {
        cancelPendingNavigation();
        youtubeMode = false;
        String request = requestedTitle == null ? "" : requestedTitle.trim();
        if (request.contains("\n")) {
            String[] parts = request.split("\\n", 2);
            selectedProfile = parts[0].trim().isEmpty() ? AppConfig.DEFAULT_PROFILE : parts[0].trim();
            title = parts.length > 1 && !parts[1].trim().isEmpty() ? parts[1].trim() : AppConfig.DEFAULT_SERIAL;
        } else {
            selectedProfile = AppConfig.DEFAULT_PROFILE;
            title = request.isEmpty() ? AppConfig.DEFAULT_SERIAL : request;
        }
        targetPackage = AppConfig.getHotstarPackage(this);
        lastError = "";
        try {
            PackageManager pm = getPackageManager();
            pm.getPackageInfo(targetPackage, 0);
            Intent launch = pm.getLaunchIntentForPackage(targetPackage);
            if (launch == null) {
                launch = pm.getLeanbackLaunchIntentForPackage(targetPackage);
            }
            if (launch == null) {
                lastError = "No launch intent found for package: " + targetPackage;
                Log.w(TAG, lastError);
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            Log.i(TAG, "Launched JioHotstar package=" + targetPackage + " for serial=" + title);
            setPhase(PHASE_WAIT_LAUNCH);
            nextActionAtMs = SystemClock.elapsedRealtime() + 1_500L;
            handler.postDelayed(pollTask, 1_500L);
        } catch (PackageManager.NameNotFoundException e) {
            lastError = "Package not installed: " + targetPackage;
            Log.w(TAG, lastError, e);
        } catch (RuntimeException e) {
            lastError = "Failed to launch " + targetPackage + ": " + e.getMessage();
            Log.e(TAG, lastError, e);
        }
    }


    private void startYouTube(String requestedTitle) {
        cancelPendingNavigation();
        youtubeMode = true;
        title = requestedTitle == null ? "" : requestedTitle.trim();
        if (title.isEmpty()) {
            sendGatewayReply("⚠️ Please send a YouTube video title and try again.");
            cancelPendingNavigation();
            return;
        }
        targetPackage = "com.amazon.firetv.youtube";
        lastError = "";
        try {
            PackageManager pm = getPackageManager();
            pm.getPackageInfo(targetPackage, 0);
            Intent launch = pm.getLaunchIntentForPackage(targetPackage);
            if (launch == null) launch = pm.getLeanbackLaunchIntentForPackage(targetPackage);
            if (launch == null) {
                sendGatewayReply("⚠️ Could not open YouTube. Check that the official YouTube app is installed.");
                cancelPendingNavigation();
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            Log.i(TAG, "Launched YouTube for query=" + title);
            setPhase(PHASE_WAIT_LAUNCH);
            nextActionAtMs = SystemClock.elapsedRealtime() + 1800L;
            handler.postDelayed(pollTask, 1800L);
        } catch (PackageManager.NameNotFoundException e) {
            sendGatewayReply("⚠️ YouTube app not found on this Fire TV. Install the official YouTube app and try again.");
            cancelPendingNavigation();
        } catch (RuntimeException e) {
            lastError = "Failed to launch YouTube: " + e.getMessage();
            sendGatewayReply("⚠️ Could not launch YouTube: " + e.getMessage());
            cancelPendingNavigation();
        }
    }

    private void handleYouTubeStep(AccessibilityNodeInfo root, long now) {
        switch (phase) {
            case PHASE_WAIT_LAUNCH:
            case PHASE_OPEN_SEARCH: {
                AccessibilityNodeInfo edit = findEdit(root);
                if (edit != null) {
                    setPhase(PHASE_ENTER_SEARCH);
                    return;
                }
                AccessibilityNodeInfo search = findNodeByText(root, "Search", false);
                if (search != null && clickOrTap(search, "YouTube Search")) {
                    setPhase(PHASE_OPEN_SEARCH);
                    nextActionAtMs = now + 1400L;
                    return;
                }
                if (now - phaseStartedAtMs > 6500L) {
                    sendGatewayReply("⚠️ Could not find YouTube Search. Please check the YouTube app screen and try again.");
                    cancelPendingNavigation();
                    return;
                }
                nextActionAtMs = now + 900L;
                return;
            }
            case PHASE_ENTER_SEARCH: {
                AccessibilityNodeInfo edit = findEdit(root);
                if (edit == null) {
                    setPhase(PHASE_OPEN_SEARCH);
                    nextActionAtMs = now + 700L;
                    return;
                }
                edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                Bundle b = new Bundle();
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, title);
                boolean setOk = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                if (setOk) {
                    if (android.os.Build.VERSION.SDK_INT >= 30) {
                        edit.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.getId());
                    } else {
                        clickAny(new String[]{"Search", "search"});
                    }
                    Log.i(TAG, "Submitted YouTube search query=" + title);
                    setPhase(PHASE_SELECT_RESULT);
                    nextActionAtMs = now + 2600L;
                } else {
                    sendGatewayReply("⚠️ Could not enter the YouTube search text. Please try again.");
                    cancelPendingNavigation();
                }
                return;
            }
            case PHASE_SELECT_RESULT: {
                AccessibilityNodeInfo match = findNonEditableText(root, title);
                if (match != null && clickOrTap(match, "YouTube result " + title)) {
                    Log.i(TAG, "Selected YouTube result matching " + title);
                    sendGatewayReply("▶️ Playing YouTube result for: " + title, true);
                    cancelPendingNavigation();
                    return;
                }
                if (now - phaseStartedAtMs > 10000L) {
                    sendGatewayReply("⚠️ No matching YouTube result found for: " + title + "\nTry a more specific video title.");
                    cancelPendingNavigation();
                    return;
                }
                nextActionAtMs = now + 1000L;
                return;
            }
            default:
                cancelPendingNavigation();
        }
    }

    private AccessibilityNodeInfo findNonEditableText(AccessibilityNodeInfo node, String expected) {
        if (node == null) return null;
        if (!node.isEditable() && (textMatches(node.getText(), expected, false)
                || textMatches(node.getContentDescription(), expected, false))) return node;
        for (int i = 0; i < node.getChildCount(); i++) {
            AccessibilityNodeInfo found = findNonEditableText(node.getChild(i), expected);
            if (found != null) return found;
        }
        return null;
    }

    private void stepSerialFlow() {
        if (phase == PHASE_IDLE) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        if (now - phaseStartedAtMs > STEP_TIMEOUT_MS) {
            lastError = "Timed out in phase " + phase + " while navigating to " + title;
            Log.w(TAG, lastError);
            sendGatewayReply("⚠️ Navigation timed out while opening \"" + title + "\" (profile " + selectedProfile + ").", false);
            cancelPendingNavigation();
            return;
        }
        if (now < nextActionAtMs) {
            handler.postDelayed(pollTask, POLL_INTERVAL_MS);
            return;
        }

        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root != null && targetPackage.equals(String.valueOf(root.getPackageName()))) {
                runPhaseStep(root, now);
            }
        } catch (RuntimeException e) {
            lastError = "Navigation error in phase " + phase + ": " + e.getMessage();
            Log.e(TAG, lastError, e);
        }

        if (phase != PHASE_IDLE) {
            handler.postDelayed(pollTask, POLL_INTERVAL_MS);
        }
    }

    private void runPhaseStep(AccessibilityNodeInfo root, long now) {
        if (youtubeMode) {
            handleYouTubeStep(root, now);
            return;
        }
        switch (phase) {
            case PHASE_WAIT_LAUNCH:
                handleWaitLaunch(root, now);
                break;
            case PHASE_WAIT_HOME:
                handleWaitHome(root, now);
                break;
            case PHASE_OPEN_SEARCH:
                handleOpenSearch(root, now);
                break;
            case PHASE_ENTER_SEARCH:
                handleEnterSearch(root, now);
                break;
            case PHASE_SELECT_RESULT:
                handleSelectResult(root, now);
                break;
            case PHASE_CLICK_PLAY:
                handleClickPlay(root);
                break;
            default:
                cancelPendingNavigation();
                break;
        }
    }

    private void handleWaitLaunch(AccessibilityNodeInfo root, long now) {
        if (findNodeById(root, id("primary_action")) != null && isShowPageMatching(root, title)) {
            setPhase(PHASE_CLICK_PLAY);
            return;
        }
        if (findNodeById(root, id("search_bar")) != null) {
            setPhase(PHASE_ENTER_SEARCH);
            return;
        }
        if (trySelectProfile(root)) {
            profileClicked = true;
            setPhase(PHASE_WAIT_HOME);
            nextActionAtMs = now + 3_000L;
            return;
        }
        boolean hasWhoIsWatching = findNodeById(root, id("tv_who_is_watching")) != null;
        if (!hasWhoIsWatching && (findNodeById(root, id("menu_item_container")) != null
                || findNodeById(root, id("fragment_player")) != null
                || findNodeById(root, id("player_view")) != null
                || findNodeById(root, id("primary_action")) != null)) {
            Log.i(TAG, "Profile prompt not shown; jumping directly to Search for " + title);
            setPhase(PHASE_OPEN_SEARCH);
        }
    }

    private void sendGatewayReply(String message) {
        sendGatewayReply(message, false);
    }

    private void sendGatewayReply(String message, boolean showControls) {
        if (message == null || message.trim().isEmpty()) {
            return;
        }
        Intent reply = new Intent(ACTION_GATEWAY_REPLY);
        reply.setPackage(getPackageName());
        reply.putExtra("message", message);
        reply.putExtra("showControls", showControls);
        sendBroadcast(reply);
    }

    private void handleWaitHome(AccessibilityNodeInfo root, long now) {
        if (findNodeById(root, id("search_bar")) != null) {
            setPhase(PHASE_ENTER_SEARCH);
            return;
        }
        if (findNodeById(root, id("tv_who_is_watching")) == null
                && findNodeById(root, id("menu_item_container")) != null) {
            setPhase(PHASE_OPEN_SEARCH);
            return;
        }
        if (trySelectProfile(root)) {
            Log.i(TAG, "Retried profile click for " + selectedProfile);
            nextActionAtMs = now + 3_000L;
        }
    }

    private boolean trySelectProfile(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo profileLabel = findNodeByIdAndText(
                root, id("profile_name"), selectedProfile, true);
        if (profileLabel == null && (findNodeById(root, id("tv_who_is_watching")) != null
                || findNodeById(root, id("profile_name")) != null)) {
            profileLabel = findNodeByText(root, selectedProfile, true);
        }
        if (profileLabel == null || !profileLabel.isVisibleToUser()) {
            return false;
        }
        AccessibilityNodeInfo parent = profileLabel.getParent();
        if (parent != null) {
            if (clickOrTap(parent, "profile container " + selectedProfile)) {
                return true;
            }
            AccessibilityNodeInfo avatar = findNodeById(parent, id("iv_profile"));
            if (avatar != null && clickOrTap(avatar, "profile avatar " + selectedProfile)) {
                return true;
            }
        }
        return clickOrTap(profileLabel, "profile label " + selectedProfile);
    }

    private void handleOpenSearch(AccessibilityNodeInfo root, long now) {
        if (findNodeById(root, id("primary_action")) != null) {
            setPhase(PHASE_CLICK_PLAY);
            return;
        }
        if (findNodeById(root, id("search_bar")) != null) {
            setPhase(PHASE_ENTER_SEARCH);
            return;
        }
        AccessibilityNodeInfo searchTitle = findNodeByIdAndText(root, id("tv_title"), "Search", true);
        if (searchTitle != null && searchTitle.isVisibleToUser()) {
            AccessibilityNodeInfo clickable = findClickableAncestor(searchTitle);
            if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                Log.i(TAG, "Clicked expanded sidebar Search");
                nextActionAtMs = now + 1_500L;
                return;
            }
        }
        try {
            Intent exploreIntent = new Intent(Intent.ACTION_VIEW, Uri.parse("hotstar://explore"));
            exploreIntent.setPackage(targetPackage);
            exploreIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            startActivity(exploreIntent);
            Log.i(TAG, "Launched JioHotstar Search screen via hotstar://explore");
            nextActionAtMs = now + 2_200L;
        } catch (RuntimeException e) {
            lastError = "Failed to open search screen: " + e.getMessage();
            Log.w(TAG, lastError, e);
            nextActionAtMs = now + 1_500L;
        }
    }

    private void handleEnterSearch(AccessibilityNodeInfo root, long now) {
        if (findNodeById(root, id("primary_action")) != null) {
            setPhase(PHASE_CLICK_PLAY);
            return;
        }
        if (findNodeById(root, id("hero_img")) != null
                || findNodeById(root, id("suggest_text")) != null) {
            setPhase(PHASE_SELECT_RESULT);
            return;
        }
        if (!historyClicked) {
            AccessibilityNodeInfo historyMatch = findNodeByIdAndText(root, id("history_record"), title, false);
            if (historyMatch != null && clickOrTap(historyMatch, "search history " + title)) {
                historyClicked = true;
                setPhase(PHASE_SELECT_RESULT);
                nextActionAtMs = now + 2_000L;
                return;
            }
        }
        if (!searchTextEntered) {
            AccessibilityNodeInfo edit = findNodeById(root, id("search_bar"));
            if (edit == null) {
                edit = findEdit(root);
            }
            if (edit != null) {
                edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                Bundle b = new Bundle();
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, title);
                boolean setOk = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                Log.i(TAG, "Entered search query=" + title + " setOk=" + setOk);
                if (setOk) {
                    searchTextEntered = true;
                    setPhase(PHASE_SELECT_RESULT);
                    nextActionAtMs = now + SEARCH_SETTLE_MS;
                    return;
                }
            }
        }
        if (clickAny(new String[]{"Search", "search"})) {
            nextActionAtMs = now + 800L;
        }
    }

    private void handleSelectResult(AccessibilityNodeInfo root, long now) {
        if (findNodeById(root, id("primary_action")) != null) {
            setPhase(PHASE_CLICK_PLAY);
            return;
        }
        AccessibilityNodeInfo heroTitle = findNodeById(root, id("hero_title"));
        if (heroTitle != null && textMatches(heroTitle.getText(), title, false)) {
            AccessibilityNodeInfo heroImg = findNodeById(root, id("hero_img"));
            if (heroImg != null && clickOrTap(heroImg, "hero result " + title)) {
                nextActionAtMs = now + 2_000L;
                return;
            }
        }
        AccessibilityNodeInfo exactSuggest = findNodeByIdAndText(root, id("suggest_text"), title, true);
        if (exactSuggest != null && clickOrTap(exactSuggest, "exact suggestion " + title)) {
            nextActionAtMs = now + 2_000L;
            return;
        }
        AccessibilityNodeInfo partialSuggest = findNodeByIdAndText(root, id("suggest_text"), title, false);
        if (partialSuggest != null && clickOrTap(partialSuggest, "suggestion " + title)) {
            nextActionAtMs = now + 2_000L;
            return;
        }
        AccessibilityNodeInfo horizontalMatch = findNodeByIdAndText(
                root, id("search_horizontal_title"), title, false);
        if (horizontalMatch != null && clickOrTap(horizontalMatch, "horizontal result " + title)) {
            nextActionAtMs = now + 2_000L;
            return;
        }
        AccessibilityNodeInfo fallbackHero = findNodeById(root, id("hero_img"));
        if (fallbackHero != null && now - phaseStartedAtMs > 4_000L
                && clickOrTap(fallbackHero, "top hero fallback")) {
            nextActionAtMs = now + 2_000L;
            return;
        }
        if (historyClicked && !searchTextEntered && findNodeById(root, id("search_bar")) != null
                && now - phaseStartedAtMs > 3_000L) {
            Log.i(TAG, "History click did not leave search screen; entering query text");
            setPhase(PHASE_ENTER_SEARCH);
        }
    }

    private void handleClickPlay(AccessibilityNodeInfo root) {
        AccessibilityNodeInfo primary = findNodeById(root, id("primary_action"));
        if (primary != null) {
            AccessibilityNodeInfo label = findNodeById(primary, id("textLabel"));
            String labelText = label == null || label.getText() == null ? "primary_action" : label.getText().toString();
            if (clickOrTap(primary, "primary_action (" + labelText + ")")) {
                Log.i(TAG, "Playback started for " + title + " via " + labelText);
                sendGatewayReply("▶️ Playing \"" + title + "\" (profile " + selectedProfile + ")", true);
                cancelPendingNavigation();
                return;
            }
        }
        if (clickAny(new String[]{"Resume", "Continue watching", "Watch now", "Play"})) {
            Log.i(TAG, "Playback started for " + title + " via text match");
            sendGatewayReply("▶️ Playing \"" + title + "\" (profile " + selectedProfile + ")", true);
            cancelPendingNavigation();
        }
    }

    private boolean isShowPageMatching(AccessibilityNodeInfo root, String expectedTitle) {
        AccessibilityNodeInfo desc = findNodeById(root, id("tv_description"));
        return desc != null || findNodeByText(root, expectedTitle, false) != null;
    }

    private boolean clickOrTap(AccessibilityNodeInfo node, String description) {
        if (node == null) {
            return false;
        }
        AccessibilityNodeInfo clickable = findClickableAncestor(node);
        if (clickable != null && clickable.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
            Log.i(TAG, "ACTION_CLICK succeeded: " + description);
            return true;
        }
        Rect bounds = new Rect();
        (clickable != null ? clickable : node).getBoundsInScreen(bounds);
        if (bounds.isEmpty()) {
            return false;
        }
        boolean dispatched = tapPoint(bounds.centerX(), bounds.centerY());
        Log.i(TAG, "dispatchGesture tap (" + bounds.centerX() + "," + bounds.centerY()
                + ") for " + description + "=" + dispatched);
        return dispatched;
    }

    private boolean tapPoint(int x, int y) {
        Path path = new Path();
        path.moveTo(x, y);
        GestureDescription gesture = new GestureDescription.Builder()
                .addStroke(new GestureDescription.StrokeDescription(path, 0L, 60L))
                .build();
        return dispatchGesture(gesture, null, null);
    }

    private AccessibilityNodeInfo findClickableAncestor(AccessibilityNodeInfo node) {
        AccessibilityNodeInfo current = node;
        while (current != null) {
            if (current.isClickable()) {
                return current;
            }
            current = current.getParent();
        }
        return null;
    }

    private AccessibilityNodeInfo findNodeById(AccessibilityNodeInfo root, String viewId) {
        if (root == null || viewId == null) {
            return null;
        }
        if (viewId.equals(root.getViewIdResourceName())) {
            return root;
        }
        for (int i = 0; i < root.getChildCount(); i++) {
            AccessibilityNodeInfo found = findNodeById(root.getChild(i), viewId);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findNodeByIdAndText(
            AccessibilityNodeInfo root, String viewId, String target, boolean exact) {
        if (root == null || viewId == null) {
            return null;
        }
        if (viewId.equals(root.getViewIdResourceName())
                && (textMatches(root.getText(), target, exact)
                || textMatches(root.getContentDescription(), target, exact))) {
            return root;
        }
        for (int i = 0; i < root.getChildCount(); i++) {
            AccessibilityNodeInfo found = findNodeByIdAndText(root.getChild(i), viewId, target, exact);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    private AccessibilityNodeInfo findNodeByText(AccessibilityNodeInfo root, String target, boolean exact) {
        if (root == null) {
            return null;
        }
        if (textMatches(root.getText(), target, exact)
                || textMatches(root.getContentDescription(), target, exact)) {
            return root;
        }
        for (int i = 0; i < root.getChildCount(); i++) {
            AccessibilityNodeInfo found = findNodeByText(root.getChild(i), target, exact);
            if (found != null) {
                return found;
            }
        }
        return null;
    }

    static boolean textMatches(CharSequence actual, String expected, boolean exact) {
        if (actual == null || expected == null) {
            return false;
        }
        String a = actual.toString().trim();
        String e = expected.trim();
        if (a.isEmpty() || e.isEmpty()) {
            return false;
        }
        return exact ? a.equalsIgnoreCase(e) : a.toLowerCase().contains(e.toLowerCase());
    }

    private AccessibilityNodeInfo findEdit(AccessibilityNodeInfo n) {
        if (n == null) {
            return null;
        }
        if (n.isEditable()) {
            return n;
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            AccessibilityNodeInfo r = findEdit(n.getChild(i));
            if (r != null) {
                return r;
            }
        }
        return null;
    }

    private boolean clickById(AccessibilityNodeInfo root, String viewId) {
        AccessibilityNodeInfo node = findNodeById(root, viewId);
        return node != null && clickOrTap(node, viewId);
    }

    private boolean clickAny(String[] texts) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        for (String t : texts) {
            AccessibilityNodeInfo match = findNodeByText(root, t, false);
            if (match != null && clickOrTap(match, t)) {
                return true;
            }
        }
        return false;
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent e) {
        if (e == null) {
            return;
        }
        long now = SystemClock.elapsedRealtime();
        lastEventElapsedMs = now;
        lastEventPackage = e.getPackageName() == null ? "" : e.getPackageName().toString();
        if (e.getEventType() == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED
                && now - lastEventLogElapsedMs >= 2000L) {
            lastEventLogElapsedMs = now;
            Log.i(TAG, "onAccessibilityEvent: type=WINDOW_STATE_CHANGED pkg="
                    + lastEventPackage + " cls=" + e.getClassName() + " phase=" + phase);
        }
    }

    @Override
    public void onInterrupt() {
        Log.w(TAG, "onInterrupt: AccessibilityService interrupted by system");
    }

    @Override
    public boolean onUnbind(Intent intent) {
        Log.w(TAG, "onUnbind: HotstarAccessibilityService unbound by system");
        serviceConnected = false;
        cancelPendingNavigation();
        unregisterCommandReceiver();
        return super.onUnbind(intent);
    }

    @Override
    public void onDestroy() {
        Log.w(TAG, "onDestroy: HotstarAccessibilityService destroyed");
        serviceConnected = false;
        cancelPendingNavigation();
        unregisterCommandReceiver();
        super.onDestroy();
    }
}

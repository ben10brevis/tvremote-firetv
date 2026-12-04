package com.navvora.tvaccess;

import android.accessibilityservice.AccessibilityService;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Log;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;

/**
 * Accessibility companion service for JioHotstar navigation and playback control on Fire OS 7 / Android 9.
 * Tracks true runtime binding state via onServiceConnected() / onUnbind() / onDestroy().
 */
public class HotstarAccessibilityService extends AccessibilityService {
    private static final String TAG = "TVAccess.A11y";
    static final String ACTION_COMMAND = "com.navvora.tvaccess.COMMAND";

    private static volatile boolean serviceConnected = false;
    private static volatile long connectedAtElapsedMs = 0L;
    private static volatile long lastEventElapsedMs = 0L;
    private static volatile String lastError = "";
    private static volatile String lastEventPackage = "";

    private Handler handler;
    private String title = AppConfig.DEFAULT_SERIAL;
    private int phase = 0;
    private BroadcastReceiver receiver;
    private long lastEventLogElapsedMs = 0L;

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
                    } else if ("HOME".equals(action)) {
                        cancelPendingNavigation();
                        performGlobalAction(GLOBAL_ACTION_HOME);
                    } else if ("PAUSE".equals(action)) {
                        clickAny(new String[]{"Pause", "pause"});
                    } else if ("RESUME".equals(action)) {
                        clickAny(new String[]{"Resume", "Play", "Continue watching"});
                    } else if ("STOP".equals(action)) {
                        cancelPendingNavigation();
                        clickAny(new String[]{"Stop", "Close"});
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

    private void cancelPendingNavigation() {
        if (handler != null) {
            handler.removeCallbacksAndMessages(null);
        }
        phase = 0;
    }

    private void startSerial(String requestedTitle) {
        cancelPendingNavigation();
        title = (requestedTitle == null || requestedTitle.trim().isEmpty())
                ? AppConfig.DEFAULT_SERIAL
                : requestedTitle.trim();
        phase = 0;
        String pkg = AppConfig.getHotstarPackage(this);
        try {
            PackageManager pm = getPackageManager();
            pm.getPackageInfo(pkg, 0);
            Intent launch = pm.getLaunchIntentForPackage(pkg);
            if (launch == null) {
                launch = pm.getLeanbackLaunchIntentForPackage(pkg);
            }
            if (launch == null) {
                lastError = "No launch intent found for package: " + pkg;
                Log.w(TAG, lastError);
                return;
            }
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(launch);
            Log.i(TAG, "Launched JioHotstar package=" + pkg + " for serial");

            handler.postDelayed(() -> {
                phase = 1;
                boolean profileClicked = clickExact(AppConfig.DEFAULT_PROFILE);
                Log.i(TAG, "Phase 1 profile click (" + AppConfig.DEFAULT_PROFILE + ")=" + profileClicked);
                handler.postDelayed(() -> {
                    phase = 2;
                    if (!clickAny(new String[]{"Search", "search"})) {
                        handler.postDelayed(() -> clickAny(new String[]{"Search", "search"}), 2500);
                    }
                    handler.postDelayed(this::enterSearch, 3000);
                }, 3500);
            }, 9000);
        } catch (PackageManager.NameNotFoundException e) {
            lastError = "Package not installed: " + pkg;
            Log.w(TAG, lastError, e);
        } catch (RuntimeException e) {
            lastError = "Failed to launch " + pkg + ": " + e.getMessage();
            Log.e(TAG, lastError, e);
        }
    }

    private void enterSearch() {
        try {
            AccessibilityNodeInfo root = getRootInActiveWindow();
            if (root == null) {
                Log.w(TAG, "enterSearch: root window is null");
                return;
            }
            AccessibilityNodeInfo edit = findEdit(root);
            if (edit != null) {
                edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);
                Bundle b = new Bundle();
                b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, title);
                boolean setOk = edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, b);
                Log.i(TAG, "enterSearch: ACTION_SET_TEXT=" + setOk);
                handler.postDelayed(() -> clickAny(new String[]{title}), 4500);
            } else {
                clickAny(new String[]{"Search", "search"});
                handler.postDelayed(this::enterSearch, 1800);
            }
        } catch (RuntimeException e) {
            lastError = "enterSearch error: " + e.getMessage();
            Log.e(TAG, lastError, e);
        }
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

    private boolean clickExact(String text) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        return root != null && clickNode(root, text, true);
    }

    private boolean clickAny(String[] texts) {
        AccessibilityNodeInfo root = getRootInActiveWindow();
        if (root == null) {
            return false;
        }
        for (String t : texts) {
            if (clickNode(root, t, false)) {
                return true;
            }
        }
        return false;
    }

    private boolean clickNode(AccessibilityNodeInfo n, String text, boolean exact) {
        if (n == null) {
            return false;
        }
        CharSequence cs = n.getText();
        CharSequence ds = n.getContentDescription();
        String s = cs == null ? "" : cs.toString();
        String d = ds == null ? "" : ds.toString();
        boolean match = exact
                ? (s.equalsIgnoreCase(text) || d.equalsIgnoreCase(text))
                : (s.toLowerCase().contains(text.toLowerCase()) || d.toLowerCase().contains(text.toLowerCase()));
        if (match) {
            AccessibilityNodeInfo p = n;
            while (p != null) {
                if (p.isClickable() && p.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    return true;
                }
                p = p.getParent();
            }
        }
        for (int i = 0; i < n.getChildCount(); i++) {
            if (clickNode(n.getChild(i), text, exact)) {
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

        if (phase < 2) {
            return;
        }
        try {
            if (phase == 2) {
                if (clickAny(new String[]{title})) {
                    phase = 3;
                    Log.i(TAG, "Phase 2 -> 3: selected show tile");
                    handler.postDelayed(() -> {
                        if (!clickAny(new String[]{"Continue watching", "Resume", "Play", "Watch now"})) {
                            clickAny(new String[]{"Play"});
                        }
                        phase = 4;
                        Log.i(TAG, "Phase 3 -> 4: playback action dispatched");
                    }, 5000);
                }
            } else if (phase == 3) {
                if (clickAny(new String[]{"Continue watching", "Resume", "Watch now"})) {
                    phase = 4;
                    Log.i(TAG, "Phase 3 -> 4: resume action dispatched");
                }
            }
        } catch (RuntimeException ex) {
            lastError = "onAccessibilityEvent error: " + ex.getMessage();
            Log.e(TAG, lastError, ex);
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

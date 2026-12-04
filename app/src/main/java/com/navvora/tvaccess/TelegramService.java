package com.navvora.tvaccess;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.os.IBinder;
import android.os.SystemClock;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;

/**
 * Foreground service polling Telegram Bot API for allowlisted remote control commands.
 */
public class TelegramService extends Service {
    private static final String TAG = "TVAccess.Telegram";
    private static volatile boolean serviceRunning = false;

    private volatile boolean running = false;
    private Thread worker;
    private long offset = 0;

    static boolean isServiceRunning() {
        return serviceRunning;
    }

    static final class ParsedCommand {
        final String action;
        final String arg;
        final String immediateReply;

        ParsedCommand(String action, String arg, String immediateReply) {
            this.action = action;
            this.arg = arg;
            this.immediateReply = immediateReply;
        }
    }

    static ParsedCommand parseCommand(String rawCmd) {
        String cmd = stripBotMention(rawCmd);
        String lower = cmd.toLowerCase();
        if (lower.equals("/start") || lower.equals("/help")) {
            return new ParsedCommand(
                    "", "",
                    "📺 TV Access ready\n/serial — resume " + AppConfig.DEFAULT_SERIAL
                            + "\n/serial <name> — play another serial\n/pause · /resume · /stop · /home · /status");
        }
        if (lower.equals("/serial") || lower.startsWith("/serial ")) {
            String arg = cmd.length() > 7 ? cmd.substring(7).trim() : AppConfig.DEFAULT_SERIAL;
            if (arg.isEmpty()) {
                arg = AppConfig.DEFAULT_SERIAL;
            }
            return new ParsedCommand("SERIAL", arg, null);
        }
        if (lower.equals("/pause")) {
            return new ParsedCommand("PAUSE", "", null);
        }
        if (lower.equals("/resume")) {
            return new ParsedCommand("RESUME", "", null);
        }
        if (lower.equals("/stop")) {
            return new ParsedCommand("STOP", "", null);
        }
        if (lower.equals("/home")) {
            return new ParsedCommand("HOME", "", null);
        }
        if (lower.equals("/status")) {
            return new ParsedCommand("STATUS", "", null);
        }
        return new ParsedCommand("", "", "Unknown command. Send /help.");
    }

    private static String stripBotMention(String rawCmd) {
        String trimmed = rawCmd == null ? "" : rawCmd.trim();
        if (!trimmed.startsWith("/")) {
            return trimmed;
        }
        int spaceIdx = -1;
        for (int i = 0; i < trimmed.length(); i++) {
            if (Character.isWhitespace(trimmed.charAt(i))) {
                spaceIdx = i;
                break;
            }
        }
        String firstToken = spaceIdx >= 0 ? trimmed.substring(0, spaceIdx) : trimmed;
        int atIdx = firstToken.indexOf('@');
        if (atIdx <= 0) {
            return trimmed;
        }
        String baseCmd = firstToken.substring(0, atIdx);
        return spaceIdx >= 0 ? baseCmd + trimmed.substring(spaceIdx) : baseCmd;
    }

    static String formatStatusMessage(
            boolean a11yConnected,
            boolean a11yListedInSettings,
            String pkg,
            long lastEventAgeSec,
            String lastError) {
        StringBuilder sb = new StringBuilder();
        sb.append("TV Access listener: ONLINE\n");
        if (a11yConnected) {
            sb.append("Accessibility service: CONNECTED (onServiceConnected active)\n");
        } else if (a11yListedInSettings) {
            sb.append("Accessibility service: NOT BOUND (listed in settings, but Android has not connected it)\n");
        } else {
            sb.append("Accessibility service: DISABLED (enable TV Access in Fire TV Accessibility settings)\n");
        }
        sb.append("JioHotstar package: ").append(pkg).append("\n");
        sb.append("Default serial: ").append(AppConfig.DEFAULT_SERIAL)
                .append(" (profile ").append(AppConfig.DEFAULT_PROFILE).append(")");
        if (a11yConnected && lastEventAgeSec >= 0) {
            sb.append("\nLast accessibility event: ").append(lastEventAgeSec).append("s ago");
        }
        if (lastError != null && !lastError.isEmpty()) {
            sb.append("\nLast error: ").append(lastError);
        }
        return sb.toString();
    }

    @Override
    public void onCreate() {
        super.onCreate();
        serviceRunning = true;
        startForeground(41, notification());
        Log.i(TAG, "onCreate: TelegramService started in foreground");
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (!running) {
            running = true;
            worker = new Thread(this::poll, "tvaccess-telegram");
            worker.start();
            Log.i(TAG, "onStartCommand: polling thread started");
        }
        return START_STICKY;
    }

    private Notification notification() {
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (nm != null) {
            nm.createNotificationChannel(
                    new NotificationChannel("tvaccess", "TV Access", NotificationManager.IMPORTANCE_LOW));
        }
        return new Notification.Builder(this, "tvaccess")
                .setContentTitle("TV Access is running")
                .setContentText("Waiting for your secure Telegram commands")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .build();
    }

    private void poll() {
        while (running) {
            try {
                String token = AppConfig.getBotToken(this);
                String allowed = AppConfig.getChatId(this);
                if (token.isEmpty() || allowed.isEmpty()) {
                    Thread.sleep(5000);
                    continue;
                }
                JSONObject root = request("getUpdates?timeout=25&offset=" + offset, token);
                JSONArray arr = root.optJSONArray("result");
                if (arr == null) {
                    continue;
                }
                for (int n = 0; n < arr.length(); n++) {
                    JSONObject u = arr.getJSONObject(n);
                    offset = u.optLong("update_id") + 1;
                    JSONObject msg = u.optJSONObject("message");
                    if (msg == null) {
                        continue;
                    }
                    JSONObject from = msg.optJSONObject("chat");
                    if (from == null || !AppConfig.isChatAllowed(allowed, from.optString("id"))) {
                        continue;
                    }
                    String text = msg.optString("text", "").trim();
                    handle(token, from.optString("id"), text);
                }
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                Log.w(TAG, "Telegram poll error: " + e.getClass().getSimpleName());
                try {
                    Thread.sleep(4000);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        }
    }

    private void handle(String token, String chat, String cmd) {
        ParsedCommand parsed = parseCommand(cmd);
        if (parsed.immediateReply != null) {
            send(token, chat, parsed.immediateReply);
            return;
        }
        if ("STATUS".equals(parsed.action)) {
            boolean connected = HotstarAccessibilityService.isConnected();
            boolean listed = AppConfig.isAccessibilityListedInSettings(this);
            long lastEvtMs = HotstarAccessibilityService.getLastEventElapsedMs();
            long ageSec = lastEvtMs > 0
                    ? Math.max(0L, (SystemClock.elapsedRealtime() - lastEvtMs) / 1000L)
                    : -1L;
            send(token, chat, formatStatusMessage(
                    connected,
                    listed,
                    AppConfig.getHotstarPackage(this),
                    ageSec,
                    HotstarAccessibilityService.getLastError()));
            return;
        }
        if (!HotstarAccessibilityService.isConnected()) {
            String hint = AppConfig.isAccessibilityListedInSettings(this)
                    ? "Listed in Secure Settings, but Android has not bound it."
                    : "Enable TV Access in Fire TV Accessibility settings.";
            send(token, chat, "Command NOT executed (" + parsed.action
                    + "): TV Access Accessibility Service is not connected. " + hint);
            return;
        }
        Intent in = new Intent(HotstarAccessibilityService.ACTION_COMMAND);
        in.setPackage(getPackageName());
        in.putExtra("action", parsed.action);
        in.putExtra("arg", parsed.arg);
        sendBroadcast(in);
        send(token, chat, "Command received: " + parsed.action
                + (parsed.arg.isEmpty() ? "" : " — " + parsed.arg)
                + ". I'll report if navigation cannot continue.");
    }

    private JSONObject request(String path, String token) throws Exception {
        URL u = new URL("https://api.telegram.org/bot" + token + "/" + path);
        HttpURLConnection c = (HttpURLConnection) u.openConnection();
        c.setConnectTimeout(15000);
        c.setReadTimeout(35000);
        try (InputStream in = c.getInputStream()) {
            return new JSONObject(new String(read(in), "UTF-8"));
        } finally {
            c.disconnect();
        }
    }

    private void send(String token, String chat, String message) {
        try {
            String data = "chat_id=" + URLEncoder.encode(chat, "UTF-8")
                    + "&text=" + URLEncoder.encode(message, "UTF-8");
            URL u = new URL("https://api.telegram.org/bot" + token + "/sendMessage");
            HttpURLConnection c = (HttpURLConnection) u.openConnection();
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setConnectTimeout(10000);
            c.setReadTimeout(10000);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            try (OutputStream o = c.getOutputStream()) {
                o.write(data.getBytes("UTF-8"));
            }
            c.getInputStream().close();
            c.disconnect();
        } catch (Exception e) {
            Log.w(TAG, "Telegram send error: " + e.getClass().getSimpleName());
        }
    }

    private byte[] read(InputStream in) throws Exception {
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        byte[] x = new byte[4096];
        int n;
        while ((n = in.read(x)) != -1) {
            b.write(x, 0, n);
        }
        return b.toByteArray();
    }

    @Override
    public void onDestroy() {
        running = false;
        serviceRunning = false;
        if (worker != null) {
            worker.interrupt();
        }
        Log.i(TAG, "onDestroy: TelegramService stopped");
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

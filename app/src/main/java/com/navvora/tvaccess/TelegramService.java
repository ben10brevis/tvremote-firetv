package com.navvora.tvaccess;
import android.app.Notification;import android.app.NotificationChannel;import android.app.NotificationManager;import android.app.Service;import android.content.BroadcastReceiver;import android.content.Context;import android.content.Intent;import android.content.IntentFilter;import android.os.IBinder;import android.os.SystemClock;import android.util.Log;import org.json.JSONArray;import org.json.JSONObject;
import java.util.concurrent.ExecutorService;import java.util.concurrent.Executors;
/** Polls only this paired Fire TV's command queue on the TV Access gateway. */
public class TelegramService extends Service {
    private static final String TAG = "TVAccess.Gateway";
    private static volatile boolean serviceRunning = false;
    private volatile boolean running;
    private Thread worker;
    private final ExecutorService replyIo = Executors.newSingleThreadExecutor();
    private BroadcastReceiver replyReceiver;

    static boolean isServiceRunning() { return serviceRunning; }

    @Override public void onCreate() {
        super.onCreate();
        serviceRunning = true;
        startForeground(41, notification());
        replyReceiver = new BroadcastReceiver() {
            @Override public void onReceive(Context c, Intent i) {
                String msg = i == null ? null : i.getStringExtra("message");
                boolean showControls = i != null && i.getBooleanExtra("showControls", false);
                if (msg != null && !msg.trim().isEmpty()) {
                    replyIo.execute(() -> sendReply(msg.trim(), showControls));
                }
            }
        };
        registerReceiver(replyReceiver, new IntentFilter(HotstarAccessibilityService.ACTION_GATEWAY_REPLY));
    }

    @Override public int onStartCommand(Intent i, int f, int id) {
        if (!DeviceStore.isPaired(this)) { stopSelf(); return START_NOT_STICKY; }
        if (!running) {
            running = true;
            worker = new Thread(this::poll, "tvaccess-gateway");
            worker.start();
        }
        return START_STICKY;
    }

    private Notification notification() {
        NotificationManager n = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        if (n != null) n.createNotificationChannel(new NotificationChannel("tvaccess", "TV Access", NotificationManager.IMPORTANCE_LOW));
        return new Notification.Builder(this, "tvaccess")
                .setContentTitle("TV Access is connected")
                .setContentText("Waiting for commands from @firetvremotebot")
                .setSmallIcon(android.R.drawable.ic_media_play).build();
    }

    private void poll() {
        while (running) {
            try {
                JSONObject r = GatewayClient.request(this, "/device/commands", "GET", null);
                if (r.optInt("httpStatus") == 401) {
                    DeviceStore.clear(this);
                    Log.w(TAG, "Gateway rejected device credential; pair again.");
                    break;
                }
                JSONArray a = r.optJSONArray("commands");
                if (a != null && a.length() > 0) {
                    JSONArray ackIds = new JSONArray();
                    for (int i = 0; i < a.length(); i++) {
                        JSONObject c = a.getJSONObject(i);
                        long id = c.optLong("id");
                        if (id > 0) ackIds.put(id);
                        dispatch(c.optString("action"), c.optString("argument"));
                    }
                    if (ackIds.length() > 0) {
                        GatewayClient.request(this, "/device/commands/ack", "POST", new JSONObject().put("ids", ackIds));
                    }
                }
                Thread.sleep(2500L);
            } catch (InterruptedException e) {
                break;
            } catch (Exception e) {
                Log.w(TAG, "Gateway poll failed: " + e.getClass().getSimpleName());
                try { Thread.sleep(5000L); } catch (InterruptedException ignored) { break; }
            }
        }
        running = false;
        serviceRunning = false;
        stopSelf();
    }

    private void dispatch(String a, String arg) {
        if ("STATUS".equals(a)) {
            long t = HotstarAccessibilityService.getLastEventElapsedMs();
            long age = t > 0 ? Math.max(0L, (SystemClock.elapsedRealtime() - t) / 1000L) : -1L;
            sendReply("TV Access: " + HotstarAccessibilityService.getDiagnosticSummary(this)
                    + "\nJioHotstar: " + AppConfig.getHotstarPackage(this)
                    + "\nDefault serial: " + AppConfig.DEFAULT_SERIAL + " (profile " + AppConfig.DEFAULT_PROFILE + ")"
                    + (age >= 0 ? "\nLast accessibility event: " + age + "s ago" : ""));
            return;
        }
        if (!HotstarAccessibilityService.isConnected()) {
            sendReply("Command not executed: TV Access Accessibility Service is not connected. Enable it in Fire TV Accessibility settings.");
            return;
        }
        Intent in = new Intent(HotstarAccessibilityService.ACTION_COMMAND);
        in.setPackage(getPackageName());
        in.putExtra("action", a);
        in.putExtra("arg", arg);
        sendBroadcast(in);
    }

    private void sendReply(String m) {
        sendReply(m, false);
    }

    private void sendReply(String m, boolean showControls) {
        try {
            JSONObject payload = new JSONObject().put("message", m);
            if (showControls) {
                payload.put("showControls", true);
            }
            GatewayClient.request(this, "/device/reply", "POST", payload);
        } catch (Exception e) {
            Log.w(TAG, "Device reply failed: " + e.getClass().getSimpleName());
        }
    }

    @Override public void onDestroy() {
        running = false;
        serviceRunning = false;
        if (replyReceiver != null) {
            try { unregisterReceiver(replyReceiver); } catch (IllegalArgumentException ignored) {}
            replyReceiver = null;
        }
        replyIo.shutdownNow();
        if (worker != null) worker.interrupt();
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent i) { return null; }
}
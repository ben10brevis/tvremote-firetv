package com.navvora.tvaccess;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ImageView;
import android.content.ClipboardManager;
import android.content.ClipData;
import android.app.AlertDialog;
import android.widget.ScrollView;
import android.widget.TextView;
import org.json.JSONObject;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Premium liquid-glass companion UI for the shared @firetvremotebot service. */
public class MainActivity extends Activity {
    private TextView state, diagnostics, pairCode;
    private Button pairButton;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private volatile boolean checking;
    private int white = Color.WHITE, muted = 0xffb8c7df;

    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(0xff070b18);
        getWindow().setNavigationBarColor(0xff070b18);
        getWindow().getDecorView().setSystemUiVisibility(0);
        buildUi();
        refreshStatus();
        if (DeviceStore.isPaired(this) && !TelegramService.isServiceRunning())
            startForegroundService(new Intent(this, TelegramService.class));
    }

    private void buildUi() {
        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(dp(22), dp(24), dp(22), dp(28));
        root.setBackground(new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xff080d20,0xff10102b,0xff080b18}));
        scroll.addView(root);

        LinearLayout brand = new LinearLayout(this);
        brand.setGravity(Gravity.CENTER_VERTICAL);
        brand.setPadding(0,0,0,dp(20));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.drawable.tv_access_logo);
        logo.setScaleType(ImageView.ScaleType.CENTER_CROP);
        logo.setBackground(round(new int[]{0xff07152b,0xff07152b}, 0xff36bfff, 18));
        brand.addView(logo, new LinearLayout.LayoutParams(dp(68),dp(68)));
        LinearLayout names = new LinearLayout(this); names.setOrientation(LinearLayout.VERTICAL);
        names.setPadding(dp(14),0,0,0);
        TextView title = text("TV ACCESS",25,white,true);
        TextView subtitle = text("FIRE TV COMPANION",11,0xff91a9d5,true);
        names.addView(title); names.addView(subtitle); brand.addView(names);
        root.addView(brand);

        LinearLayout hero = card();
        TextView welcome = text("Your TV. Your control.",23,white,true);
        TextView desc = text("Pair your Fire TV with a six-digit code, then control it from Telegram on your phone.",14,muted,false);
        desc.setPadding(0,dp(8),0,dp(4));
        hero.addView(welcome); hero.addView(desc);
        TextView chip = text("✦  JioHotstar automation  •  Fire TV",12,0xffb9a2ff,true);
        chip.setPadding(0,dp(14),0,0); hero.addView(chip);
        root.addView(hero, gapParams(0,0,0,16));

        TextView section = text("DEVICE CONNECTION",12,0xff8da9df,true);
        section.setPadding(dp(4),dp(8),0,dp(9)); root.addView(section);
        LinearLayout statusCard = card();
        state = text("Checking connection…",17,white,true);
        pairCode = text("",25,0xff80dfff,true); pairCode.setGravity(Gravity.CENTER);
        pairCode.setPadding(0,dp(8),0,dp(8));
        diagnostics = text("Connecting to gateway…",12,muted,false);
        statusCard.addView(state); statusCard.addView(pairCode); statusCard.addView(diagnostics);
        root.addView(statusCard, gapParams(0,0,0,14));

        pairButton = actionButton("Connect Telegram account", true);
        root.addView(pairButton, gapParams(0,0,0,10));
        pairButton.setOnClickListener(v -> createPairing());

                TextView setup = text("FIRE TV SETUP",12,0xff8da9df,true);
        setup.setPadding(dp(4),dp(14),0,dp(9)); root.addView(setup);
        Button access = actionButton("Open Fire TV Accessibility settings", false);
        root.addView(access,gapParams(0,0,0,10));
        access.setOnClickListener(v -> openAccessibilitySettings());
        Button adbHelp = actionButton("Alternative setup (ADB)", false);
        root.addView(adbHelp,gapParams(0,0,0,10));
        adbHelp.setOnClickListener(v -> showAdbHelp());
        Button settings = actionButton("App & battery settings", false);
        root.addView(settings,gapParams(0,0,0,10));
        settings.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName()))));
        Button refresh = actionButton("↻   Refresh device status", false);
        root.addView(refresh); refresh.setOnClickListener(v -> refreshStatus());

        TextView footer = text("SECURE PAIRING  •  PRIVATE DEVICE LINK\nMade with ♥ by Navvora",10,0xff7085ad,false);
        footer.setGravity(Gravity.CENTER); footer.setPadding(0,dp(24),0,0); root.addView(footer);
        setContentView(scroll);
    }

    private LinearLayout card() {
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL); box.setPadding(dp(18),dp(18),dp(18),dp(18));
        box.setBackground(round(new int[]{0xdd192544,0xcc101a33},0x665b82c9,22));
        return box;
    }
    private GradientDrawable round(int[] colors,int stroke,int radius) {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TL_BR,colors);
        d.setCornerRadius(dp(radius)); d.setStroke(dp(1),stroke); return d;
    }
    private Button actionButton(String label, boolean primary) {
        Button b = new Button(this); b.setText(label); b.setAllCaps(false);
        b.setTextSize(15); b.setTypeface(Typeface.DEFAULT,Typeface.BOLD); b.setTextColor(white);
        b.setPadding(dp(12),dp(8),dp(12),dp(8));
        GradientDrawable focused = round(
                primary ? new int[]{0xff2899ff, 0xff8b52ff} : new int[]{0xff334873, 0xff223358},
                0xffffffff, 18);
        focused.setStroke(dp(2), 0xff80e5ff);
        GradientDrawable normal = round(
                primary ? new int[]{0xff147fe8, 0xff7139d9} : new int[]{0xdd263657, 0xdd182541},
                primary ? 0xff72d9ff : 0x665e83bd, 18);
        StateListDrawable bg = new StateListDrawable();
        bg.addState(new int[]{android.R.attr.state_focused}, focused);
        bg.addState(new int[]{android.R.attr.state_pressed}, focused);
        bg.addState(new int[]{}, normal);
        b.setBackground(bg);
        return b;
    }
    private TextView text(String value,float size,int color,boolean bold) {
        TextView t=new TextView(this);t.setText(value);t.setTextSize(size);t.setTextColor(color);
        if(bold)t.setTypeface(Typeface.DEFAULT,Typeface.BOLD);return t;
    }
    private LinearLayout.LayoutParams gapParams(int l,int t,int r,int b) {
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(-1,-2);
        p.setMargins(l,dp(t),r,dp(b));return p;
    }
    private int dp(int v){return (int)(v*getResources().getDisplayMetrics().density+0.5f);}


    private void openAccessibilitySettings() {
        try {
            startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS));
        } catch (RuntimeException first) {
            try { startActivity(new Intent(Settings.ACTION_SETTINGS)); }
            catch (RuntimeException second) { showAdbHelp(); }
        }
    }

    private void showAdbHelp() {
        String target = getPackageName() + "/.HotstarAccessibilityService";
        String existing = Settings.Secure.getString(getContentResolver(), Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
        String combined;
        if (existing != null && !existing.trim().isEmpty()) {
            combined = AppConfig.containsServiceComponent(existing, getPackageName(), HotstarAccessibilityService.class.getName())
                    ? existing.trim()
                    : existing.trim() + ":" + target;
        } else {
            combined = target;
        }
        String command = "adb shell settings put secure enabled_accessibility_services " + combined + "\nadb shell settings put secure accessibility_enabled 1";
        new AlertDialog.Builder(this)
            .setTitle("Enable with ADB")
            .setMessage("Some Fire TV models hide the Accessibility toggle. Android does not let an app grant this permission to itself.\n\nConnect your PC to the Fire TV with ADB, then run:\n\n" + command)
            .setPositiveButton("Copy command", (d,w) -> {
                ClipboardManager cm=(ClipboardManager)getSystemService(CLIPBOARD_SERVICE);
                cm.setPrimaryClip(ClipData.newPlainText("TV Access ADB command",command));
                diagnostics.setText("ADB command copied. Run it from your PC terminal while connected to the Fire TV.");
            })
            .setNegativeButton("Close",null).show();
    }

    private void createPairing() {
        pairButton.setEnabled(false); pairCode.setText("");
        state.setText("Creating your secure link…");
        io.execute(() -> {
            try {
                JSONObject r=GatewayClient.request(this,"/device/pair/start","POST",new JSONObject().put("name","Fire TV Stick"));
                if(r.optInt("httpStatus")!=200)throw new Exception(r.optString("error","Gateway error"));
                String code=r.getString("code");
                DeviceStore.savePending(this,r.getString("deviceId"),r.getString("deviceToken"));
                runOnUiThread(() -> {
                    pairCode.setText(code);
                    state.setText("Pairing code • valid for 5 minutes");
                    diagnostics.setText("On your phone, open @firetvremotebot and send: /connect "+code+"\nKeep this screen open until connected.");
                    pairButton.setText("Generate new pairing code");pairButton.setEnabled(true);
                    checkPairing();
                });
            } catch(Exception e) {
                runOnUiThread(() -> {state.setText("Couldn't create pairing code");diagnostics.setText(e.getMessage());pairButton.setEnabled(true);});
            }
        });
    }
    private void checkPairing() {
        if(checking||DeviceStore.isPaired(this))return;checking=true;
        io.execute(() -> {
            try {
                JSONObject r=GatewayClient.request(this,"/device/pair/status","GET",null);
                if(r.optInt("httpStatus")==401) {
                    DeviceStore.clear(this);
                    checking=false;
                    runOnUiThread(() -> {
                        pairCode.setText("");
                        state.setText("Pairing code expired");
                        diagnostics.setText("Generate a new pairing code to connect your Fire TV.");
                        pairButton.setText("Connect Telegram account");
                        pairButton.setEnabled(true);
                    });
                    return;
                }
                if(r.optBoolean("paired")) {
                    DeviceStore.markPaired(this,true);
                    runOnUiThread(() -> {
                        pairCode.setText("✓");state.setText("Telegram account connected");
                        diagnostics.setText("Device ID: "+DeviceStore.getDeviceId(this)+"\nUse /show in Telegram to start watching.");
                        pairButton.setText("Connected");pairButton.setEnabled(false);
                        startForegroundService(new Intent(this,TelegramService.class));refreshStatus();
                    });checking=false;return;
                }
            } catch(Exception ignored) {}
            checking=false;
            if(!isFinishing()&&!DeviceStore.isPaired(this))handler.postDelayed(this::checkPairing,3000L);
        });
    }
    private void refreshStatus() {
        boolean bound=HotstarAccessibilityService.isConnected();
        boolean listed=AppConfig.isAccessibilityListedInSettings(this);
        diagnostics.setText("Pairing: "+(DeviceStore.isPaired(this)?"CONNECTED":(DeviceStore.getToken(this).isEmpty()?"NOT PAIRED":"WAITING FOR TELEGRAM CONFIRMATION"))
                +"\nDevice: "+(DeviceStore.getDeviceId(this).isEmpty()?"Not registered":DeviceStore.getDeviceId(this))
                +"\nCommand listener: "+(TelegramService.isServiceRunning()?"Running":"Stopped")
                +"\nAccessibility: "+HotstarAccessibilityService.getDiagnosticSummary(this)
                +"\nSupported app: JioHotstar");
        state.setText(DeviceStore.isPaired(this)?"Your Fire TV is linked":"Ready to connect your Fire TV");
        if(DeviceStore.isPaired(this)&&!TelegramService.isServiceRunning())startForegroundService(new Intent(this,TelegramService.class));
        if(!DeviceStore.isPaired(this)&&!DeviceStore.getToken(this).isEmpty())checkPairing();
        if(pairButton!=null){
            if(DeviceStore.isPaired(this)){pairButton.setText("Connected");pairButton.setEnabled(false);}
            else{pairButton.setText(DeviceStore.getToken(this).isEmpty()?"Connect Telegram account":"Generate new pairing code");pairButton.setEnabled(true);}
        }
    }
    @Override protected void onResume(){super.onResume();if(state!=null)refreshStatus();}
    @Override protected void onDestroy(){handler.removeCallbacksAndMessages(null);io.shutdownNow();super.onDestroy();}
}
package com.navvora.tvaccess;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.provider.Settings;
import android.text.InputType;
import android.view.Gravity;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Dark Fire TV companion UI for configuring credentials (or using build-injected defaults)
 * and inspecting true AccessibilityService runtime binding status.
 */
public class MainActivity extends Activity {
    private EditText token;
    private EditText chat;
    private EditText pkg;
    private TextView state;
    private TextView diagnostics;

    @Override
    public void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 24, 28, 24);
        root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackgroundColor(0xff10131a);

        TextView title = new TextView(this);
        title.setText("TV Access");
        title.setTextSize(28);
        title.setTextColor(0xffffffff);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("Secure Telegram remote for JioHotstar · Fire OS 7 / Android 9");
        sub.setTextColor(0xffb8c1d1);
        sub.setPadding(0, 8, 0, 14);
        root.addView(sub);

        diagnostics = new TextView(this);
        diagnostics.setTextSize(14);
        diagnostics.setTextColor(0xffdbe4f0);
        diagnostics.setPadding(0, 0, 0, 14);
        root.addView(diagnostics);

        token = field(AppConfig.hasBuildToken()
                ? "Telegram bot token (preconfigured via build; enter to override)"
                : "Telegram bot token");
        token.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        root.addView(token);

        chat = field(AppConfig.hasBuildChatId()
                ? "Telegram chat IDs (comma-separated; preconfigured via build)"
                : "Telegram numeric chat IDs (comma-separated allowlist)");
        root.addView(chat);

        pkg = field("JioHotstar package name");
        root.addView(pkg);

        Button save = button("Save settings & start TV Access");
        root.addView(save);
        save.setOnClickListener(v -> {
            AppConfig.save(this, token.getText().toString(), chat.getText().toString(), pkg.getText().toString());
            if (AppConfig.isConfigured(this)) {
                startForegroundService(new Intent(this, TelegramService.class));
                state.setText("Saved. Telegram listener started.");
            } else {
                state.setText("Saved package, but bot token and chat ID are still missing.");
            }
            refreshDiagnostics();
        });

        Button accessibility = button("Open Accessibility settings");
        root.addView(accessibility);
        accessibility.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));

        Button battery = button("Open app / battery settings");
        root.addView(battery);
        battery.setOnClickListener(v -> startActivity(new Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.parse("package:" + getPackageName()))));

        Button refresh = button("Refresh Accessibility status");
        root.addView(refresh);
        refresh.setOnClickListener(v -> refreshDiagnostics());

        state = new TextView(this);
        state.setText("1. Preconfigured builds start automatically; or enter token & chat ID.\n"
                + "2. Enable TV Access in Accessibility settings.\n"
                + "3. Verify Accessibility status above shows CONNECTED.");
        state.setTextColor(0xffe6eaf0);
        state.setPadding(0, 14, 0, 0);
        root.addView(state);

        setContentView(root);

        if (AppConfig.hasSavedToken(this)) {
            token.setText(AppConfig.prefs(this).getString(AppConfig.KEY_TOKEN, ""));
        }
        if (AppConfig.hasSavedChatId(this)) {
            chat.setText(AppConfig.prefs(this).getString(AppConfig.KEY_CHAT, ""));
        }
        pkg.setText(AppConfig.getHotstarPackage(this));

        if (AppConfig.isConfigured(this) && !TelegramService.isServiceRunning()) {
            startForegroundService(new Intent(this, TelegramService.class));
            state.setText("Preconfigured credentials active. Telegram listener started automatically.");
        }
        refreshDiagnostics();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshDiagnostics();
    }

    private void refreshDiagnostics() {
        boolean connected = HotstarAccessibilityService.isConnected();
        boolean listed = AppConfig.isAccessibilityListedInSettings(this);
        String configSource;
        if (AppConfig.hasSavedToken(this) && AppConfig.hasSavedChatId(this)) {
            configSource = "Saved in app";
        } else if (AppConfig.hasBuildToken() && AppConfig.hasBuildChatId()) {
            configSource = "Preconfigured via build";
        } else if (AppConfig.isConfigured(this)) {
            configSource = "Mixed (build + app)";
        } else {
            configSource = "Not configured";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("Accessibility: ").append(HotstarAccessibilityService.getDiagnosticSummary(this)).append('\n');
        sb.append("Secure Settings listed: ").append(listed ? "Yes" : "No").append('\n');
        sb.append("Telegram listener: ").append(TelegramService.isServiceRunning() ? "Running" : "Stopped").append('\n');
        sb.append("Credentials: ").append(configSource)
                .append(" · Target pkg: ").append(AppConfig.getHotstarPackage(this));
        String err = HotstarAccessibilityService.getLastError();
        if (err != null && !err.isEmpty()) {
            sb.append("\nLast error: ").append(err);
        }
        diagnostics.setText(sb.toString());
        diagnostics.setTextColor(connected ? 0xff7ee787 : (listed ? 0xffffa657 : 0xffff7b72));
    }

    private EditText field(String hint) {
        EditText e = new EditText(this);
        e.setSingleLine(true);
        e.setTextColor(0xffffffff);
        e.setHintTextColor(0xff9aa4b2);
        e.setHint(hint);
        e.setPadding(10, 8, 10, 8);
        return e;
    }

    private Button button(String s) {
        Button b = new Button(this);
        b.setText(s);
        return b;
    }
}

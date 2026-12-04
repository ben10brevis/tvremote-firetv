package com.navvora.tvaccess;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.*;

public class MainActivity extends Activity {
    EditText token, chat, pkg;
    TextView state;
    @Override public void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this); root.setOrientation(1); root.setPadding(28,24,28,24); root.setGravity(Gravity.CENTER_VERTICAL);
        root.setBackgroundColor(0xff10131a);
        TextView title = new TextView(this); title.setText("TV Access"); title.setTextSize(28); title.setTextColor(0xffffffff); root.addView(title);
        TextView sub = new TextView(this); sub.setText("Secure Telegram remote for JioHotstar · Fire OS 7 / Android 9"); sub.setTextColor(0xffb8c1d1); sub.setPadding(0,8,0,18); root.addView(sub);
        token = field("Telegram bot token"); root.addView(token);
        chat = field("Your Telegram numeric chat ID (allowlist)"); root.addView(chat);
        pkg = field("JioHotstar package name"); pkg.setText("in.startv.hotstar"); root.addView(pkg);
        Button save = button("Save settings & start TV Access"); root.addView(save);
        save.setOnClickListener(v -> {
            getSharedPreferences("tvaccess",0).edit().putString("token",token.getText().toString().trim()).putString("chat",chat.getText().toString().trim()).putString("pkg",pkg.getText().toString().trim()).apply();
            startForegroundService(new Intent(this, TelegramService.class));
            state.setText("Saved. Telegram listener started. Now enable Accessibility below.");
        });
        Button accessibility = button("Open Accessibility settings"); root.addView(accessibility); accessibility.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)));
        Button battery = button("Open app / battery settings"); root.addView(battery); battery.setOnClickListener(v -> startActivity(new Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:"+getPackageName()))));
        state = new TextView(this); state.setText("1. Enter bot token and chat ID.\n2. Save & start.\n3. Enable TV Access in Accessibility settings.\n4. Allow background activity / disable battery optimisation if Fire OS offers it."); state.setTextColor(0xffe6eaf0); state.setPadding(0,18,0,0); root.addView(state);
        setContentView(root);
        android.content.SharedPreferences p=getSharedPreferences("tvaccess",0); token.setText(p.getString("token","")); chat.setText(p.getString("chat","")); pkg.setText(p.getString("pkg","in.startv.hotstar"));
    }
    EditText field(String hint){ EditText e=new EditText(this); e.setSingleLine(true); e.setTextColor(0xffffffff); e.setHintTextColor(0xff9aa4b2); e.setHint(hint); e.setPadding(10,8,10,8); return e; }
    Button button(String s){ Button b=new Button(this); b.setText(s); return b; }
}

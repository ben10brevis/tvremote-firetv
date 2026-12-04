package com.navvora.tvaccess;

import android.accessibilityservice.AccessibilityService;
import android.content.*;
import android.os.*;
import android.view.accessibility.*;
import android.content.pm.PackageManager;
import java.util.*;

public class HotstarAccessibilityService extends AccessibilityService {
 private Handler h; private String title="Intiki Deepam Illalu"; private int phase=0; private BroadcastReceiver receiver;
 @Override public void onServiceConnected(){ super.onServiceConnected(); h=new Handler(Looper.getMainLooper()); receiver=new BroadcastReceiver(){@Override public void onReceive(Context c,Intent i){String a=i.getStringExtra("action");String arg=i.getStringExtra("arg");if("SERIAL".equals(a))startSerial(arg);else if("HOME".equals(a))performGlobalAction(GLOBAL_ACTION_HOME);else if("PAUSE".equals(a))clickAny(new String[]{"Pause","pause"});else if("RESUME".equals(a))clickAny(new String[]{"Resume","Play","Continue watching"});else if("STOP".equals(a)){clickAny(new String[]{"Stop","Close"});}}}; registerReceiver(receiver,new IntentFilter("com.navvora.tvaccess.COMMAND")); }
 private void startSerial(String t){title=(t==null||t.trim().isEmpty())?"Intiki Deepam Illalu":t.trim();phase=0;String pkg=getSharedPreferences("tvaccess",0).getString("pkg","in.startv.hotstar");try{getPackageManager().getPackageInfo(pkg,0);Intent launch=getPackageManager().getLaunchIntentForPackage(pkg);if(launch==null)return;launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);startActivity(launch);h.postDelayed(()->{phase=1;clickExact("J");h.postDelayed(()->{phase=2;if(!clickAny(new String[]{"Search","search"}))h.postDelayed(()->clickAny(new String[]{"Search","search"}),2500);h.postDelayed(this::enterSearch,3000);},3500);},9000);}catch(PackageManager.NameNotFoundException e){}}
 private void enterSearch(){AccessibilityNodeInfo root=getRootInActiveWindow();if(root==null)return;AccessibilityNodeInfo edit=findEdit(root);if(edit!=null){edit.performAction(AccessibilityNodeInfo.ACTION_FOCUS);Bundle b=new Bundle();b.putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE,title);edit.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT,b);h.postDelayed(()->clickAny(new String[]{title}),4500);}else{clickAny(new String[]{"Search","search"});h.postDelayed(this::enterSearch,1800);}}
 private AccessibilityNodeInfo findEdit(AccessibilityNodeInfo n){if(n==null)return null;if(n.isEditable())return n;for(int i=0;i<n.getChildCount();i++){AccessibilityNodeInfo r=findEdit(n.getChild(i));if(r!=null)return r;}return null;}
 private boolean clickExact(String text){AccessibilityNodeInfo root=getRootInActiveWindow();if(root==null)return false;return clickNode(root,text,true);}
 private boolean clickAny(String[] texts){AccessibilityNodeInfo root=getRootInActiveWindow();if(root==null)return false;for(String t:texts)if(clickNode(root,t,false))return true;return false;}
 private boolean clickNode(AccessibilityNodeInfo n,String text,boolean exact){if(n==null)return false;CharSequence cs=n.getText();CharSequence ds=n.getContentDescription();String s=cs==null?"":cs.toString();String d=ds==null?"":ds.toString();boolean match=exact?(s.equalsIgnoreCase(text)||d.equalsIgnoreCase(text)):(s.toLowerCase().contains(text.toLowerCase())||d.toLowerCase().contains(text.toLowerCase()));if(match){AccessibilityNodeInfo p=n;while(p!=null){if(p.isClickable()&&p.performAction(AccessibilityNodeInfo.ACTION_CLICK))return true;p=p.getParent();}}for(int i=0;i<n.getChildCount();i++)if(clickNode(n.getChild(i),text,exact))return true;return false;}
 @Override public void onAccessibilityEvent(AccessibilityEvent e){if(phase<2||e==null)return;String cls=String.valueOf(e.getClassName());if(phase==2){if(clickAny(new String[]{title})){phase=3;h.postDelayed(()->{if(!clickAny(new String[]{"Continue watching","Resume","Play","Watch now"}))clickAny(new String[]{"Play"});phase=4;},5000);}}else if(phase==3){if(clickAny(new String[]{"Continue watching","Resume","Watch now"}))phase=4;}}
 @Override public void onInterrupt(){}
 @Override public void onDestroy(){if(receiver!=null)try{unregisterReceiver(receiver);}catch(Exception ignored){}super.onDestroy();}
}

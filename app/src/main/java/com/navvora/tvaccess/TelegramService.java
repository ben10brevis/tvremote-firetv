package com.navvora.tvaccess;

import android.app.*; import android.content.*; import android.os.*; import org.json.*; import java.io.*; import java.net.*;

public class TelegramService extends Service {
 private volatile boolean running=false; private Thread worker; private long offset=0;
 @Override public void onCreate(){super.onCreate(); startForeground(41, notification());}
 @Override public int onStartCommand(Intent i,int f,int id){ if(!running){running=true; worker=new Thread(this::poll,"tvaccess-telegram"); worker.start();} return START_STICKY; }
 private Notification notification(){ NotificationManager nm=(NotificationManager)getSystemService(NOTIFICATION_SERVICE); if(Build.VERSION.SDK_INT>=26)nm.createNotificationChannel(new NotificationChannel("tvaccess","TV Access",NotificationManager.IMPORTANCE_LOW)); Notification.Builder b=Build.VERSION.SDK_INT>=26?new Notification.Builder(this,"tvaccess"):new Notification.Builder(this); return b.setContentTitle("TV Access is running").setContentText("Waiting for your secure Telegram commands").setSmallIcon(android.R.drawable.ic_media_play).build(); }
 private void poll(){ while(running){ try{
   android.content.SharedPreferences p=getSharedPreferences("tvaccess",0); String token=p.getString("token",""); String allowed=p.getString("chat","");
   if(token.isEmpty()||allowed.isEmpty()){Thread.sleep(5000);continue;}
   JSONObject root=request("getUpdates?timeout=25&offset="+offset,token); JSONArray arr=root.optJSONArray("result"); if(arr==null)continue;
   for(int n=0;n<arr.length();n++){JSONObject u=arr.getJSONObject(n); offset=u.optLong("update_id")+1; JSONObject msg=u.optJSONObject("message"); if(msg==null)continue; JSONObject from=msg.optJSONObject("chat"); if(from==null||!allowed.equals(from.optString("id")))continue; String text=msg.optString("text","").trim(); handle(token,from.optString("id"),text); }
  }catch(Exception e){try{Thread.sleep(4000);}catch(Exception ignored){}} } }
 private void handle(String token,String chat,String cmd){ String lower=cmd.toLowerCase(); String action=""; String arg="";
  if(lower.equals("/start")||lower.equals("/help")){send(token,chat,"📺 TV Access ready\n/serial — resume Intiki Deepam Illalu\n/serial <name> — play another serial\n/pause · /resume · /stop · /home · /status");return;}
  if(lower.startsWith("/serial")){action="SERIAL";arg=cmd.length()>7?cmd.substring(7).trim():"Intiki Deepam Illalu";}
  else if(lower.equals("/pause"))action="PAUSE"; else if(lower.equals("/resume"))action="RESUME"; else if(lower.equals("/stop"))action="STOP"; else if(lower.equals("/home"))action="HOME"; else if(lower.equals("/status")){send(token,chat,"TV Access is online. Accessibility service must be enabled for screen control. Playback state is not yet verified.");return;} else {send(token,chat,"Unknown command. Send /help.");return;}
  Intent in=new Intent("com.navvora.tvaccess.COMMAND"); in.setPackage(getPackageName()); in.putExtra("action",action); in.putExtra("arg",arg); sendBroadcast(in); send(token,chat,"Command received: "+action+(arg.isEmpty()?"":" — "+arg)+". I'll report if navigation cannot continue.");
 }
 private JSONObject request(String path,String token)throws Exception{ URL u=new URL("https://api.telegram.org/bot"+token+"/"+path); HttpURLConnection c=(HttpURLConnection)u.openConnection(); c.setConnectTimeout(15000);c.setReadTimeout(35000); try(InputStream in=c.getInputStream()){return new JSONObject(new String(read(in),"UTF-8"));} finally{c.disconnect();} }
 private void send(String token,String chat,String message){try{String data="chat_id="+URLEncoder.encode(chat,"UTF-8")+"&text="+URLEncoder.encode(message,"UTF-8"); URL u=new URL("https://api.telegram.org/bot"+token+"/sendMessage"); HttpURLConnection c=(HttpURLConnection)u.openConnection();c.setRequestMethod("POST");c.setDoOutput(true);c.setConnectTimeout(10000);c.setReadTimeout(10000);c.setRequestProperty("Content-Type","application/x-www-form-urlencoded");try(OutputStream o=c.getOutputStream()){o.write(data.getBytes("UTF-8"));} c.getInputStream().close();c.disconnect();}catch(Exception ignored){}}
 private byte[] read(InputStream in)throws Exception{ByteArrayOutputStream b=new ByteArrayOutputStream();byte[] x=new byte[4096];int n;while((n=in.read(x))!=-1)b.write(x,0,n);return b.toByteArray();}
 @Override public void onDestroy(){running=false;if(worker!=null)worker.interrupt();super.onDestroy();}
 @Override public IBinder onBind(Intent i){return null;}
}

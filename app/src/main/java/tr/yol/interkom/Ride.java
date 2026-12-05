package tr.yol.interkom;

import android.app.*;
import android.content.*;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.media.*;
import android.media.audiofx.*;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.telecom.TelecomManager;
import android.telephony.TelephonyManager;
import android.view.*;
import android.widget.TextView;
import java.util.*;
import java.util.concurrent.*;
import okhttp3.*;
import okio.ByteString;
import org.json.*;

public class Ride extends Service {
    static volatile String status="",speaker="";
    static volatile String[] names={};
    static volatile boolean running,visible,muted;
    static Ride current;
    static boolean ptt;
    static String notice="";
    final ArrayDeque<String> notices=new ArrayDeque<>();
    long noticeUntil;
    final String visit=UUID.randomUUID().toString();
    String holder="";
    boolean listening, wasLost;
    AudioFocusRequest musicFocus;
    volatile long lastRemoteAudio, lastLocalVoice;
    SoundPool cues;
    int cueId;
    boolean cueReady;
    String indicatedSpeaker="";
    void softBeep(){
        if(!paused && cueReady && roomVolume>0){
            float gain=0.45f*roomVolume/100f;
            cues.play(cueId,gain,gain,1,0,1f);
        }
    }
    void toggleMic(){
        muted=!muted;
        lastLocalVoice=0;
        update();
    }
    static boolean audible(byte[] pcm){
        long energy=0;
        for(int i=0;i<pcm.length;i+=2){
            int sample=(short)((pcm[i]&255)|(pcm[i+1]<<8));
            energy+=(long)sample*sample;
        }
        return energy>(long)(pcm.length/2)*450*450;
    }
    volatile int roomVolume=100;
    boolean focusBlocked;
    void setRoomVolume(int percent){
        roomVolume=Math.max(0, Math.min(100, percent));
        getSharedPreferences("ptt",0).edit().putInt("roomVolume",roomVolume).apply();
    }
    boolean takeFocus(){
        if(musicFocus!=null)return true;
        if(focusBlocked)return false;
        AudioFocusRequest request=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT)
            .setAudioAttributes(new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build())
            .setOnAudioFocusChangeListener(change->{
                if(change<0 && musicFocus!=null){
                    holder="";focusBlocked=true;dropFocus();update();
                }
            },main).build();
        if(audio.requestAudioFocus(request)!=AudioManager.AUDIOFOCUS_REQUEST_GRANTED){focusBlocked=true;return false;}
        musicFocus=request;return true;
    }
    void dropFocus(){
        if(musicFocus!=null){audio.abandonAudioFocusRequest(musicFocus);musicFocus=null;}
    }
    void syncFocus(){
        long last=lastRemoteAudio;
        boolean remote=last!=0 && SystemClock.elapsedRealtime()-last<750 && roomVolume>0;
        boolean local=!ptt && !muted && lastLocalVoice!=0 && SystemClock.elapsedRealtime()-lastLocalVoice<750;
        if(running && connected && !paused && (!holder.isEmpty() || remote || local)){
            takeFocus();
        }else{dropFocus();focusBlocked=false;}
    }
    FloatingTalk floating;
    static final int RATE=24000, FRAME=960;
    static final String URL="wss://yolinterkom.onrender.com/v2/ride?name=";
    final Handler main=new Handler(Looper.getMainLooper());
    final OkHttpClient client=new OkHttpClient.Builder().pingInterval(12,TimeUnit.SECONDS).readTimeout(110,TimeUnit.SECONDS).build();
    final ExecutorService sound=Executors.newSingleThreadExecutor();
    final ArrayBlockingQueue<byte[]> incoming=new ArrayBlockingQueue<>(6);
    final Map<String,String> roster=new LinkedHashMap<>();
    AudioManager audio; TelecomManager calls; WindowManager windows; PowerManager.WakeLock wake;
    volatile WebSocket socket; TextView bubble;
    volatile int generation;
    volatile boolean streaming;
    boolean connected,cellCall,paused,registered;
    String nickname,speakerId="",self="",end="Odadan ayrıldın.";
    int backoff=1;
    public IBinder onBind(Intent i){return null;}
    final BroadcastReceiver phone=new BroadcastReceiver(){public void onReceive(Context c,Intent i){
        String value=i.getStringExtra(TelephonyManager.EXTRA_STATE);
        if(value!=null){cellCall=!TelephonyManager.EXTRA_STATE_IDLE.equals(value);update();}
    }};
    final AudioDeviceCallback devices=new AudioDeviceCallback(){
        public void onAudioDevicesAdded(AudioDeviceInfo[] d){if(streaming)route();}
        public void onAudioDevicesRemoved(AudioDeviceInfo[] d){if(streaming)route();}
    };
    public int onStartCommand(Intent i,int flags,int id){
        if(i==null || "leave".equals(i.getAction())){stopSelf();return START_NOT_STICKY;}
        if(running)return START_NOT_STICKY;
        nickname=i.getStringExtra("name"); if(nickname==null){stopSelf();return START_NOT_STICKY;}
        current=this;running=true;muted=false;ptt=getSharedPreferences("ptt",0).getBoolean("enabled",false);
        roomVolume=getSharedPreferences("ptt",0).getInt("roomVolume",100);cues=new SoundPool.Builder().setMaxStreams(1).setAudioAttributes(new AudioAttributes.Builder()
            .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION).setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build();
        cues.setOnLoadCompleteListener((pool,sampleId,result)->cueReady=result==0);
        cueId=cues.load(this,R.raw.soft_notice,1);
        floating=new FloatingTalk(this);notice="";status="Odaya bağlanılıyor…";
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ride","Sürüş odası",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
        PendingIntent leave=PendingIntent.getService(this,1,new Intent(this,Ride.class).setAction("leave"),PendingIntent.FLAG_IMMUTABLE);
        startForeground(1,new Notification.Builder(this,"ride").setSmallIcon(android.R.drawable.ic_btn_speak_now)
          .setContentTitle("YolInterkom").setContentText("Sürüş odası etkin").setContentIntent(open)
          .addAction(android.R.drawable.ic_menu_close_clear_cancel,"Odadan çık",leave).setOngoing(true).build());
        audio=getSystemService(AudioManager.class);calls=getSystemService(TelecomManager.class);windows=getSystemService(WindowManager.class);
        wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"YolInterkom:ride");
        wake.acquire(); audio.registerAudioDeviceCallback(devices,main);
        registerReceiver(phone,new IntentFilter(TelephonyManager.ACTION_PHONE_STATE_CHANGED));registered=true;
        connect();main.post(tick);return START_NOT_STICKY;
    }
    void connect(){
        if(!running)return;
        socket=client.newWebSocket(new Request.Builder().url(URL+Uri.encode(nickname)).header("X-Ride-Session",visit).build(),new WebSocketListener(){
            public void onMessage(WebSocket ws,String body){main.post(()->{
                if(socket!=ws)return;
                try{
                    JSONObject j=new JSONObject(body);
                    if(j.has("presence")){
                        String n=j.getString("name");
                        switch(j.getString("presence")){
                            case "join":notices.add(n+" bağlandı");break;
                            case "leave":notices.add(n+" ayrıldı");break;
                            case "lost":notices.add(n+" bağlantısı kesildi");break;
                            case "back":notices.add(n+" yeniden bağlandı");break;
                        }
                    }
                    if(j.has("self"))self=j.getString("self");
                    if(j.has("members")){
                        JSONArray a=j.getJSONArray("members");roster.clear();
                        for(int i=0;i<a.length();i++){JSONObject r=a.getJSONObject(i);roster.put(r.getString("id"),r.getString("name"));}
                        if(!connected && wasLost){notices.add(nickname+" yeniden bağlandı");wasLost=false;}
                        names=roster.values().toArray(new String[0]);connected=true;backoff=1;
                    }
                    if(j.has("speaker"))speakerId=j.getString("speaker");
                    speaker=roster.containsKey(speakerId)?roster.get(speakerId):"";update();
                }catch(JSONException e){end="Oda yanıtı okunamadı.";stopSelf();}
            });}
            public void onMessage(WebSocket ws,ByteString b){
                if(socket==ws && streaming && b.size()==FRAME){long now=SystemClock.elapsedRealtime();
                    long previous=lastRemoteAudio;lastRemoteAudio=now;
                    if(previous==0 || now-previous>=750)main.post(()->{if(socket==ws)syncFocus();});
                    byte[] f=b.toByteArray();if(!incoming.offer(f)){incoming.poll();incoming.offer(f);}}
            }
            public void onClosing(WebSocket ws,int code,String reason){ws.close(code,null);main.post(()->lost(ws,code,reason));}
            public void onFailure(WebSocket ws,Throwable e,Response r){main.post(()->lost(ws,0,""));}
        });
    }
    void lost(WebSocket ws,int code,String reason){
        if(!running||socket!=ws)return;
        if(connected){notices.add(nickname+" bağlantısı kesildi");wasLost=true;}
        socket=null;connected=false;lastRemoteAudio=0;dropFocus();cancelHold();halt();names=new String[0];roster.clear();speaker="";speakerId="";
        if(code==1008){end="Room full".equals(reason)?"Oda dolu (15/15).":"Kullanıcı adı kabul edilmedi.";stopSelf();return;}
        status="Bağlantı kesildi. Tekrar bağlanılıyor…";main.postDelayed(this::connect,backoff*1000L);backoff=Math.min(backoff*2,16);
    }
    final Runnable tick=new Runnable(){public void run(){if(running){update();main.postDelayed(this,180);}}};
    void update(){
        if(!running)return;
        paused=cellCall || (calls!=null && calls.isInCall()) || audio.getMode()==AudioManager.MODE_IN_CALL;
        if(connected){
            if(paused){cancelHold();halt();status="Telefon görüşmesi • interkom sessizde";}
            else {
                boolean listenOnly=ptt && holder.isEmpty();
                if(!streaming || listening!=listenOnly){
                    halt();listening=listenOnly;streaming=true;
                    if(!listenOnly){audio.setMode(AudioManager.MODE_IN_COMMUNICATION);route();}
                    int token=++generation;WebSocket ws=socket;
                    sound.execute(()->stream(ws,token,listenOnly));
                }
                status=listenOnly?"Dinliyorsun":ptt?"Bas-konuş etkin":"Sürekli konuşma etkin";
            }
        }
        syncFocus();
        long now=SystemClock.elapsedRealtime();
        boolean notify=false;
        if(now>=noticeUntil){
            notice=notices.isEmpty()?"":notices.remove();
            noticeUntil=notice.isEmpty()?0:now+4000;
            notify=!notice.isEmpty();
        }
        if(!speakerId.equals(indicatedSpeaker)){
            indicatedSpeaker=speakerId;
            notify|=!speaker.isEmpty() && !speakerId.equals(self);
        }
        if(notify)softBeep();
        showBubble(!notice.isEmpty()?notice:!visible && connected && !paused && !speakerId.equals(self)?speaker:"");
        floating.show(connected && !paused && !visible);
    }
    void setMode(boolean value){
        if(ptt==value)return;
        cancelHold();ptt=value;muted=false;
        getSharedPreferences("ptt",0).edit().putBoolean("enabled",value).apply();update();
    }
    boolean touch(MotionEvent e,String source){
        switch(e.getActionMasked()){
            case MotionEvent.ACTION_DOWN:
                if(!ptt || !connected || paused || !holder.isEmpty())return true;
                if(takeFocus()){holder=source;update();}
                break;
            case MotionEvent.ACTION_CANCEL:case MotionEvent.ACTION_UP:case MotionEvent.ACTION_POINTER_UP:release(source);break;
        }
        return true;
    }
    void release(String source){if(holder.equals(source)){cancelHold();if(running)update();}}
    void cancelHold(){
        holder="";
    }
    void route(){
        try{
            AudioDeviceInfo best=null;
            for(AudioDeviceInfo d:audio.getAvailableCommunicationDevices()){
                int t=d.getType();
                if(t==AudioDeviceInfo.TYPE_BLUETOOTH_SCO||t==AudioDeviceInfo.TYPE_BLE_HEADSET||
                   t==AudioDeviceInfo.TYPE_WIRED_HEADSET||t==AudioDeviceInfo.TYPE_USB_HEADSET){best=d;break;}
                if(t==AudioDeviceInfo.TYPE_BUILTIN_SPEAKER)best=d;
            }
            if(best!=null)audio.setCommunicationDevice(best);
        }catch(SecurityException ignored){}
    }
    void halt(){
        if(streaming){lastLocalVoice=0;streaming=false;generation++;incoming.clear();audio.clearCommunicationDevice();audio.setMode(AudioManager.MODE_NORMAL);}
    }
    void showBubble(String text){
        if(text.isEmpty()||!Settings.canDrawOverlays(this)){
            if(bubble!=null){windows.removeViewImmediate(bubble);bubble=null;}return;
        }
        if(bubble==null){
            TextView t=new TextView(this);t.setTextSize(17);t.setTextColor(0xffffb21a);
            float d=getResources().getDisplayMetrics().density;
            t.setPadding((int)(14*d),(int)(7*d),(int)(14*d),(int)(7*d));
            GradientDrawable bg=new GradientDrawable();bg.setColor(0xf21b1c20);bg.setCornerRadius(28*d);t.setBackground(bg);
            WindowManager.LayoutParams p=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,PixelFormat.TRANSLUCENT);
            p.gravity=Gravity.TOP|Gravity.RIGHT;p.y=(int)(112*d);p.x=(int)(8*d);
            try{windows.addView(t,p);bubble=t;}catch(RuntimeException e){return;}
        }
        bubble.setText("◖  "+text);
    }
    void stream(WebSocket ws,int token,boolean listenOnly){
        AudioRecord mic=null;AudioTrack out=null;NoiseSuppressor ns=null;AcousticEchoCanceler echo=null;
        try{
            if(generation!=token)return;
            int input=AudioFormat.CHANNEL_IN_MONO,output=AudioFormat.CHANNEL_OUT_MONO,pcm=AudioFormat.ENCODING_PCM_16BIT;
            if(!listenOnly)mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,input,pcm,Math.max(FRAME*4,AudioRecord.getMinBufferSize(RATE,input,pcm)));
            out=new AudioTrack.Builder().setAudioAttributes(new AudioAttributes.Builder().setUsage(listenOnly?AudioAttributes.USAGE_MEDIA:AudioAttributes.USAGE_VOICE_COMMUNICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build()).setAudioFormat(new AudioFormat.Builder().setEncoding(pcm)
                .setSampleRate(RATE).setChannelMask(output).build()).setBufferSizeInBytes(Math.max(FRAME*4,AudioTrack.getMinBufferSize(RATE,output,pcm))).build();
            int appliedVolume=roomVolume;out.setVolume(appliedVolume/100f);
            if(listenOnly){
                out.play();
                while(generation==token){
                int desired=roomVolume;if(appliedVolume!=desired){out.setVolume(desired/100f);appliedVolume=desired;}
                    byte[] remote=incoming.poll(30,TimeUnit.MILLISECONDS);
                    if(remote!=null && generation==token)out.write(remote,0,FRAME,AudioTrack.WRITE_BLOCKING);
                }
                return;
            }
            if(NoiseSuppressor.isAvailable()){ns=NoiseSuppressor.create(mic.getAudioSessionId());if(ns!=null)ns.setEnabled(true);}
            if(AcousticEchoCanceler.isAvailable()){echo=AcousticEchoCanceler.create(mic.getAudioSessionId());if(echo!=null)echo.setEnabled(true);}
            mic.startRecording();out.play();
            if(ptt && generation==token){
                AudioDeviceInfo expected=audio.getCommunicationDevice();
                for(int i=0;expected!=null && expected.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO && generation==token && i<60;i++){
                    AudioDeviceInfo inputDevice=mic.getRoutedDevice();
                    if(inputDevice!=null && inputDevice.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO)break;
                    Thread.sleep(20);
                }
                if(generation!=token)return;
                byte[] beep=new byte[FRAME*3];
                for(int i=0;i<beep.length/2;i++){short sample=(short)(2500*Math.sin(i*2*Math.PI*820/RATE));beep[2*i]=(byte)sample;beep[2*i+1]=(byte)(sample>>8);}
                out.write(beep,0,beep.length,AudioTrack.WRITE_BLOCKING);
            }
            byte[] local=new byte[FRAME];
            while(generation==token){
                int desired=roomVolume;if(appliedVolume!=desired){out.setVolume(desired/100f);appliedVolume=desired;}
                int pos=0;
                while(pos<FRAME && generation==token){int n=mic.read(local,pos,FRAME-pos);if(n<=0)throw new IllegalStateException();pos+=n;}
                if(generation!=token)break;
                AudioRecordingConfiguration config=mic.getActiveRecordingConfiguration();
                if(config!=null && config.isClientSilenced()){incoming.clear();continue;}
                if(!muted && !ptt && audible(local)){
                    long now=SystemClock.elapsedRealtime(), old=lastLocalVoice;
                    lastLocalVoice=now;
                    if(old==0 || now-old>=750)main.post(()->{if(generation==token)syncFocus();});
                }
                if(!muted && ws.queueSize()<FRAME*8)ws.send(ByteString.of(local));
                byte[] remote=incoming.poll();if(remote!=null)out.write(remote,0,FRAME,AudioTrack.WRITE_NON_BLOCKING);
            }
        }catch(Exception e){main.post(()->{if(generation==token && running){update();if(generation==token){end="Ses aygıtı açılamadı. Tekrar katıl.";stopSelf();}}});}
        finally{if(ns!=null)ns.release();if(echo!=null)echo.release();if(mic!=null)mic.release();if(out!=null)out.release();}
    }
    public void onDestroy(){
        running=false;lastRemoteAudio=0;dropFocus();current=null;connected=false;cancelHold();if(floating!=null)floating.show(false);notice="";halt();main.removeCallbacksAndMessages(null);
        if(registered){unregisterReceiver(phone);audio.unregisterAudioDeviceCallback(devices);}
        showBubble("");if(socket!=null){WebSocket ws=socket;socket=null;
            if(!ws.send("leave"))ws.cancel();
            else new Handler(Looper.getMainLooper()).postDelayed(ws::cancel,5000);}
        if(cues!=null){cueReady=false;cues.release();}
        sound.shutdown();client.dispatcher().executorService().shutdown();if(wake!=null && wake.isHeld())wake.release();
        names=new String[0];speaker="";status=end;super.onDestroy();
    }
}

package tr.yol.interkom;

import android.app.*;
import android.content.*;
import android.media.*;
import android.media.audiofx.NoiseSuppressor;
import android.os.*;
import java.util.concurrent.*;
import okhttp3.*;
import okio.ByteString;

public class Ride extends Service {
    static volatile String status = "Kaskı telefona bağla, ardından odaya katıl.";
    static volatile boolean running;
    static final int RATE=16000, FRAME=640;
    final Handler main = new Handler(Looper.getMainLooper());
    final ArrayBlockingQueue<byte[]> incoming = new ArrayBlockingQueue<>(5);
    final OkHttpClient client = new OkHttpClient.Builder().pingInterval(8,TimeUnit.SECONDS).build();
    volatile boolean live;
    volatile long lastVoice;
    AudioManager audio;
    AudioFocusRequest focus;
    WebSocket socket;
    PowerManager.WakeLock wake;
    boolean ducked, destroyed;
    String endStatus = "Odadan ayrıldın.";
    public IBinder onBind(Intent intent){return null;}
    final Runnable mixFocus = new Runnable(){
        public void run(){
            if(!live) return;
            boolean speech = SystemClock.elapsedRealtime()-lastVoice < 750;
            if(speech && !ducked) ducked = audio.requestAudioFocus(focus)==AudioManager.AUDIOFOCUS_REQUEST_GRANTED;
            if(!speech && ducked){audio.abandonAudioFocusRequest(focus); ducked=false;}
            main.postDelayed(this,100);
        }
    };
    void finishWith(String message){
        main.post(() -> {if(running && !destroyed){endStatus=message; stopSelf();}});
    }
    public int onStartCommand(Intent intent,int flags,int id){
        if(running || intent==null) return START_NOT_STICKY;
        running=true; status="Kaska ve odaya bağlanılıyor…";
        NotificationManager nm=getSystemService(NotificationManager.class);
        nm.createNotificationChannel(new NotificationChannel("ride","Etkin sürüş",NotificationManager.IMPORTANCE_LOW));
        PendingIntent open=PendingIntent.getActivity(this,0,new Intent(this,Main.class),PendingIntent.FLAG_IMMUTABLE);
        startForeground(1,new Notification.Builder(this,"ride").setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Yol İnterkom").setContentText("Ses odası açık").setContentIntent(open).setOngoing(true).build());
        audio=getSystemService(AudioManager.class);
        try {
            audio.setMode(AudioManager.MODE_IN_COMMUNICATION);
            AudioDeviceInfo helmet=null;
            for(AudioDeviceInfo d:audio.getAvailableCommunicationDevices())
                if(isHelmet(d)){helmet=d;break;}
            if(helmet==null || !audio.setCommunicationDevice(helmet)) throw new IllegalStateException();
            focus=new AudioFocusRequest.Builder(AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
                .setAudioAttributes(attrs()).setOnAudioFocusChangeListener(change -> {
                    if(change==AudioManager.AUDIOFOCUS_LOSS || change==AudioManager.AUDIOFOCUS_LOSS_TRANSIENT)
                        finishWith("Ses başka bir uygulamaya geçti. Tekrar katılabilirsin.");
                }).build();
            wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"YolInterkom:ride");
            wake.acquire();
            socket=client.newWebSocket(new Request.Builder().url(intent.getStringExtra("host"))
                .header("Authorization","Bearer "+intent.getStringExtra("key")).build(),new WebSocketListener(){
                public void onOpen(WebSocket ws,Response r){main.post(() -> {
                    if(!running || socket!=ws) return;
                    live=true;
                    new Thread(() -> stream(ws),"kask-sesi").start();
                    main.post(mixFocus);
                });}
                public void onMessage(WebSocket ws,ByteString bytes){
                    if(live && bytes.size()==FRAME){
                        byte[] b=bytes.toByteArray();
                        if(!incoming.offer(b)){incoming.poll(); incoming.offer(b);}
                    }
                }
                public void onMessage(WebSocket ws,String count){
                    if(count.matches("[1-3]")) status="Odadaki sürücü sayısı: "+count;
                }
                public void onClosing(WebSocket ws,int code,String reason){ws.close(code,null); finishWith("Oda kapandı. Tekrar katıl.");}
                public void onFailure(WebSocket ws,Throwable t,Response r){finishWith("Bağlantı kurulamadı veya kesildi. Sunucuyu, interneti ve oda anahtarını kontrol et.");}
            });
        }catch(Exception e){finishWith("Kaskı arama sesi için bağla ve tekrar katıl.");}
        return START_NOT_STICKY;
    }
    static AudioAttributes attrs(){return new AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
        .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build();}
    static boolean isHelmet(AudioDeviceInfo d){return d!=null && (d.getType()==AudioDeviceInfo.TYPE_BLUETOOTH_SCO || d.getType()==AudioDeviceInfo.TYPE_BLE_HEADSET);}
    void detect(byte[] frame){
        long energy=0;
        for(int i=0;i<FRAME;i+=2){
            int value=(short)((frame[i]&255)|(frame[i+1]<<8));
            energy+=(long)value*value;
        }
        if(energy > (long)(FRAME/2)*650*650) lastVoice=SystemClock.elapsedRealtime();
    }
    void stream(WebSocket ws){
        AudioRecord mic=null; AudioTrack out=null; NoiseSuppressor suppressor=null;
        try {
            for(int i=0;live && i<40 && !isHelmet(audio.getCommunicationDevice());i++) Thread.sleep(100);
            if(!live) return;
            if(!isHelmet(audio.getCommunicationDevice())) throw new IllegalStateException();
            int input=AudioFormat.CHANNEL_IN_MONO, output=AudioFormat.CHANNEL_OUT_MONO, pcm=AudioFormat.ENCODING_PCM_16BIT;
            mic=new AudioRecord(MediaRecorder.AudioSource.VOICE_COMMUNICATION,RATE,input,pcm,
                Math.max(FRAME*4,AudioRecord.getMinBufferSize(RATE,input,pcm)));
            out=new AudioTrack.Builder().setAudioAttributes(attrs()).setAudioFormat(new AudioFormat.Builder()
                .setEncoding(pcm).setSampleRate(RATE).setChannelMask(output).build())
                .setBufferSizeInBytes(Math.max(FRAME*4,AudioTrack.getMinBufferSize(RATE,output,pcm))).build();
            if(NoiseSuppressor.isAvailable()){
                suppressor=NoiseSuppressor.create(mic.getAudioSessionId());
                if(suppressor!=null) suppressor.setEnabled(true);
            }
            mic.startRecording(); out.play();
            byte[] local=new byte[FRAME];
            while(live){
                if(!isHelmet(audio.getCommunicationDevice())) throw new IllegalStateException();
                int offset=0;
                while(live && offset<FRAME){
                    int size=mic.read(local,offset,FRAME-offset);
                    if(size<=0) throw new IllegalStateException();
                    offset+=size;
                }
                if(!live) break;
                detect(local);
                if(ws.queueSize()>FRAME*25 || !ws.send(ByteString.of(local))) throw new IllegalStateException();
                byte[] remote=incoming.poll();
                if(remote!=null){detect(remote);out.write(remote,0,FRAME,AudioTrack.WRITE_NON_BLOCKING);}
            }
        }catch(Exception e){finishWith("Kask veya ses bağlantısı kesildi. Bağlantıyı kontrol edip tekrar katıl.");}
        finally{
            if(suppressor!=null) suppressor.release();
            if(mic!=null) mic.release();
            if(out!=null) out.release();
        }
    }
    public void onDestroy(){
        destroyed=true; running=false; live=false; main.removeCallbacksAndMessages(null);
        if(socket!=null) socket.cancel();
        if(audio!=null){
            if(ducked) audio.abandonAudioFocusRequest(focus);
            audio.clearCommunicationDevice(); audio.setMode(AudioManager.MODE_NORMAL);
        }
        if(wake!=null && wake.isHeld()) wake.release();
        client.dispatcher().executorService().shutdown();
        status=endStatus; super.onDestroy();
    }
}

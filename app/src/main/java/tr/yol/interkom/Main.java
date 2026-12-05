package tr.yol.interkom;

import android.Manifest;
import android.app.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.*;
import android.provider.Settings;
import android.text.InputFilter;
import android.view.*;
import android.widget.*;
import java.util.ArrayList;

public class Main extends Activity {
    static final int BG=0xff101214, GOLD=0xffffb21a, WHITE=0xfff8f8f8;
    final Handler timer=new Handler(Looper.getMainLooper());
    LinearLayout page, entry, room, people;
    EditText name;
    TextView state, count;
    ImageButton mic,hold; Button mode,overlay; TextView pop;
    String lastRoster;
    int dp(int value){return Math.round(getResources().getDisplayMetrics().density*value);}
    GradientDrawable fill(int color){
        GradientDrawable bg=new GradientDrawable(); bg.setColor(color); bg.setCornerRadius(dp(14)); return bg;
    }
    LinearLayout column(){LinearLayout l=new LinearLayout(this); l.setOrientation(1); return l;}
    TextView label(LinearLayout parent,String text,int size){
        TextView v=new TextView(this); v.setTextColor(WHITE); v.setTextSize(size); v.setText(text);
        v.setPadding(0,dp(8),0,dp(8)); parent.addView(v); return v;
    }
    Button button(LinearLayout parent,String title,boolean accent){
        Button b=new Button(this); b.setText(title); b.setAllCaps(false); b.setTextSize(20);
        b.setTextColor(accent?BG:WHITE); b.setBackground(fill(accent?GOLD:0xff313439));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(-1,dp(60)); lp.topMargin=dp(12);
        parent.addView(b,lp); return b;
    }
    public void onCreate(Bundle saved){
        super.onCreate(saved);
        getWindow().setStatusBarColor(BG); getWindow().setNavigationBarColor(BG);
        ScrollView scroll=new ScrollView(this); scroll.setFillViewport(true); scroll.setBackgroundColor(BG);
        scroll.setOnApplyWindowInsetsListener((v,i)->{android.graphics.Insets b=i.getInsets(WindowInsets.Type.systemBars());
            v.setPadding(b.left,b.top,b.right,b.bottom);return i;});
        setContentView(scroll); page=column(); scroll.addView(page); page.setGravity(Gravity.CENTER_VERTICAL);
        page.setPadding(dp(24),dp(20),dp(24),dp(20)); page.setFocusableInTouchMode(true);
        LinearLayout brand=new LinearLayout(this); brand.setGravity(Gravity.CENTER_VERTICAL); page.addView(brand);
        ImageView icon=new ImageView(this); icon.setImageResource(getApplicationInfo().icon); brand.addView(icon,dp(66),dp(66));
        label(brand," YolInterkom",31).setTypeface(null,Typeface.BOLD);
        entry=column(); page.addView(entry); label(entry,"Kullanıcı adı",18);
        name=new EditText(this); name.setSingleLine(true); name.setTextSize(22); name.setTextColor(WHITE);
        name.setBackground(fill(0xff292c30)); name.setPadding(dp(14),dp(10),dp(14),dp(10));
        name.setFilters(new InputFilter[]{new InputFilter.LengthFilter(24)});
        name.setText(getPreferences(0).getString("name","")); entry.addView(name);
        button(entry,"Odaya gir",true).setOnClickListener(v->join(true));
        room=column(); page.addView(room); label(room,"Sürüş odası",28); count=label(room,"",18);
        int volume=getSharedPreferences("ptt",0).getInt("roomVolume",100);
        TextView volumeLabel=label(room,"Görüşme sesi  %"+volume,18);
        SeekBar volumeBar=new SeekBar(this);volumeBar.setMax(100);volumeBar.setProgress(volume);
        volumeBar.setContentDescription("Görüşme ses seviyesi");room.addView(volumeBar,-1,dp(48));
        volumeBar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onProgressChanged(SeekBar bar,int value,boolean user){
                volumeLabel.setText("Görüşme sesi  %"+value);
                if(user && Ride.current!=null)Ride.current.setRoomVolume(value);
            }
            public void onStartTrackingTouch(SeekBar bar){}
            public void onStopTrackingTouch(SeekBar bar){}
        });
        people=column(); room.addView(people);
        pop=label(room,"",18);pop.setTextColor(GOLD);
        mode=button(room,"",false);mode.setOnClickListener(v->{if(Ride.current!=null)Ride.current.setMode(!Ride.ptt);});
        hold=control(true);
        hold.setOnTouchListener((v,e)->Ride.current!=null && Ride.current.touch(e,"room"));
        overlay=button(room,"Yüzen düğme iznini aç",false);
        overlay.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,Uri.parse("package:"+getPackageName()))));
        mic=control(false); mic.setOnClickListener(v->{if(Ride.current!=null)Ride.current.toggleMic();});
        button(room,"Odadan çık",false).setOnClickListener(v->stopService(new Intent(this,Ride.class)));
        state=label(page,"",16);
    }
    ImageButton control(boolean radio){
        ImageButton key=new ImageButton(this);
        key.setBackgroundColor(0);key.setPadding(0,0,0,0);
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(dp(64),dp(64));
        lp.gravity=Gravity.CENTER_HORIZONTAL;lp.topMargin=dp(12);room.addView(key,lp);
        FloatingTalk.icon(key,radio);return key;
    }
    void join(boolean ask){
        String n=name.getText().toString().trim();
        if(n.isEmpty()){name.setError("Odaya girmek için adını yaz.");return;}
        if(ask){
            ArrayList<String> perms=new ArrayList<>();
            for(String p:new String[]{Manifest.permission.RECORD_AUDIO,Manifest.permission.READ_PHONE_STATE,
                    Manifest.permission.BLUETOOTH_CONNECT})
                if(checkSelfPermission(p)!=PackageManager.PERMISSION_GRANTED) perms.add(p);
            if(Build.VERSION.SDK_INT>=33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=0)
                perms.add(Manifest.permission.POST_NOTIFICATIONS);
            if(!perms.isEmpty()){requestPermissions(perms.toArray(new String[0]),1);return;}
        }
        if(checkSelfPermission(Manifest.permission.RECORD_AUDIO)!=0 || checkSelfPermission(Manifest.permission.READ_PHONE_STATE)!=0){
            Ride.status="Mikrofon ve aramalarda sesi durdurmak için telefon iznini aç."; return;
        }
        getPreferences(0).edit().putString("name",n).apply();
        startForegroundService(new Intent(this,Ride.class).putExtra("name",n));
        if(!Settings.canDrawOverlays(this) && !getPreferences(0).getBoolean("overlayAsked",false)){
            getPreferences(0).edit().putBoolean("overlayAsked",true).apply();
            new AlertDialog.Builder(this).setMessage("Navigasyon açıkken konuşanın adını görmek için balon iznini aç.")
              .setPositiveButton("İzni aç",(d,w)->startActivity(new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                  Uri.parse("package:"+getPackageName())))).setNegativeButton("Şimdi değil",null).show();
        }
    }
    public void onRequestPermissionsResult(int code,String[] p,int[] r){super.onRequestPermissionsResult(code,p,r);if(code==1)join(false);}
    final Runnable refresh=new Runnable(){public void run(){
        entry.setVisibility(Ride.running?View.GONE:View.VISIBLE); room.setVisibility(Ride.running?View.VISIBLE:View.GONE);
        state.setText(Ride.status); count.setText(Ride.names.length+" / 15");
        String key=java.util.Arrays.toString(Ride.names)+Ride.speaker;
        if(!key.equals(lastRoster)){people.removeAllViews();for(String n:Ride.names)label(people,n+(n.equals(Ride.speaker)?"   •   Konuşuyor":""),20);lastRoster=key;}
        mode.setText(Ride.ptt?"Bas-konuş  •  Sürekli moda geç":"Sürekli  •  Bas-konuşa geç");
        mic.setVisibility(Ride.ptt?View.GONE:View.VISIBLE);hold.setVisibility(Ride.ptt?View.VISIBLE:View.GONE);
        overlay.setVisibility(!Settings.canDrawOverlays(Main.this)?View.VISIBLE:View.GONE);
        pop.setText(Ride.notice);pop.setVisibility((Ride.notice.isEmpty()||Settings.canDrawOverlays(Main.this))?View.GONE:View.VISIBLE);
        FloatingTalk.icon(mic,false);timer.postDelayed(this,250);
    }};
    protected void onResume(){super.onResume();Ride.visible=true;timer.post(refresh);}
    protected void onPause(){Ride.visible=false;if(Ride.current!=null)Ride.current.release("room");timer.removeCallbacks(refresh);super.onPause();}
}

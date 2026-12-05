package tr.yol.interkom;

import android.Manifest;
import android.app.Activity;
import android.content.*;
import android.content.pm.PackageManager;
import android.os.*;
import android.widget.*;
import java.net.URI;

public class Main extends Activity {
    EditText host, room;
    TextView status;
    Button join, leave;
    Handler handler = new Handler(Looper.getMainLooper());
    final Runnable refresh = new Runnable() {
        public void run() {
            status.setText(Ride.status);
            join.setEnabled(!Ride.running);
            leave.setEnabled(Ride.running);
            handler.postDelayed(this, 400);
        }
    };
    public void onCreate(Bundle state) {
        super.onCreate(state);
        LinearLayout layout = new LinearLayout(this);
        layout.setOrientation(1);
        layout.setPadding(40, 96, 40, 40);
        setContentView(layout);
        TextView title = new TextView(this);
        title.setText("Yol İnterkom"); title.setTextSize(32); layout.addView(title);
        host = new EditText(this); host.setSingleLine(); host.setHint("Sunucu adresi (wss://…)"); layout.addView(host);
        host.setText(getPreferences(0).getString("host",""));
        room = new EditText(this); room.setSingleLine(); room.setInputType(129); room.setHint("Özel oda anahtarı"); layout.addView(room);
        join = new Button(this); join.setText("Sürüşe katıl"); layout.addView(join);
        leave = new Button(this); leave.setText("Odadan ayrıl"); layout.addView(leave);
        status = new TextView(this); layout.addView(status);
        join.setOnClickListener(v -> connect());
        leave.setOnClickListener(v -> stopService(new Intent(this, Ride.class)));
    }
    void connect() {
        String server = host.getText().toString().trim();
        try {
            URI uri = URI.create(server);
            if (!"wss".equals(uri.getScheme()) || uri.getHost()==null || uri.getUserInfo()!=null) throw new IllegalArgumentException();
        } catch (Exception e) { host.setError("wss:// ile başlayan sunucu adresini gir."); return; }
        String key = room.getText().toString().trim();
        if (!key.matches("[A-Za-z0-9_-]{16,128}")) { room.setError("Sunucudaki 16–128 karakterlik oda anahtarını gir."); return; }
        String[] perms = {Manifest.permission.RECORD_AUDIO,Manifest.permission.BLUETOOTH_CONNECT};
        for (String perm: perms) if (checkSelfPermission(perm)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(perms,1); return;
        }
        getPreferences(0).edit().putString("host",server).apply();
        startForegroundService(new Intent(this,Ride.class).putExtra("host",server).putExtra("key",key));
    }
    public void onRequestPermissionsResult(int code,String[] perms,int[] results) {
        super.onRequestPermissionsResult(code,perms,results);
        if(code==1 && results.length==2 && results[0]==0 && results[1]==0) connect();
        else Ride.status="Katılmak için mikrofon ve yakındaki cihaz izinlerini aç.";
    }
    protected void onResume(){ super.onResume(); handler.post(refresh); }
    protected void onPause(){ handler.removeCallbacks(refresh); super.onPause(); }
}

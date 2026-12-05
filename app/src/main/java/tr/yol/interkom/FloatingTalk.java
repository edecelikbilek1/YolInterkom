package tr.yol.interkom;

import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.view.*;
import android.widget.*;
import android.provider.Settings;

final class FloatingTalk {
    final Ride ride;
    final WindowManager wm;
    LinearLayout panel;
    Button key;
    WindowManager.LayoutParams layout;
    FloatingTalk(Ride service){ride=service;wm=service.getSystemService(WindowManager.class);}
    int dp(int n){return Math.round(n*ride.getResources().getDisplayMetrics().density);}
    void clamp(){
        Rect b=wm.getCurrentWindowMetrics().getBounds();
        layout.x=Math.max(0,Math.min(layout.x,b.width()-panel.getWidth()));
        layout.y=Math.max(0,Math.min(layout.y,b.height()-panel.getHeight()-dp(24)));
    }
    void show(boolean wanted){
        if(!wanted || !Settings.canDrawOverlays(ride)){
            if(panel!=null){wm.removeViewImmediate(panel);panel=null;ride.release("float");}
            return;
        }
        if(panel!=null)return;
        panel=new LinearLayout(ride);panel.setGravity(Gravity.CENTER_VERTICAL);panel.setBackgroundColor(0xef202124);
        TextView grip=new TextView(ride);grip.setText(" ⠿ ");grip.setTextColor(-1);grip.setTextSize(24);
        grip.setContentDescription("Düğmeyi sürükle");panel.addView(grip,dp(40),dp(52));
        key=new Button(ride);key.setText("Bas konuş");key.setAllCaps(false);key.setTextColor(0xff131313);key.setBackgroundTintList(android.content.res.ColorStateList.valueOf(0xffffb21a));
        panel.addView(key,dp(106),dp(52));
        layout=new WindowManager.LayoutParams(-2,-2,WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,PixelFormat.TRANSLUCENT);
        layout.gravity=Gravity.TOP|Gravity.LEFT;
        layout.x=ride.getSharedPreferences("ptt",0).getInt("x",dp(8));
        layout.y=ride.getSharedPreferences("ptt",0).getInt("y",dp(260));
        grip.setOnTouchListener(new View.OnTouchListener(){
            float x,y;int left,top;
            public boolean onTouch(View v,MotionEvent e){
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:x=e.getRawX();y=e.getRawY();left=layout.x;top=layout.y;break;
                    case MotionEvent.ACTION_MOVE:layout.x=left+Math.round(e.getRawX()-x);layout.y=top+Math.round(e.getRawY()-y);
                        clamp();wm.updateViewLayout(panel,layout);break;
                    case MotionEvent.ACTION_UP:ride.getSharedPreferences("ptt",0).edit().putInt("x",layout.x).putInt("y",layout.y).apply();break;
                }return true;
            }
        });
        key.setOnTouchListener((v,e)->ride.touch(e,"float"));
        try{wm.addView(panel,layout);panel.post(()->{if(panel!=null){clamp();wm.updateViewLayout(panel,layout);}});}
        catch(RuntimeException e){panel=null;}
    }
}

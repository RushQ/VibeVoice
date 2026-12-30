package cn.neobuddy.input;

import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.*;

/**
 * A visible, user-confirmed target for custom-drawn keyboards. Only the bottom
 * central key area of this exact input method and this layout is eligible.
 * No screenshot, no other-window listener, no input dispatched while adjusting.
 */
final class VoiceSpot {
    static final String WX="com.tencent.wetype";
    final Main m;
    FrameLayout guide;
    boolean waiting;
    String source="";
    VoiceSpot(Main main){m=main;}
    static boolean safe(Rect ime,int x,int y,float scale){
        int w=ime.width(),h=ime.height();
        return w>=260*scale&&w<=680*scale&&h>=170*scale&&h<520*scale&&
            x>ime.left+w*.27f&&x<ime.left+w*.73f&&
            y>ime.top+h*.52f&&y<ime.bottom-Math.max(32*scale,h*.09f);
    }
    static Rect preset(Rect ime,float scale,String pkg){
        // Measured WeType 4.0.5 nine-key layout on X200 Pro. This is only a
        // suggested box. It becomes active after the user sees and confirms it.
        int x=ime.centerX(),y=ime.top+Math.round(ime.height()*(WX.equals(pkg)?.769f:.79f));
        if(!safe(ime,x,y,scale))return null;
        return box(ime,x,y,scale);
    }
    static Rect box(Rect area,int x,int y,float d){
        int width=Math.min(Math.round(60*d),Math.round(.15f*area.width()));
        int height=Math.min(Math.round(23*d),Math.round(.068f*area.height()));
        return new Rect(x-width,y-height,x+width,y+height);
    }
    String key(){return "holdSpot."+m.imePackage+".";}
    boolean saved(){return m.pref.contains(key()+"x");}
    String layout(Rect area){return key()+area.width()+"x"+area.height()+".";}
    void forget(){
        android.content.SharedPreferences.Editor edit=m.pref.edit();
        String prefix=key();
        for(String k:m.pref.getAll().keySet())if(k.startsWith(prefix))edit.remove(k);
        edit.apply();
    }
    void remember(Rect area,int x,int y){
        android.content.SharedPreferences.Editor edit=m.pref.edit();
        String k=key();
        if(saved()){
            int w=m.pref.getInt(k+"w",0),h=m.pref.getInt(k+"h",0);
            String last=layout(new Rect(0,0,w,h));
            for(String item:new String[]{"w","h","x","y"})edit.putInt(last+item,m.pref.getInt(k+item,0));
        }
        for(String name:new String[]{k,layout(area)})
            edit.putInt(name+"w",area.width()).putInt(name+"h",area.height()).putInt(name+"x",x-area.left).putInt(name+"y",y-area.top);
        edit.putBoolean("singlePanel",true).apply();
    }
    Rect selected(Rect area){
        if(!saved()||!m.directMic.available())return null;
        String k=layout(area);if(!m.pref.contains(k+"x"))k=key();
        if(m.pref.getInt(k+"w",0)!=area.width()||Math.abs(m.pref.getInt(k+"h",0)-area.height())>m.dp(2))return null;
        int x=area.left+m.pref.getInt(k+"x",0),y=area.top+m.pref.getInt(k+"y",0);
        float d=m.getResources().getDisplayMetrics().density;
        return safe(area,x,y,d)?box(area,x,y,d):null;
    }
    void close(){
        waiting=false;m.ui.removeCallbacks(openWhenReady);
        if(guide!=null){
            FrameLayout old=guide;guide=null;
            try{m.getWindowManager().removeViewImmediate(old);}catch(RuntimeException ignored){}
        }
    }
    int tries;
    final Runnable openWhenReady=new Runnable(){
        public void run(){
            if(!waiting||!source.equals(m.imePackage)||!m.directMic.available())return;
            if(m.directMic.contextSafe()&&!m.wave.active&&m.draft.length()==0){
                waiting=false;show();return;
            }
            if(++tries>27||!m.visible){close();m.say("请先连接电脑并展开普通键盘",true);return;}
            if(m.hasWindowFocus()&&!m.radio.ime&&tries%5==0)m.keyboard();
            m.ui.postDelayed(this,135);
        }
    };
    void begin(){
        if(m.busy||m.wave.active||m.live==null||!m.radioMode()||m.draft.length()!=0)return;
        close();source=m.imePackage;waiting=true;tries=0;
        m.panel.hide();m.directMic.cancel();m.directMic.verified=false;m.keyboard();
        m.ui.postDelayed(openWhenReady,320);
    }
    final class Marker extends View {
        final Rect area;
        final Paint line=new Paint(Paint.ANTI_ALIAS_FLAG);
        final int[] origin=new int[2];
        Rect frame;
        int tint;
        Marker(Rect a,Rect r){
            super(m);area=new Rect(a);frame=new Rect(r);tint=RadioPanel.ACCENT;
            setClickable(true);setFilterTouchesWhenObscured(true);
            setContentDescription("定位用的预览图，点选下方真实的按住说话键");
        }
        @Override protected void onDraw(Canvas c){
            getLocationOnScreen(origin);c.save();c.translate(-origin[0],-origin[1]);
            line.setStyle(Paint.Style.FILL);line.setColor(0x22ff853e);
            c.drawRoundRect(new RectF(frame),m.dp(9),m.dp(9),line);
            line.setStyle(Paint.Style.STROKE);line.setColor(tint);line.setStrokeWidth(m.dp(2));
            c.drawRoundRect(new RectF(frame),m.dp(9),m.dp(9),line);c.restore();
        }
        @Override public boolean onTouchEvent(MotionEvent ev){
            if(ev.getActionMasked()==MotionEvent.ACTION_UP&&ev.getPointerCount()==1){
                int x=(int)ev.getRawX(),y=(int)ev.getRawY();
                float d=getResources().getDisplayMetrics().density;
                if(safe(area,x,y,d)){
                    frame=box(area,x,y,d);invalidate();performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
                }else Toast.makeText(m,"请点键盘下半部中间的按住说话键",Toast.LENGTH_SHORT).show();
            }
            return true;
        }
    }
    void show(){
        Rect area=m.directMic.bounds();
        Rect origin=selected(area);
        if(origin==null)origin=preset(area,m.getResources().getDisplayMetrics().density,m.imePackage);
        if(origin==null||area.left!=0||area.top<m.dp(195)+m.page.getPaddingTop()||area.height()>area.width()*1.5f){
            m.say("请切回竖屏和普通键盘，再定位按键",true);return;
        }
        m.panel.hide();m.directMic.cancel();
        final FrameLayout host=new FrameLayout(m);
        guide=host;
        final Marker marker=new Marker(area,origin);
        host.addView(marker,new FrameLayout.LayoutParams(-1,-1));
        LinearLayout pad=m.column();pad.setGravity(Gravity.BOTTOM);
        pad.setBackgroundColor(RadioPanel.PAPER);pad.setClickable(true);m.pad(pad,19,17);
        TextView title=m.line(m.imeName+" · 定位语音键",21,RadioPanel.WHITE,true);
        m.add(pad,title,-1,m.dp(40),0,0);
        TextView text=m.label(WX.equals(m.imePackage)?"橙框对准下方带麦克风的 0 键。位置不对时，点一下实际语音键再确认。":"请点下方支持按住说话的语音键。橙框对准后再确认。",15,RadioPanel.WHITE,false);
        m.add(pad,text,-1,-2,5,0);
        m.add(pad,m.label("定位时键盘不接收触摸。只用长按说话键，切换布局后请重新定位。",13,RadioPanel.SUB,false),-1,-2,8,0);
        LinearLayout actions=m.row();
        Button cancel=m.button("取消",false,()->{close();m.chooseWave(WaveHold.NATIVE);});
        Button yes=m.button("已对准，启用大键",true,()->{
            if(guide!=host||!m.directMic.contextSafe()||!area.equals(m.directMic.bounds())||!source.equals(m.imePackage)){
                close();m.say("键盘已变化，请重新定位",true);return;
            }
            remember(area,marker.frame.centerX(),marker.frame.centerY());
            close();m.directMic.scheduleCheck();m.radioState();
        });
        yes.setFilterTouchesWhenObscured(true);
        m.add(actions,cancel,0,-1,0,1);m.gap(actions,10);m.add(actions,yes,0,-1,0,2);
        m.add(pad,actions,-1,m.dp(52),17,0);
        host.addView(pad,new FrameLayout.LayoutParams(-1,area.top));
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(area.width(),area.bottom,WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.TRANSLUCENT);
        p.token=m.page.getApplicationWindowToken();p.setTitle("对讲机 · 定位语音键");p.gravity=Gravity.TOP|Gravity.LEFT;
        p.windowAnimations=0;if(Build.VERSION.SDK_INT>=30)p.setFitInsetsTypes(0);
        host.setOnApplyWindowInsetsListener((v,in)->WindowInsets.CONSUMED);
        p.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        try{
            m.getWindowManager().addView(host,p);
            host.post(()->{
                if(guide!=host)return;
                int[] offset=new int[2];host.getLocationOnScreen(offset);
                ViewGroup.LayoutParams params=pad.getLayoutParams();
                params.height=area.top-offset[1];pad.setLayoutParams(params);marker.invalidate();
            });
        }
        catch(RuntimeException e){close();m.say("请切回普通布局或使用输入法原生语音",true);}
    }
}

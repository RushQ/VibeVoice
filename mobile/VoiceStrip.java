package cn.neobuddy.input;

import android.graphics.Insets;
import android.graphics.PixelFormat;
import android.os.Build;
import android.os.CancellationSignal;
import android.view.*;
import android.view.inputmethod.InputMethodManager;
import android.widget.*;

/**
 * Android positions the actual IME. A non-focusable panel belonging to this
 * Activity fills the area BELOW the native toolbar, without intercepting any
 * touches on the toolbar or forwarding gestures to another window.
 */
final class VoiceStrip {
    final Main m;
    final EditText field;
    boolean pending,shortened,failed;
    int bottom=-1;
    int low,high,screen,toolbar,nav,center;
    boolean baseOnly;
    boolean lifted(){return shortened&&!baseOnly;}
    ThumbPanel panel;
    WindowManager.LayoutParams panelParams;
    private Control session;
    VoiceStrip(Main m){this.m=m;field=m.draft;}
    boolean supported(){return Build.VERSION.SDK_INT>=30&&(m.doubao||m.directMic.available())&&m.radioMode();}
    boolean preferred(){return supported()&&m.pref.getBoolean(m.directMic.available()?"singlePanel":"strip",true);}
    boolean usable(){return m.strip==this&&m.visible&&m.hasWindowFocus()&&field.hasFocus()&&field.isAttachedToWindow();}
    int screenHeight(){return m.page.getHeight();}
    int resting(){
        int pos=m.pref.getInt("thumbPermille",-1);
        return (pos<0?Math.round(screen/3f):Math.round(screen*pos/1000f))+center;
    }
    void remember(){
        if(shortened&&!baseOnly&&screen>0){
            m.pref.edit().putInt("thumbPermille",Math.round((bottom-center)*1000f/screen)).apply();
        }
    }
    void reset(){
        m.pref.edit().remove("thumbPermille").putBoolean("thumbLift",true).apply();
        if(shortened&&!baseOnly)move(resting());else change(true);
    }
    void move(int pixels){
        if(session!=null&&shortened&&!baseOnly&&usable())session.place(pixels);
    }
    void detachPanel(){
        ThumbPanel old=panel;panel=null;panelParams=null;
        if(old!=null)try{m.getWindowManager().removeViewImmediate(old);}catch(IllegalArgumentException ignored){}
    }
    @android.annotation.TargetApi(30)
    boolean layoutPanel(int h){
        try{
            if(panel==null){
                panel=new ThumbPanel();
                WindowManager.LayoutParams params=new WindowManager.LayoutParams(-1,h,
                    WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,PixelFormat.OPAQUE);
                params.token=m.page.getApplicationWindowToken();
                params.gravity=Gravity.BOTTOM|Gravity.CENTER_HORIZONTAL;
                params.setFitInsetsTypes(0);params.windowAnimations=0;
                params.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
                params.setTitle("语音上屏 · 单手位置调节");
                panelParams=params;
                m.getWindowManager().addView(panel,params);
            }else if(panelParams.height!=h){
                panelParams.height=h;
                m.getWindowManager().updateViewLayout(panel,panelParams);
            }
            return true;
        }catch(RuntimeException rejected){detachPanel();return false;}
    }
    final class ThumbPanel extends LinearLayout {
        final LinearLayout keys,options;
        final TextView dragTitle,up,down;
        float firstY;int firstHeight;boolean moved;
        ThumbPanel(){
            super(m);setOrientation(VERTICAL);setGravity(Gravity.CENTER);
            setBackgroundColor(RadioPanel.PAPER);
            keys=m.row();keys.setBackground(m.box(RadioPanel.PLATE,22));m.pad(keys,5,5);
            down=step(false);
            LinearLayout drag=m.column();drag.setGravity(Gravity.CENTER);
            View grip=new View(m);grip.setBackground(m.box(0xff8a919b,4));
            m.add(drag,grip,m.dp(44),m.dp(5),0,0);
            dragTitle=m.line("上下拖动调位置",13,RadioPanel.WHITE,true);
            dragTitle.setGravity(Gravity.CENTER);m.add(drag,dragTitle,-1,m.dp(23),6,0);
            m.press(drag,0,14,()->reset());
            drag.setContentDescription("上下拖动语音栏，轻点还原到屏幕下三分之一");
            drag.setOnTouchListener((v,e)->{
                switch(e.getActionMasked()){
                    case MotionEvent.ACTION_DOWN:
                        firstY=e.getRawY();firstHeight=bottom;moved=false;v.setPressed(true);return true;
                    case MotionEvent.ACTION_MOVE:
                        float delta=firstY-e.getRawY();
                        if(!moved&&Math.abs(delta)<ViewConfiguration.get(m).getScaledTouchSlop())return true;
                        moved=true;move(firstHeight+Math.round(delta));return true;
                    case MotionEvent.ACTION_UP:
                        v.setPressed(false);
                        if(moved){moved=false;remember();update();}else v.performClick();
                        return true;
                    case MotionEvent.ACTION_CANCEL:
                        v.setPressed(false);if(moved){moved=false;move(firstHeight);}return true;
                    default:return true;
                }
            });
            m.add(keys,drag,0,-1,0,1);up=step(true);m.add(this,keys,-1,m.dp(74),0,0);
            options=m.row();
            link("还原位置",()->reset());link("按键大小",m::keySizeGuide);
            m.add(this,options,-1,m.dp(46),10,0);
        }
        void link(String label,Runnable click){
            TextView t=m.line(label,14,RadioPanel.SUB,true);t.setGravity(Gravity.CENTER);
            m.press(t,0,14,click);m.add(options,t,0,-1,0,1);
        }
        TextView step(boolean higher){
            TextView t=m.line(higher?"上移":"下移",15,RadioPanel.WHITE,true);
            t.setGravity(Gravity.CENTER);
            m.press(t,0xff32363b,17,()->{
                move(bottom+(higher?1:-1)*m.dp(24));remember();
                t.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK);
            });
            m.add(keys,t,m.dp(69),-1,0,0);return t;
        }
        void update(){
            up.setEnabled(bottom<high);down.setEnabled(bottom>low);
            up.setAlpha(up.isEnabled()?1f:.42f);down.setAlpha(down.isEnabled()?1f:.42f);
            dragTitle.setText(moved?"松手保存位置":bottom>=high?"已到最高位置":bottom<=low?"已到最低位置":"上下拖动调位置");
        }
        @Override protected void onMeasure(int w,int h){
            int free=MeasureSpec.getSize(h)-nav;
            int x=Math.max(m.dp(16),(MeasureSpec.getSize(w)-m.dp(440))/2);
            setPadding(x,0,x,nav);
            options.setVisibility(free>=m.dp(145)?VISIBLE:GONE);
            m.fit(keys,free>=m.dp(105)?74:62,0);
            super.onMeasure(w,h);
        }
    }
    void open(){
        if(!usable())return;
        if(m.directMic.available()||m.directMic.running()&&!m.directMic.alternate){
            if(!m.radio.ime)standard();
            m.directMic.scheduleCheck();return;
        }
        if(preferred()){
            if(!pending&&!shortened){
                failed=false;pending=true;
                session=new Control();session.begin();
            }
        }else standard();
    }
    void standard(){
        if(usable())m.getSystemService(InputMethodManager.class).showSoftInput(field,0);
    }
    void change(boolean enable){
        if(m.directMic.available()){
            m.pref.edit().putBoolean("singlePanel",enable).apply();failed=false;
            if(!enable)m.panel.hide();
            m.radioState();m.directMic.scheduleCheck();return;
        }
        m.pref.edit().putBoolean("strip",enable).apply();
        failed=false;release(true);m.keyboard();
    }
    void release(boolean show){
        if(m.panel!=null)m.panel.hide();
        Control old=session;session=null;
        detachPanel();
        pending=shortened=false;bottom=-1;
        if(old!=null)old.end(show);
        if(m.strip==this){m.page.requestApplyInsets();m.radioState();}
    }
    @android.annotation.TargetApi(30)
    private final class Control implements WindowInsetsAnimationControlListener {
        final CancellationSignal cancellation=new CancellationSignal();
        WindowInsetsAnimationController current;
        final Runnable timeout=()->{if(session==this&&pending)fallback();};
        void begin(){
            try{
                WindowInsetsController host=field.getWindowInsetsController();
                if(host==null){fallback();return;}
                m.ui.postDelayed(timeout,1550);
                host.controlWindowInsetsAnimation(WindowInsets.Type.ime(),-1,null,cancellation,this);
            }catch(RuntimeException e){fallback();}
        }
        void end(boolean show){
            m.ui.removeCallbacks(timeout);
            try{
                if(current!=null&&current.isReady())current.finish(show);
                else if(current==null)cancellation.cancel();
            }catch(RuntimeException ignored){}
        }
        void fallback(){
            if(session!=this)return;
            failed=true;release(true);
            if(usable()&&preferred()){standard();m.radioState();}
        }
        @Override public void onReady(WindowInsetsAnimationController c,int types){
            m.ui.removeCallbacks(timeout);
            if(session!=this){if(c.isReady())c.finish(false);return;}
            current=c;
            if(!usable()||!preferred()){release(false);return;}
            try{
                WindowInsets in=field.getRootWindowInsets();
                if(in==null||!c.isReady()||(types&WindowInsets.Type.ime())==0){fallback();return;}
                Insets shown=c.getShownStateInsets(),hidden=c.getHiddenStateInsets();
                int bar=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()).bottom;
                nav=Math.max(hidden.bottom,bar);screen=screenHeight();
                toolbar=m.dp(Math.max(48,Math.min(120,m.pref.getInt("stripDp",56))));
                // Owner's 1260 x 2800 screen: native mic center is 91 px (~30 dp)
                // below the top of the IME. The exposed row height is independent.
                center=m.dp(30);
                if(shown.bottom<=nav+toolbar+m.dp(12)){fallback();return;}
                low=nav+toolbar+m.dp(86);
                high=Math.min(shown.bottom-1,screen-m.page.getPaddingTop()-m.dp(330));
                baseOnly=low>high||!m.pref.getBoolean("thumbLift",false);
                place(resting());
            }catch(RuntimeException e){fallback();}
        }
        void place(int request){
            if(session!=this||current==null)return;
            try{
                if(!current.isReady()){done();return;}
                Insets shown=current.getShownStateInsets(),hidden=current.getHiddenStateInsets();
                int want=Math.max(low,Math.min(high,request));
                if(!baseOnly&&!layoutPanel(want-toolbar))baseOnly=true;
                if(baseOnly)want=nav+toolbar;
                float amount=(want-hidden.bottom)/(float)(shown.bottom-hidden.bottom);
                current.setInsetsAndAlpha(Insets.of(shown.left,shown.top,shown.right,want),1f,amount);
                if(session!=this)return;
                boolean first=pending;bottom=want;pending=false;shortened=true;
                if(panel!=null)panel.update();
                m.page.setPadding(m.page.getPaddingLeft(),m.page.getPaddingTop(),m.page.getPaddingRight(),want);
                if(!m.radio.ime)m.radio.setIme(true);
                else if(first)m.radioState();
            }catch(RuntimeException e){fallback();}
        }
        void done(){
            m.ui.removeCallbacks(timeout);
            if(session!=this)return;
            session=null;detachPanel();shortened=pending=false;bottom=-1;
            m.page.requestApplyInsets();m.radioState();
        }
        @Override public void onFinished(WindowInsetsAnimationController c){done();}
        @Override public void onCancelled(WindowInsetsAnimationController c){
            if(session==this&&pending&&usable()){fallback();return;}
            done();
        }
    }
}

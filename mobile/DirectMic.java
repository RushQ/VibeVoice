package cn.neobuddy.input;

import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.*;
import android.view.*;
import android.view.accessibility.*;
import java.util.List;
import java.util.concurrent.*;

/** Manual SDK test session only. A target is resolved afresh for each user press. */
@SuppressWarnings("deprecation")
final class DirectMic {
    final Main m;
    final TalkTest session;
    final VoiceSpot spot;
    final ExecutorService io=Executors.newSingleThreadExecutor();
    final java.util.Set<String> permitted=new java.util.HashSet<>();
    volatile boolean confirmed,closed;
    volatile int ticket;
    volatile String diagnosis="",approved="";
    private UiAutomation controls;
    private Contact contact;
    interface Reply {void accept(boolean ok);}
    DirectMic(Main main){m=main;session=TalkTest.current;spot=new VoiceSpot(main);}
    boolean running(){return Build.VERSION.SDK_INT>=30&&session!=null&&session==TalkTest.current&&!closed;}
    boolean available(){return running()&&confirmed&&!approved.isEmpty()&&approved.equals(m.imePackage);}
    boolean current(){
        try{
            String v=android.provider.Settings.Secure.getString(m.getContentResolver(),android.provider.Settings.Secure.DEFAULT_INPUT_METHOD);
            android.content.ComponentName who=v==null?null:android.content.ComponentName.unflattenFromString(v);
            return who!=null&&approved.equals(who.getPackageName());
        }catch(RuntimeException ignored){return false;}
    }
    String status(){
        if(!running())return "需要在授权电脑上启动按键测试";
        if(!confirmed)return "本次还未允许操作输入法空格键";
        return diagnosis.isEmpty()?"已获本次许可，每次按下都会检查语音键":diagnosis;
    }
    static final class Contact {
        final int x,y;
        final long time;
        final int window;
        Contact(int x,int y,int window){this.x=x;this.y=y;this.window=window;time=SystemClock.uptimeMillis();}
        boolean event(UiAutomation ui,int action){
            if(ui==null)return false;
            MotionEvent ev=MotionEvent.obtain(time,SystemClock.uptimeMillis(),action,x,y,
                action==MotionEvent.ACTION_DOWN?1f:0f,1f,0,1f,1f,0,0);
            ev.setSource(InputDevice.SOURCE_TOUCHSCREEN);
            try{return ui.injectInputEvent(ev,true);}catch(RuntimeException ex){return false;}
            finally{ev.recycle();}
        }
    }
    static boolean voiceId(String id){
        return id.equals("candidate_speech_button")||id.equals("btn_asr_voice")||
            id.equals("asr_voice_btn")||id.equals("toolbar_speech_button")||id.equals("btn_voice_input");
    }
    boolean verified,checking,alternate;
    boolean contextSafe(){
        return available()&&m.wave!=null&&m.wave.eligible()&&m.wave.direct()&&
            m.getDisplay()!=null&&m.getDisplay().getDisplayId()==Display.DEFAULT_DISPLAY&&
            !m.isInMultiWindowMode()&&!m.isInPictureInPictureMode()&&!m.screenLocked()&&current();
    }
    boolean ready(){
        return contextSafe()&&m.wave.active&&m.wave.link==m.live&&m.wave.source==WaveHold.DIRECT;
    }
    Rect bounds(){
        int[] pos=new int[2];m.page.getLocationOnScreen(pos);
        int bottom=m.page.getPaddingBottom();
        return new Rect(pos[0],pos[1]+m.page.getHeight()-bottom,pos[0]+m.page.getWidth(),pos[1]+m.page.getHeight());
    }
    boolean connect(){
        if(controls==null){
            controls=session.controls();
            if(controls==null)return false;
            android.accessibilityservice.AccessibilityServiceInfo si=controls.getServiceInfo();
            if(si!=null){
                si.flags|=android.accessibilityservice.AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS|
                    android.accessibilityservice.AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS|
                    android.accessibilityservice.AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
                controls.setServiceInfo(si);
                SystemClock.sleep(120);
            }
        }
        return controls!=null;
    }
    final Runnable checkLater=this::check;
    void scheduleCheck(){
        m.ui.removeCallbacks(checkLater);
        if(!spot.waiting&&spot.guide==null&&available()&&m.wave!=null&&m.wave.direct()&&!m.wave.active&&!checking){
            m.ui.postDelayed(checkLater,270);
        }
    }
    void invalidate(){
        if(m.panel!=null)m.panel.hide();
        m.ui.removeCallbacks(checkLater);verified=checking=false;
        if(!m.wave.active)cancel();
    }
    void check(){
        if(m.changingToEdit||spot.waiting||spot.guide!=null||checking||!contextSafe()||m.wave.active||m.draft.length()>0)return;
        checking=true;verified=false;diagnosis="正在核对语音键";m.radioState();
        resolve(true,null);
    }
    void down(Reply result){
        if(!ready()||spot.waiting||spot.guide!=null){result.accept(false);return;}
        checking=false;m.ui.removeCallbacks(checkLater);
        resolve(false,result);
    }
    void resolve(boolean probe,Reply result){
        final int seq=++ticket;
        final float density=m.getResources().getDisplayMetrics().density;
        final Rect ime=bounds();
        final Rect location=spot.selected(ime);
        final boolean stale=spot.saved()&&location==null;
        io.execute(()->{
            SpaceKey scan=new SpaceKey(ime,density,probe,approved);scan.calibrated=location;
            try{
                if(!connect())scan.failure="需要由电脑重新启动按键测试";
                else if(seq==ticket&&confirmed){
                    scan.find(controls,m.getPackageName());
                    long until=SystemClock.uptimeMillis()+(probe?790:690);
                    while(seq==ticket&&scan.window<0&&SystemClock.uptimeMillis()<until){
                        SystemClock.sleep(42);scan=new SpaceKey(ime,density,probe,approved);scan.calibrated=location;
                        if(seq==ticket&&confirmed)scan.find(controls,m.getPackageName());
                    }
                    if(stale&&scan.window>=0&&scan.hit==null)scan.failure="键盘大小变化，请定位这个布局的语音键";
                    if(scan.failure.isEmpty()&&!scan.matches(controls,m.getPackageName()))scan.failure="语音键位置已变化，请重试";
                }
            }catch(RuntimeException ex){scan.failure="系统没有开放按键测试权限";}
            android.util.Log.i("TalkKey",(probe?"probe":"hold")+" window="+(scan.window>=0)+" key="+(scan.hit!=null)+" match="+scan.failure.isEmpty());
            final SpaceKey found=scan;
            m.ui.post(()->{
                if(seq!=ticket||closed)return;
                boolean ok=found.failure.isEmpty()&&found.hit!=null&&contextSafe()&&ime.equals(bounds());
                diagnosis=ok?"已找到输入法语音键":found.failure.isEmpty()?"请等输入法界面稳定后重试":found.failure;
                if(probe){
                    verified=ok;checking=false;
                    if(ok&&m.strip.preferred()&&m.radioMode()){
                        m.strip.failed=!m.panel.show(found.hit);
                        if(m.strip.failed)m.panel.hide();
                        android.util.Log.i("TalkKey","panel="+m.panel.mounted);
                    }else if(!ok)m.panel.hide();
                    m.radioState();
                    return;
                }
                if(ok&&!m.panel.visible(found.hit)){
                    m.panel.hide();diagnosis="键盘布局已变化，请在展开后再按";ok=false;
                }
                if(!ok||!ready()||!m.wave.wantsPress()||m.wave.releasing){
                    if(ok)diagnosis="按住一会儿，再开始说话";
                    verified=ok;result.accept(false);return;
                }
                io.execute(()->{
                    if(seq!=ticket||!confirmed)return;
                    boolean sent=false;
                    try{
                        if(found.matches(controls,m.getPackageName())&&seq==ticket&&confirmed){
                            contact=new Contact(found.hit.centerX(),found.hit.centerY(),found.window);
                            sent=contact.event(controls,MotionEvent.ACTION_DOWN);
                        }
                    }catch(RuntimeException ignored){}
                    if(!sent&&contact!=null){contact.event(controls,MotionEvent.ACTION_CANCEL);contact=null;}
                    final boolean applied=sent;
                    m.ui.post(()->{
                        if(seq!=ticket||closed)return;
                        diagnosis=applied?"已按下输入法语音键":"系统未允许按下语音键";
                        android.util.Log.i("TalkKey","press="+applied);verified=applied;result.accept(applied);
                    });
                });
            });
        });
    }
    void up(Reply result){
        if(!ready()){cancel();result.accept(false);return;}
        int seq=ticket;
        io.execute(()->{
            if(seq!=ticket)return;
            Contact c=contact;contact=null;
            boolean early=c!=null&&SystemClock.uptimeMillis()-c.time<Math.max(340,ViewConfiguration.getLongPressTimeout()+40);
            boolean safe=c!=null&&controls!=null&&confirmed;
            if(safe){
                boolean same=false;
                try{
                    for(AccessibilityWindowInfo w:controls.getWindows()){
                        if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD&&w.getId()==c.window)same=true;
                        if(Build.VERSION.SDK_INT<33)w.recycle();
                    }
                }catch(RuntimeException e){same=false;}
                safe=same&&seq==ticket;
            }
            boolean ok=c!=null&&c.event(controls,safe&&!early&&!m.wave.discard?MotionEvent.ACTION_UP:MotionEvent.ACTION_CANCEL)&&safe;
            android.util.Log.i("TalkKey","release="+ok+" short="+early);if(!ok&&c!=null)c.event(controls,MotionEvent.ACTION_CANCEL);
            m.ui.post(()->{if(seq==ticket&&!closed){if(early)m.wave.tooShort=true;result.accept(ok);}});
        });
    }
    void cancel(){
        ++ticket;checking=false;m.ui.removeCallbacks(checkLater);
        if(!io.isShutdown())io.execute(()->{
            if(contact!=null)contact.event(controls,MotionEvent.ACTION_CANCEL);
            contact=null;
        });
    }
    void close(){
        spot.close();cancel();closed=true;confirmed=false;
        if(session!=null)io.execute(session::end);
        io.shutdown();
    }
}

package cn.neobuddy.input;

import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.Toast;

/** A press has exactly one source and one computer. No automatic send on a failed stop. */
class WaveHold {
    static final int AUTO=0, TEXT=1, DIRECT=2, NATIVE=3;
    final Main m;
    Main.Link link;
    boolean active,releasing,observedStop,stopRequested,problem,cancelHint,discard;
    boolean fingerDown,tooShort,tapLatch;
    final Runnable ticker=new Runnable(){
        @Override public void run(){
            if(active&&!releasing){
                m.radio.transcript.tick();
                m.ui.postDelayed(this,1000-(SystemClock.uptimeMillis()-pressedAt)%1000);
            }
        }
    };
    boolean tapActive(){return active&&tapLatch;}
    boolean wantsPress(){return fingerDown||tapActive()&&!releasing;}
    long seconds(){return Math.max(0,(SystemClock.uptimeMillis()-pressedAt)/1000);}
    void cancelTap(){
        if(!tapActive()||releasing)return;
        cancelHint=true;release();
    }
    void tap(){
        if(!m.tapping()||releasing)return;
        if(tapActive()){release();return;}
        if(!idle()||!enabled()||direct()&&!m.directMic.verified||textWindow)return;
        tapLatch=true;begin();
        if(!active)tapLatch=false;
    }
    int pointer=-1,source,attempt;
    long deadline,pressedAt,spokenMs;
    String message="";
    final Runnable verify=this::inspect;
    final Runnable finish=this::finishWhenReady;
    final Runnable closeText=this::closeTextWindow;
    boolean textWindow;
    WaveHold(Main main){m=main;}
    int mode(){
        if(m.directMic!=null&&m.directMic.running()&&!m.directMic.alternate)return DIRECT;
        return NATIVE;
    }
    boolean textMode(){return mode()==TEXT;}
    boolean direct(){return mode()==DIRECT;}
    boolean enabled(){
        return textMode()||direct()&&m.directMic!=null&&m.directMic.available();
    }
    boolean eligible(){
        return m.wave==this&&!m.changingToEdit&&m.readyForInput()&&m.hasWindowFocus()&&m.radioMode()&&(m.doubao||direct()||textMode())&&m.live!=null&&
            !m.busy&&m.radio.ime&&!m.radioPaused&&m.draft.hasFocus();
    }
    boolean idle(){return eligible()&&!active&&m.draft.length()==0;}
    int control(int op){
        return WaveAccess.MISSING;
    }
    String probe(){
        if(mode()==NATIVE)return "用当前输入法听写，确认后自动上屏。";
        if(textMode())return "按键只控制文字上屏，输入法管理麦克风。";
        if(direct())return m.directMic.status();
        return "使用当前输入法听写";
    }
    void clear(){
        m.ui.removeCallbacks(ticker);tapLatch=false;
        m.ui.removeCallbacks(verify);m.ui.removeCallbacks(finish);
        active=releasing=observedStop=stopRequested=cancelHint=false;link=null;
        m.keepScreen();m.radio.dial.setPressed(false);
    }
    void invalidateTarget(){
        m.suspend();m.heldDraft=m.draft.length()>0;
        m.armed=m.ready=false;m.armIndex++;m.lastArm=0;
    }
    void markError(String reason){
        problem=true;message=reason;
        m.say(reason,true);m.radioState();
    }
    void begin(){
        if(!idle()||!enabled())return;
        attempt++;
        m.ui.removeCallbacks(closeText);
        source=mode();tooShort=false;discard=false;textWindow=false;
        spokenMs=0;link=m.live;active=true;problem=false;message="";pressedAt=SystemClock.uptimeMillis();
        m.keepScreen();m.suspend();m.radio.clearReport();
        if(source==AUTO){
            int result=control(WaveAccess.START);
            if(result!=WaveAccess.START){
                clear();
                markError(result==WaveAccess.STOP?"请先结束当前语音":
                    result==WaveAccess.AMBIGUOUS?"语音键不唯一，未操作":"豆包未开放语音键，点「大按键」切换方式");
                return;
            }
        }
        // Arm the destination BEFORE the first recognition callback and retain it for this press.
        m.draftHost=link.slot;m.heldDraft=false;m.prepare();
        if(!active)return;
        if(source==DIRECT){
            final int token=attempt;
            m.directMic.down(ok->{
                if(token!=attempt||!active||source!=DIRECT)return;
                if(!ok){clear();invalidateTarget();markError(m.directMic.status());return;}
                observedStop=true;m.radioState();
                if(releasing)directUp();
            });
        }else if(source==AUTO)m.ui.postDelayed(verify,160);
        m.pulse(1);
        m.radioState();
        // There is no recording deadline. Both modes retain the initiating user
        // action until release, explicit cancellation or loss of foreground.
        if(active)m.ui.postDelayed(ticker,1000);
    }
    void inspect(){
        if(!active||releasing)return;
        if(!eligible()||m.live!=link){abort();return;}
        observedStop=control(0)==WaveAccess.STOP;
        if(!observedStop)m.ui.postDelayed(verify,450);
        m.radioState();
    }
    void release(){
        if(!active||releasing)return;
        releasing=true;spokenMs=Math.max(0,SystemClock.uptimeMillis()-pressedAt);discard=cancelHint;
        m.ui.removeCallbacks(verify);
        deadline=SystemClock.uptimeMillis()+850;
        m.radioState();
        if(!eligible()||m.live!=link){abort();return;}
        if(source==TEXT){complete();return;}
        if(source==DIRECT){if(observedStop)directUp();return;}
        finishWhenReady();
    }
    void directUp(){
        if(stopRequested||!active)return;
        stopRequested=true;
        final int token=attempt;
        m.directMic.up(ok->{
            if(token!=attempt||!active||source!=DIRECT)return;
            if(!ok||!eligible()||m.live!=link){unsafeStop();return;}
            complete();
        });
    }
    void finishWhenReady(){
        if(!active||!releasing)return;
        if(!eligible()||m.live!=link){abort();return;}
        int result=control(stopRequested?0:WaveAccess.STOP);
        if(!stopRequested&&result==WaveAccess.STOP){
            stopRequested=true;deadline=SystemClock.uptimeMillis()+1600;
            m.ui.postDelayed(finish,65);return;
        }
        if(result==WaveAccess.START&&(observedStop||stopRequested)){complete();return;}
        if(result!=WaveAccess.REFUSED&&SystemClock.uptimeMillis()<deadline){
            m.ui.postDelayed(finish,90);return;
        }
        unsafeStop();
    }
    void complete(){
        if(!active)return;
        boolean cancel=discard;
        boolean gated=source==TEXT;
        clear();
        m.pulse(discard?4:2);
        if(tooShort&&!cancel){
            invalidateTarget();m.draftHost=-1;
            m.say("请等输入法开始听写再说话",false);
            m.directMic.scheduleCheck();return;
        }
        if(cancel){
            invalidateTarget();
            if(m.draft.length()>0)m.edit("");
            m.radioPaused=true;
            if(!gated)hideInput();
            m.say("已取消，本段未上屏。轻点恢复",false);
            m.radioState();return;
        }
        textWindow=true;
        m.ui.removeCallbacks(closeText);
        m.ui.postDelayed(closeText,gated?1250:4500);
        if(m.draft.length()>0&&m.autoEligible&&m.armed)m.scheduleText();
        else if(m.draft.length()==0)m.radio.feedback(gated?"等待听写结果。请确认已开启听写":"等待输入法返回文字",false);
        m.radioState();
    }
    void closeTextWindow(){
        textWindow=false;
        if(active||m.busy)return;
        if(m.draft.length()==0){
            invalidateTarget();m.draftHost=-1;
            if(m.radioMode()&&m.visible&&m.live!=null)m.radio.feedback("没有收到文字，请检查输入法语音状态",true);
        }else if(BaseInputConnection.getComposingSpanStart(m.draft.getText())>=0){
            invalidateTarget();m.radio.feedback("文字尚未确认，请校对后上屏",true);
        }
    }
    void consumed(){
        m.ui.removeCallbacks(closeText);
        textWindow=false;
    }
    void hideInput(){
        if(m.strip!=null)m.strip.release(false);
        if(m.draft.getWindowToken()!=null)
            m.getSystemService(InputMethodManager.class).hideSoftInputFromWindow(m.draft.getWindowToken(),0);
    }
    void unsafeStop(){
        clear();invalidateTarget();m.radioPaused=true;
        hideInput();markError("未确认输入法停录，请检查麦克风。已暂停上屏");
        if(m.visible&&m.hasWindowFocus())Toast.makeText(m,message,Toast.LENGTH_LONG).show();
    }
    void abort(){
        pointer=-1;fingerDown=false;
        boolean pending=textWindow;consumed();
        if(!active){
            if(pending&&!m.busy)invalidateTarget();
            return;
        }
        attempt++;
        if(source==DIRECT)m.directMic.cancel();
        if(source==AUTO&&!stopRequested&&eligible()&&m.live==link)control(WaveAccess.STOP);
        clear();invalidateTarget();m.radioPaused=true;
        if(source!=TEXT)hideInput();
        m.say("操作中断，未上屏。请检查麦克风",true);m.radioState();
    }
    boolean touch(MotionEvent e){
        int type=e.getActionMasked();
        if(m.tapping()){
            if((e.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0||e.getPointerCount()>1){
                if(tapActive())abort();return true;
            }
            return false; // Click on UP. A real second tap ends the held native key.
        }
        if(type==MotionEvent.ACTION_DOWN){
            if(active)return true;
            if(!idle()||!enabled()||direct()&&!m.directMic.verified)return false;
            if((e.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0)return true;
            pointer=e.getPointerId(0);fingerDown=true;begin();return true;
        }
        if(pointer<0)return false;
        if(type==MotionEvent.ACTION_CANCEL||type==MotionEvent.ACTION_POINTER_DOWN||
            (e.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0){abort();return true;}
        int index=e.findPointerIndex(pointer);
        if(index<0){abort();return true;}
        if(type==MotionEvent.ACTION_MOVE||type==MotionEvent.ACTION_UP){
            boolean now=e.getY(index)<-m.dp(18);
            if(active&&now!=cancelHint){
                cancelHint=now;m.pulse(now?4:0);m.radioState();
            }
        }
        if(type==MotionEvent.ACTION_UP){
            if(e.getPointerId(0)!=pointer){abort();return true;}
            pointer=-1;fingerDown=false;release();
        }
        return true;
    }
}

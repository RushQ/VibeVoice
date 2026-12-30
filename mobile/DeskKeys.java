package cn.neobuddy.input;

import android.os.SystemClock;
import android.view.*;
import android.widget.*;
import org.json.JSONObject;

/** The PC verifies each edit. A consumed receipt is never replayed, even on timeout. */
final class DeskKeys {
    private static final int NONE=0, SINGLE=1, RANGE=2, ALL=3, RESTORE=4, ENTER=5;
    private static final int MAX_WAITING=6;
    private static final int LIMIT=4096;
    final Main m;
    String proof="";
    int count,restorable;
    long until;
    Main.Link owner;
    boolean running,external,earlier;
    boolean mayPick(){
        return !m.field.visible&&m.live!=null&&m.live.cursor&&m.readyForInput()&&m.hasWindowFocus()&&!m.unknown&&!m.busy&&!running&&!m.speech.local()&&
            m.draft!=null&&m.draft.length()==0&&m.wave!=null&&!m.wave.active&&!m.wave.textWindow;
    }
    private int generation,flight,waiting,before;
    private long queuedUntil;
    private boolean unavailable,expired;
    final Runnable expire=this::onExpired;
    private void onExpired(){m.trail.clear();clear();expired=true;paint();m.radioState();}
    DeskKeys(Main host){m=host;}
    void paint(){
        if(m.editKeys!=null)m.editKeys.refresh();
        if(m.radio!=null&&m.radio.keys!=null)m.radio.keys.refresh();
    }
    private void forgetReceipt(){
        m.ui.removeCallbacks(expire);proof="";owner=null;count=restorable=0;until=0;
    }
    void clear(){
        generation++;floor=0;rebound=external=earlier=false;waiting=flight=before=0;queuedUntil=0;unavailable=expired=false;
        forgetReceipt();
    }
    void reset(){clear();paint();}
    void accept(JSONObject r){
        clear();install(r);
        unavailable=m.live!=null&&m.live.keys&&proof.isEmpty();
        paint();
    }
    private void install(JSONObject r){
        String token=r.optString("receipt","");
        int amount=r.optInt("remaining",0);
        int undo=m.live!=null&&m.live.restore?r.optInt("restorable",0):0;
        if(m.live==null||!m.live.keys||!m.readyForInput()||!token.matches("[a-fA-F0-9]{32}")||
           amount<0||amount>LIMIT||undo<0||undo>LIMIT-amount||amount+undo==0)return;
        owner=m.live;proof=token;count=amount;restorable=undo;
        until=SystemClock.elapsedRealtime()+89000;
        m.ui.postDelayed(expire,external?25000:89000);
        if(external)until=SystemClock.elapsedRealtime()+25000;
    }
    private boolean usable(){
        return m.readyForInput()&&owner!=null&&owner==m.live&&owner.keys&&!proof.isEmpty()&&
            SystemClock.elapsedRealtime()<until&&!running&&!m.busy&&!m.unknown&&m.draft!=null&&
            m.draft.length()==0&&m.wave!=null&&!m.wave.active&&!m.wave.textWindow;
    }
    int floor;
    boolean rebound;
    void restrictToPage(){
        floor=0;
        if(external||!m.speech.own()||count<=0)return;
        int available=EditPreview.boundaries(m.speech.mirror).length-1;
        floor=Math.max(0,count-available);
        if(floor>0&&!m.trail.current.replace('\u2028','\n').endsWith(m.speech.mirror))floor=count;
    }
    int available(){return Math.max(0,count-floor);}
    boolean ready(){return count>floor&&usable();}
    boolean canRestore(){return restorable>0&&usable()&&owner.restore;}
    private boolean composer(){return "gpt".equals(m.group);}
    String hint(){
        if(running)return flight==RESTORE?"正在恢复删除的文字":flight==ENTER?"等待电脑确认":"正在核对选区并删除";
        if(canRestore()&&count==0)return "已清空本次输入，右滑恢复 "+restorable+" 字";
        if(external&&ready())return "光标前 "+count+" 字  ·  左滑预览，上滑"+(earlier?"删这段":"全删");
        if(ready())return "可删 "+count+" 字  ·  ← 逐字  ↑ 全删"+(owner.restore?"  → 恢复":"");
        return help();
    }
    String help(){
        if(m.live==null)return "请先连接电脑";
        if(m.field.visible&&m.field.selection>0)return "先在电脑取消选区";
        if(m.field.visible&&m.speech.mirror.isEmpty()&&!canRestore())return "光标前没有文字";
        if(m.field.visible&&!usable()&&!running)return "当前输入框仅能预览，无法核对删除范围";
        if(!m.live.keys)return "请升级电脑接收端";
        if(m.unknown)return "上次结果未知，请先核对电脑";
        if(m.wave!=null&&(m.wave.active||m.wave.textWindow)||running||m.busy)return "等上屏完成、按钮亮起后再点";
        if(m.draft!=null&&m.draft.length()>0)return "还有手机草稿，请先填入电脑";
        if(canRestore()&&count==0)return "已删完，在删除键右滑恢复";
        if(mayPick())return "点删除退一字，按住可预览光标前的文字";
        if(expired)return "请重新核对电脑光标";
        if(unavailable)return "电脑未核对到原文，请在电脑操作";
        return "文字上屏后，亮起的按键才可用";
    }
    private boolean chainOpen(){
        return flight==SINGLE&&running&&m.busy&&m.readyForInput()&&m.hasWindowFocus()&&
            m.live!=null&&m.draft.length()==0&&!m.unknown&&!m.wave.active&&!m.wave.textWindow;
    }
    private void single(){
        if(chainOpen()){
            if(waiting<MAX_WAITING&&waiting+1<before){
                waiting++;queuedUntil=SystemClock.elapsedRealtime()+1800;paint();
            }else m.say(waiting+1>=before?"本次已没有更多字可删":"请等待电脑完成删除",false);
            return;
        }
        act(proof,false,1);
    }
    void act(String token,boolean enter,int n){
        dispatch(token,enter?ENTER:n==0?ALL:n==1?SINGLE:RANGE,n);
    }
    private void dispatch(String token,int action,int n){
        if(!m.hasWindowFocus()||m.wave==null||m.wave.active)return;
        final boolean undo=action==RESTORE,enter=action==ENTER;
        if(!enter&&!undo&&floor>0){
            if(n==0&&available()>0)n=available();
            if(n<=0||n>available())return;
        }
        if(enter&&external){m.say("仅支持修改电脑原文，无法代发已有文字",false);return;}
        if(!proof.equals(token)||!(undo?canRestore():ready())||n<0||n>count){
            m.say(undo&&!canRestore()?m.live!=null&&!m.live.restore?"电脑端升级后可恢复":"还没有可恢复的删除":help(),false);
            return;
        }
        final int current=generation;
        final boolean fromPhone=(!external||rebound)&&(m.speech.own()||undo&&m.speech.mirrorSlot==m.live.slot);
        final String cut=fromPhone&&!enter&&m.trail.size()==count?
            (undo?(m.trail.removed.isEmpty()?"":m.trail.removed.peek()):m.trail.current.substring(m.trail.cuts[n==0?0:count-n])):"";
        final Main.Link link=owner;
        final int amount=undo?restorable:n==0?count:n;
        final int expected=undo?count+amount:count-amount;
        final String op=undo?"restore":enter?"enter":"erase";
        if(action!=SINGLE)waiting=0;
        m.field.invalidate();before=count;flight=action;forgetReceipt();
        if(fromPhone&&!cut.isEmpty()){
            String delta=cut.replace('\u2028','\n'),body=m.speech.prefix();
            if(undo)m.speech.sliding=body+delta;
            else if(body.endsWith(delta))m.speech.sliding=body.substring(0,body.length()-delta.length());
        }
        running=true;m.busy=true;m.suspend();m.previous=false;m.armed=false;m.armIndex++;m.refreshBar();
        m.request(link,op,enter||undo?token:token+"/"+n,r->{
            if(m.live!=link)return;
            running=false;m.busy=false;flight=NONE;m.speech.sliding=null;
            if(current!=generation||!m.readyForInput()){
                waiting=0;m.refreshBar();return;
            }
            String code=r.optString("code","");
            boolean erased=!undo&&!enter&&code.equals("erased");
            boolean restored=undo&&code.equals("restored");
            boolean hit=erased||restored||enter&&("entered".equals(code)||"submitted".equals(code)||
                "steered".equals(code)||"queued".equals(code)||"sent".equals(code));
            if((erased||restored)&&r.optInt("remaining",-1)==expected&&!token.equals(r.optString("receipt",""))){
                install(r);m.trail.apply(undo,amount,expected);
            }else m.trail.clear();
            if(hit&&enter){m.field.visible=false;m.speech.forget();m.speech.deleted.clear();}
            if((erased||restored)&&fromPhone&&!cut.isEmpty()){
                m.speech.ackEdit(undo,cut.replace('\u2028','\n'));
            }
            m.pulse(hit?enter?3:2:4);
            // Drain only deliberate repeats of one-character taps. Each needs a fresh
            // receipt and the exact expected remainder. Nothing else is ever queued.
            if(erased&&action==SINGLE&&waiting>0&&ready()&&m.hasWindowFocus()&&
                SystemClock.elapsedRealtime()<queuedUntil&&m.live==link){
                waiting--;dispatch(proof,SINGLE,1);return;
            }
            waiting=0;
            if(!hit){expired=code.equals("expired");unavailable=code.equals("moved");}
            m.refreshBar();
            String note=code.equals("queued")?"已点排队，请看电脑队列":
                code.equals("steered")?"已点引导，请看当前对话":
                code.equals("submitted")||code.equals("sent")?"已点发送，请以电脑为准":
                code.equals("entered")?"已按回车，发送或换行由电脑决定":
                restored?"已恢复 "+amount+" 字"+(canRestore()?"，右滑继续恢复":""):
                erased?"已删除 "+amount+" 字"+(canRestore()?"，右滑恢复":""):
                code.equals("moved")?"光标或原文已变化，操作已取消":
                code.equals("uncertain")?"结果不确定，请先核对电脑":
                code.equals("expired")?"上次操作已过期，请重新核对光标":"当前输入框未执行，请检查电脑";
            m.say(note,!hit);
        });
    }

    final class Row extends LinearLayout {
        final Button enter,erase;
        final boolean radio;
        final int color,accent,bg;
        int pointer=-1,planned=-1,gesture=NONE,serial;
        float startX,startY;
        String token="";
        boolean dragged,wasCancel,repeat,deleteTouch;
        Row(boolean talk){
            super(m);radio=talk;setGravity(Gravity.CENTER_VERTICAL);setOrientation(HORIZONTAL);
            color=talk?RadioPanel.WHITE:m.INK;accent=talk?RadioPanel.ACCENT:m.ACCENT;
            bg=talk?0xff212c39:m.SURFACE;
            enter=create();erase=create();
            m.press(enter,bg,16,()->{if(cancelling())m.wave.cancelTap();else if(local())m.speech.confirm();else act(proof,true,0);});
            m.press(erase,bg,16,()->{if(local())m.speech.change(false,1);else if(!localUndo())single();});
            enter.setOnTouchListener((v,e)->press(e,false));
            erase.setOnTouchListener((v,e)->press(e,true));
            m.add(this,enter,0,-1,0,1);m.gap(this,10);m.add(this,erase,0,-1,0,1);
            refresh();
        }
        Button create(){
            Button b=m.button("",false,()->{});
            b.setFilterTouchesWhenObscured(true);b.setTextColor(color);m.pad(b,3,0);
            b.setAutoSizeTextTypeUniformWithConfiguration(11,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            return b;
        }
        boolean local(){return radio&&m.speech.local();}
        boolean localUndo(){return radio&&m.speech.history();}
        boolean localTouch;
        int pageRevision;
        boolean cancelling(){return radio&&m.wave!=null&&m.wave.tapActive()&&!m.wave.releasing;}
        void refresh(){
            boolean can=ready(),undo=canRestore(),cancel=cancelling(),canEnter=can&&!external;
            if((local()||localUndo())&&!cancel&&!m.wave.active&&!m.busy){
                boolean has=local();
                enter.setAlpha(has||canEnter?1f:.53f);
                enter.setText(has?"确认上屏":canEnter&&composer()?"回车发送":"回车");
                enter.setTextColor(has||canEnter?accent:color);
                m.ico(enter,has?"desktop":canEnter&&composer()?"send":"enter",has||canEnter?accent:color,19,6);
                enter.setContentDescription(has?"确认上屏，只填入新文字，不发送消息":"电脑回车");
                enter.setTooltipText(has?"确认后填入电脑输入框":"电脑回车");
                erase.setAlpha(1f);erase.setTextColor(color);
                if(pointer<0||!deleteTouch||!dragged){
                    erase.setText(has?"删除":"右滑恢复");
                    m.ico(erase,has?"backspace":"undo",accent,19,6);
                }
                erase.setTooltipText("左滑逐字删除，右滑恢复，上滑清空本段");
                erase.setContentDescription(has?"删除待上屏文字，左滑逐字删，右滑恢复，上滑清空":"右滑恢复待上屏草稿");
                return;
            }
            boolean deleting=running&&(flight==SINGLE||flight==ALL||flight==RANGE);
            enter.setAlpha(canEnter||cancel?1f:.53f);erase.setAlpha(can||undo||deleting||mayPick()?1f:.53f);
            int ink=canEnter||cancel?accent:color;
            enter.setTextColor(ink);
            enter.setText(cancel?"取消本次":running&&flight==ENTER?"处理中":canEnter&&composer()?"回车发送":radio?"回车":"电脑回车");
            m.ico(enter,cancel?"close":canEnter&&composer()?"send":"enter",ink,20,7);
            enter.setContentDescription(cancel?"取消本次听写，不上屏":can?composer()?"发送当前对话输入":"在电脑按一次回车，可能发送消息":"回车，"+help());
            if(pointer<0||!deleteTouch||!dragged){
                erase.setText(loading?"核对光标…":cancel?"听写中":deleting?waiting>0?"删除中 · "+(waiting+1):"删除中":
                    running&&flight==RESTORE?"恢复中":undo&&!can?"→ 右滑恢复":can?"删一字 · 余 "+available():radio?"删除":"电脑删除");
                m.ico(erase,cancel?"pulse":undo&&!can?"undo":"backspace",can||undo||mayPick()?accent:color,20,7);
                erase.setTextColor(color);
            }
            erase.setContentDescription(can?"可删除 "+count+" 个字，点按退一字，左滑逐字，上滑全删"+(undo?"，右滑恢复 "+restorable+" 字":""):undo?"右滑恢复 "+restorable+" 字":"删除，"+help());
            erase.setTooltipText("点按删一字，左滑逐字，上滑全删，右滑恢复");
            enter.setTooltipText(cancel?"取消听写":can?composer()?"提交已上屏的对话文字":"按一次回车，由电脑决定发送或换行":help());
        }
        boolean loading,released;
        float lastDx,lastDy;
        int turn;
        void load(){
            int id=++turn;
            Main.Link l=m.live;
            loading=true;released=false;m.busy=true;erase.setText("核对光标…");m.trail.clear();
            final int generationAtStart=generation;
            m.request(l,"preview","",r->{
                if(m.live!=l)return;
                m.busy=false;
                if(id!=turn){m.refreshBar();return;}
                loading=false;
                if(generation!=generationAtStart||!mayPick()||pointer<0){stop();m.refreshBar();return;}
                boolean early=released;
                String value=r.optString("preview","");
                if(!"preview".equals(r.optString("code"))||!m.trail.pick(l,value,r.optInt("remaining",-1))){
                    stop();m.refreshBar();m.pulse(4);m.say("请把电脑光标放在要删除的文字后面，取消选区后重试",true);return;
                }
                clear();external=true;earlier=r.optBoolean("earlier");install(r);
                if(radio&&m.speech.own()){
                    // A fresh, user-initiated caret probe may only shorten this page.
                    // The PC still treats it as external, so it can never send a message.
                    String own=m.speech.mirror,at=value.replace('\u2028','\n');
                    if(!at.endsWith(own)&&!own.endsWith(at)){
                        stop();clear();m.trail.clear();m.refreshBar();m.pulse(4);
                        m.say("光标文字不同，已取消。点完成可结束旧预览",true);return;
                    }
                    rebound=true;
                    floor=Math.max(0,count-(EditPreview.boundaries(own).length-1));
                }
                if(!ready()){stop();clear();m.trail.clear();m.refreshBar();return;}
                serial=generation;token=proof;m.group=r.optString("target",m.group);
                if(dragged)track(lastDx,lastDy);
                else if(!rebound)m.trail.preview(radio,erase,false,1,false);
                if(early)finishFinger(true);
                else refresh();
                m.refreshBar();
            });
        }
        void track(float dx,float dy){
            float ax=Math.abs(dx),ay=Math.abs(dy);
            int limit=localTouch?m.speech.count():ready()?available():0;
            int redo=localTouch?(localUndo()?EditPreview.boundaries(m.speech.deleted.peek()).length-1:0):canRestore()?restorable:0;
            if(dy>=m.dp(32)&&ay>=ax*.60f&&limit>0)preview(ALL,limit);
            else if(dy<=-m.dp(32)&&ay>=ax*.60f||dx<=-m.dp(12)&&ax>ay)preview(RESTORE,redo);
            else if(dx>=m.dp(10)&&dx>ay&&limit>0){
                int n=Math.min(limit,1+(int)((dx-m.dp(10))/Math.max(1,m.dp(14))));
                preview(RANGE,n);
            }else preview(NONE,0);
        }
        void stop(){
            turn++;loading=released=false;lastDx=lastDy=0;
            if(deleteTouch){m.trail.hide();m.speech.stopSlide();}localTouch=false;
            pointer=-1;planned=-1;gesture=NONE;token="";dragged=wasCancel=repeat=deleteTouch=false;
            if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(false);
            enter.setPressed(false);erase.setPressed(false);refresh();
        }
        @Override protected void onDetachedFromWindow(){stop();super.onDetachedFromWindow();}
        void preview(int mode,int amount){
            if(gesture==mode&&planned==amount)return;
            gesture=mode;planned=amount;
            String text=mode==RESTORE?amount>0?"→ 恢复 "+amount+" 字":"暂无可恢复":
                mode==ALL?(earlier?"↑ 删这段 ":"↑ 全删 ")+amount+" 字":mode==RANGE?"← 删 "+amount+" 字":"松手取消";
            erase.setText(text);erase.setTextColor(mode==NONE?color:accent);
            m.ico(erase,mode==RESTORE?"undo":mode==NONE?"close":"backspace",mode==NONE?color:accent,18,5);
            if(localTouch)m.speech.preview(mode==RESTORE,amount);
            else if(radio&&(!external||rebound)&&m.live!=null&&m.live.cursor&&m.trail.size()==count&&m.speech.mirrorSlot==m.live.slot){
                if(amount==0)m.speech.stopSlide();
                else if(mode==RESTORE&&!m.trail.removed.isEmpty())m.speech.show(m.speech.prefix()+m.trail.removed.peek().replace('\u2028','\n'));
                else if(mode!=RESTORE&&m.speech.own()){
                    int[] p=EditPreview.boundaries(m.speech.mirror);
                    if(amount<p.length)m.speech.show(m.speech.mirror.substring(0,p[p.length-1-amount]));
                }
            }else m.trail.preview(radio,erase,mode==RESTORE,amount,mode==ALL);
            m.pulse(mode==ALL?1:0);
        }
        boolean press(MotionEvent e,boolean removing){
            int event=e.getActionMasked();
            if(event==MotionEvent.ACTION_CANCEL||event==MotionEvent.ACTION_POINTER_DOWN||e.getPointerCount()!=1||
                (e.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0){stop();return true;}
            if(event==MotionEvent.ACTION_DOWN){
                if(pointer>=0){if(!released)stop();return true;}
                if(m.wave==null||m.wave.active&&(removing||!cancelling()))return true;
                repeat=removing&&chainOpen();
                if((m.busy||running)&&!repeat){m.say(help(),false);return true;}
                pointer=e.getPointerId(0);startX=e.getRawX();startY=e.getRawY();
                deleteTouch=removing;serial=generation;
                localTouch=local()||removing&&localUndo();pageRevision=m.speech.revision;
                token=usable()?proof:"";wasCancel=!removing&&cancelling();
                if(getParent()!=null)getParent().requestDisallowInterceptTouchEvent(true);
                (removing?erase:enter).setPressed(true);
                if(localTouch)return true;
                if(removing&&!repeat&&!usable()&&mayPick())load();
                else if(removing&&ready()&&(!radio||external&&!rebound||!m.live.cursor))m.trail.preview(radio,erase,false,1,false);
                return true;
            }
            if(pointer<0||serial!=generation||deleteTouch!=removing||e.getPointerId(0)!=pointer){stop();return true;}
            float dx=startX-e.getRawX(),dy=startY-e.getRawY(),ax=Math.abs(dx),ay=Math.abs(dy);
            if(!removing||repeat){
                if(ax>m.dp(16)||ay>m.dp(16)){stop();return true;}
            }else if(dragged||ax>=m.dp(10)||ay>=m.dp(12)){
                dragged=true;
                lastDx=dx;lastDy=dy;if(!loading)track(dx,dy);
            }
            if(event!=MotionEvent.ACTION_UP)return true;
            if(loading){released=true;erase.setPressed(false);return true;}
            return finishFinger(false);
        }
        boolean finishFinger(boolean early){
            boolean removing=deleteTouch,onPhone=localTouch;
            boolean cancel=wasCancel,again=repeat,slide=dragged;
            String captured=token;int n=planned,mode=gesture;
            stop();
            if(cancel){if(cancelling())m.wave.cancelTap();return true;}
            if(cancelling()||m.wave.active||!m.hasWindowFocus())return true;
            if(onPhone){
                if(pageRevision!=m.speech.revision||!m.speech.idle())return true;
                if(!removing){m.speech.confirm();return true;}
                if(!slide)m.speech.change(false,1);
                else if(mode==RESTORE&&n>0)m.speech.change(true,n);
                else if(mode==ALL||mode==RANGE)m.speech.change(false,n);
                return true;
            }
            if(again){if(chainOpen()||ready())single();return true;}
            if(!captured.equals(proof)||slide&&mode==NONE)return true;
            if(slide&&mode==RESTORE){
                if(n==0)m.say("还没有可恢复的删除",false);else dispatch(captured,RESTORE,0);return true;
            }
            if(early&&slide&&n>1&&ready()&&!rebound){
                String tail=m.trail.current.substring(m.trail.cuts[count-n]);
                m.confirm("删除光标前 "+n+" 字？",EditPreview.visible(tail),"确认删除",()->m.ui.postDelayed(()->{
                    if(ready()&&captured.equals(proof))dispatch(captured,mode,n);
                },180));
                return true;
            }
            if(slide&&n>1&&m.trail.size()!=count){m.say("未能核对选区，已取消本次删除",true);return true;}
            if(ready()&&!slide&&!removing)m.pulse(0);
            if(!removing)act(captured,true,0);
            else if(!slide)single();
            else dispatch(captured,mode,mode==ALL?0:n);
            return true;
        }
    }
}

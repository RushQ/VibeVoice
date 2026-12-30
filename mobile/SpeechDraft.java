package cn.neobuddy.input;

import java.util.ArrayDeque;

/** The IME edits only the last hypothesis. This page outlives individual presses.
 * Pending text never includes acknowledged text or text read from a desktop. */
final class SpeechDraft {
    final Main m;
    SpeechDraft(Main host){m=host;}
    String pending="",mirror="",sliding;
    int slot=-1,mirrorSlot=-1,revision;
    long duration;
    int source;
    boolean uncertain,sending;
    int[] cuts={0};
    final ArrayDeque<String> deleted=new ArrayDeque<>();
    boolean review(){return m.pref.getBoolean("reviewFirst",false);}
    boolean local(){return !pending.isEmpty();}
    boolean history(){return !deleted.isEmpty();}
    boolean staging(){return review()||local();}
    boolean idle(){return !m.busy&&m.wave!=null&&!m.wave.active&&!m.wave.textWindow&&m.draft.length()==0&&m.readyForInput();}
    boolean own(){return m.live!=null&&mirrorSlot==m.live.slot&&!mirror.isEmpty()&&(m.field.visible||!m.on("nohistory")&&!m.on("hideRecent"));}
    String prefix(){return own()?mirror:"";}
    String visible(){return (sliding!=null?sliding:prefix()+pending)+m.field.after();}
    String liveText(String input){return prefix()+pending+input+(m.field.visible?m.field.tail.substring(m.field.selection):"");}
    int count(){return cuts.length-1;}
    void set(String value){
        pending=value;cuts=EditPreview.boundaries(value);sliding=null;revision++;
    }
    void changed(){
        m.vault.changed(!local()&&m.draft.length()==0);m.refreshBar();
    }
    void restore(String value,int host){
        set(value);slot=host;uncertain=true;
    }
    void detach(){
        sliding=null;
        if(sending)uncertain=true;
        sending=false;
        if(m.on("nohistory")||m.on("hideRecent")||m.live==null||!m.live.cursor)forget();
    }
    void forget(){mirror="";mirrorSlot=-1;sliding=null;m.field.dropTail();}
    void fresh(){
        if(!idle()||local())return;
        m.desktopKeys.reset();m.trail.clear();forget();deleted.clear();
        m.previous=m.armed=false;m.armIndex++;m.suspend();m.radio.clearReport();m.refreshBar();
    }
    void choose(){
        if(!idle())return;
        Main.Sheet s=m.new Sheet("上屏方式");
        s.choice("先预览","多次说话合成一份草稿，点「确认上屏」才填入电脑。",review(),()->mode(true));
        s.choice("同步上屏","每段结束只追加新字，手机保留全文。删除和恢复联动电脑。",!review(),()->mode(false));
        if(local())s.text("切换后已有草稿仍需确认。上屏和回车发送分开操作。");
        if(m.live!=null&&m.live.mirror)s.toggle("desktop","跟随电脑输入框","反向同步电脑改动。文档只显示光标前片段。","fieldSync",()->{m.field.stop();m.field.start();});
        else if(m.live!=null)s.text("跟随电脑输入框需要电脑接收端 3.11.0 或更新版本。");
        if(own()&&!local()&&!m.field.enabled())s.go("check","结束这条预览","仅清除手机预览，电脑原文保留。",this::fresh);
        s.show();
    }
    void mode(boolean first){
        m.pref.edit().putBoolean("reviewFirst",first).apply();m.radio.clearReport();m.refreshBar();
    }
    static String normalize(String s){
        return s.replace("\r\n"," ").replace('\r',' ').replace('\n',' ').replace('\t',' ').replace('\u2028',' ').replace('\u2029',' ');
    }
    // Only final committed text reaches here. A cancellation never touches earlier words.
    void collect(){
        String raw=m.draft.getText().toString(),value;
        try{value=normalize(m.correct(raw));}
        catch(IllegalArgumentException bad){m.say("请到编辑听写校对这一段",true);return;}
        if(value.trim().isEmpty()){m.say("这一段没有可用文字",true);return;}
        if(!local()){slot=m.live.slot;duration=0;uncertain=false;}
        if(slot!=m.live.slot)uncertain=true;
        source=m.tapping()?1:0;duration+=Math.max(0,m.wave.spokenMs);
        boolean newline=m.on("breakHold")&&!m.tapping();
        set(pending+value+(newline?"\n":""));deleted.clear();
        m.wave.consumed();m.suspend();m.armed=m.ready=m.previous=false;m.armIndex++;
        m.undo.clear();m.redo.clear();m.edit("");m.vault.changed(true);
        m.pulse(1);m.refreshBar();
    }
    void confirm(){
        if(!idle()||!local()||!m.hasWindowFocus())return;
        if(m.live==null){m.say("连接后可确认上屏",false);return;}
        if(uncertain||slot!=m.live.slot){
            final Main.Link l=m.live;final int rev=revision;
            m.confirm("填入"+Main.labels[l.slot]+"？","已恢复草稿、切换电脑或上次结果不确定。请先核对电脑，避免重复输入。","确认填入",()->{
                m.ui.postDelayed(()->{
                    if(m.live==l&&revision==rev&&idle()&&m.hasWindowFocus()){slot=l.slot;uncertain=false;submit();}
                },180);
            });
        }else submit();
    }
    void submit(){
        m.armed=false;m.expectedScene="";m.send(false,false,true);
    }
    void done(String text,boolean verified){
        if(m.live==null)return;
        if(m.field.visible&&m.field.selection>0){m.field.tail=m.field.tail.substring(m.field.selection);m.field.selection=0;}
        if(!m.field.visible&&(m.on("nohistory")||m.on("hideRecent")))forget();
        else {
            String prior=prefix();
            // Keep only our own words. A desktop receipt may include older unrelated text.
            String combined=prior+text;
            String proof=m.trail.current.replace('\u2028','\n');
            mirror=verified&&proof.endsWith(text)&&!combined.endsWith(proof)&&!proof.endsWith(combined)
                ?text:combined;
            mirrorSlot=m.live.slot;
        }
        if(sending){
            sending=false;set("");deleted.clear();uncertain=false;slot=-1;duration=0;
            m.vault.changed(m.draft.length()==0);
        }
    }
    void ackEdit(boolean undo,String part){
        if(m.live==null||mirrorSlot!=m.live.slot)return;
        if(undo)mirror+=part;
        else if(mirror.endsWith(part))mirror=mirror.substring(0,mirror.length()-part.length());
        else forget();
    }
    void show(String words){
        sliding=words;
        LiveTranscript t=m.radio.transcript;
        t.following=true;t.dragging=false;
        t.rest(t.label,visible());t.tail();
    }
    void stopSlide(){if(sliding!=null){sliding=null;m.radioState();}}
    void preview(boolean undo,int n){
        if(n<=0){stopSlide();return;}
        show(prefix()+(undo?pending+deleted.peek():pending.substring(0,cuts[count()-n])));
    }
    void change(boolean undo,int n){
        stopSlide();
        if(!idle())return;
        if(undo){
            if(!history())return;
            set(pending+deleted.pop());
        }else{
            if(n<=0||n>count())return;
            int to=cuts[count()-n];deleted.push(pending.substring(to));
            set(pending.substring(0,to));
        }
        m.pulse(0);m.radio.clearReport();changed();
    }
}

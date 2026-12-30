package cn.neobuddy.input;

import org.json.JSONObject;
import android.os.SystemClock;

/** Transient copy of the focused control. Never assigned to the IME, vault or history. */
final class FieldSync {
    final Main m;
    FieldSync(Main owner){m=owner;}
    String stamp="",tail="";
    int selection,epoch,revision;
    boolean visible,near,requesting;
    long last;
    final Runnable tick=this::poll;
    boolean enabled(){return m.live!=null&&m.live.mirror&&m.on("fieldSync")&&m.radioMode();}
    boolean allowed(){return enabled()&&m.readyForInput()&&m.hasWindowFocus()&&!m.isDestroyed()&&!m.changingToEdit;}
    boolean idle(){return !m.busy&&!m.desktopKeys.running&&m.wave!=null&&!m.wave.releasing&&!m.wave.textWindow&&
        m.radio!=null&&m.radio.keys!=null&&m.radio.keys.pointer<0&&m.speech.sliding==null&&(m.wave.active||m.draft.length()==0);}
    void schedule(int delay){
        m.ui.removeCallbacks(tick);
        if(allowed())m.ui.postDelayed(tick,delay);
    }
    void start(){if(enabled())schedule(80);}
    void invalidate(){stamp="";epoch++;requesting=false;schedule(125);}
    void stop(){
        m.ui.removeCallbacks(tick);epoch++;requesting=false;stamp="";
        if(visible){clear();m.radioState();}
    }
    void dropTail(){tail="";selection=0;revision++;}
    void clear(){
        visible=near=false;stamp="";last=0;dropTail();m.speech.forget();
        m.trail.clear();m.desktopKeys.clear();m.previous=false;
    }
    void poll(){
        if(!allowed()){stop();return;}
        if(requesting)return;
        if(!idle()){schedule(200);return;}
        final Main.Link owner=m.live;
        final int id=++epoch,rev=m.revision,attempt=m.wave.attempt;
        requesting=true;
        String known=visible&&(!m.desktopKeys.proof.isEmpty()||m.speech.mirror.isEmpty()||selection!=0)?stamp:"";
        m.request(owner,"follow",known,r->{
            if(id!=epoch||owner!=m.live)return;
            requesting=false;
            if(!allowed()){stop();return;}
            if(!idle()||!m.wave.active&&rev!=m.revision||attempt!=m.wave.attempt){stamp="";schedule(190);return;}
            apply(r);
            schedule(!visible?620:m.wave.active?490:near?570:315);
        });
    }
    void apply(JSONObject r){
        String code=r.optString("code","");
        long now=SystemClock.elapsedRealtime();
        if("same".equals(code)&&visible&&stamp.equals(r.optString("stamp"))){last=now;return;}
        if("wait".equals(code)&&now-last<1200)return;
        String body=r.optString("body","");
        int from=r.optInt("start",-1),to=r.optInt("end",-1);
        String kind=r.optString("kind"),version=r.optString("stamp");
        if(!"field".equals(code)||!("full".equals(kind)||"near".equals(kind))||!version.matches("[A-Fa-f0-9]{32}")||
            from<0||to<from||to>body.length()||body.length()>4096||"near".equals(kind)&&body.length()>384){
            if(visible||m.speech.own()){clear();m.refreshBar();}
            return;
        }
        String prefix=body.substring(0,from);
        int[] cuts=EditPreview.boundaries(prefix);
        int allowed=r.optInt("remaining",-1);
        boolean bounded=allowed>=0&&allowed<cuts.length&&allowed<=4096;
        String suffix=bounded?prefix.substring(cuts[cuts.length-1-allowed]):"";
        boolean sameProof=bounded&&!m.desktopKeys.proof.isEmpty()&&m.desktopKeys.proof.equals(r.optString("receipt"))&&
            suffix.equals(m.trail.current)&&m.trail.owner==m.live;
        boolean changed=!visible||!prefix.equals(m.speech.mirror)||!body.substring(from).equals(tail)||selection!=to-from;
        stamp=version;visible=true;near="near".equals(kind);last=now;
        tail=body.substring(from);selection=to-from;
        m.speech.mirror=prefix;m.speech.mirrorSlot=m.live.slot;
        m.group=r.optString("target",m.group);
        if(!sameProof){
            m.trail.clear();m.desktopKeys.clear();
            if(selection==0&&bounded){
                m.trail.set(suffix);m.trail.owner=m.live;
                m.desktopKeys.accept(r);
                if(!m.desktopKeys.proof.isEmpty()&&r.optBoolean("external")){
                    m.desktopKeys.external=true;m.desktopKeys.rebound=true;
                }
            }
        }
        m.desktopKeys.earlier=near||!tail.isEmpty()||allowed<cuts.length-1;
        if(changed){revision++;m.radio.transcript.following=true;}
        m.refreshBar();
    }
    String after(){return visible?tail:"";}
    String hint(){
        if(selection>0)return "选中 "+selection+" 字 · 取消选区后可删";
        if(near)return "光标前片段";
        if(!m.speech.mirror.isEmpty()&&!m.desktopKeys.ready())return "已同步 · 仅预览";
        if(!tail.isEmpty())return "跟随光标";
        return "已同步";
    }
}

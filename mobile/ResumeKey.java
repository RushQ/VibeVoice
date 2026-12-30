package cn.neobuddy.input;
import java.util.UUID;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;

/** A frontmost, empty page may ask its approved computer to restore its own
 * session. The one-use ticket is also checked over the authorized USB link. */
final class ResumeKey {
    final Main m;
    File file;
    int nonce;
    boolean pending;
    String state="";
    long last;
    final Runnable timeout=this::cancel;
    final Runnable retry=()->attempt(false);
    ResumeKey(Main page){m=page;}
    boolean safe(){
        return m.readyForInput()&&m.hasWindowFocus()&&!m.screenLocked()&&m.radioMode()&&
            m.live!=null&&m.live.startup&&!m.directMic.running()&&!m.busy&&!m.wave.active&&
            !m.unknown&&!m.speech.local()&&m.draft.length()==0&&!m.changingToEdit;
    }
    void cancel(){
        m.ui.removeCallbacks(timeout);m.ui.removeCallbacks(retry);
        pending=false;nonce++;
        try{if(file!=null)file.delete();}catch(Exception ignored){}
        file=null;
    }
    void schedule(){
        m.ui.removeCallbacks(retry);
        if(!m.directMic.running()&&m.on("bootKey")&&m.pref.getInt("pttMode",0)==WaveHold.DIRECT)
            m.ui.postDelayed(retry,900);
    }
    void attempt(boolean explicit){
        if(!safe()||pending)return;
        if(!explicit&&(!m.on("bootKey")||m.pref.getInt("pttMode",0)!=WaveHold.DIRECT))return;
        long now=android.os.SystemClock.elapsedRealtime();
        if(last>0&&now-last<8800){
            if(explicit)m.say("正在等待电脑，请保持接线并解锁",false);
            m.ui.postDelayed(retry,9300-(now-last));return;
        }
        cancel();last=now;
        final int gen=nonce;final Main.Link link=m.live;
        String token=UUID.randomUUID().toString().replace("-","");
        try{
            File dir=m.getExternalFilesDir(null);if(dir==null)throw new java.io.IOException();
            file=new File(dir,"resume.once");
            try(FileOutputStream out=new FileOutputStream(file)){out.write(token.getBytes(StandardCharsets.US_ASCII));}
        }catch(Exception problem){cancel();m.say("请用电脑的「启动对讲机大键」恢复",true);return;}
        pending=true;m.ui.postDelayed(timeout,5700);
        if(explicit)m.say("正在检查数据线与本机授权",false);
        m.request(link,"resumeKey",token,r->{
            if(gen!=nonce||m.live!=link)return;
            String code=r.optString("code","");
            if("starting".equals(code))return;
            cancel();
            state=code.equals("update")?"请更新电脑上的大键启动器":code.equals("helper")?"请先配置电脑大键启动器":
                code.equals("waiting")?"请保持解锁并停在本页":"接上已授权电脑的数据线即可恢复大键";
            if(explicit)m.say(state,false);
            m.radioState();
            if(safe()&&m.on("bootKey")&&!code.equals("helper")&&!code.equals("update"))m.ui.postDelayed(retry,11500);
        });
    }
}

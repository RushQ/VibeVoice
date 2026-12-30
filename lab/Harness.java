package cn.neobuddy.input;

import android.os.*;
import org.json.JSONObject;

/** Standalone emulator only, no Bluetooth or computer. Count actions without logging text. */
public final class Harness extends Main {
    int delivery,deskN,nonce;java.util.ArrayDeque<Integer> cuts=new java.util.ArrayDeque<>();
    @Override void start(int requested,boolean adding){
        if(!visible||draft==null||live!=null)return;
        live=new Link(1);live.release="3.7";live.keys=live.restore=live.blocks=true;live.version=3;group="note";
        state.setText("家庭电脑 · 仿真");
        syncService();refreshBar();keyboard();
    }
    @Override void request(Link l,String op,String value,Done done){
        if(!"ping".equals(op))android.util.Log.i("TalkLab","op="+op+" size="+value.length());
        if("put".equals(op))delivery++;
        ui.postDelayed(()->{
            if(l!=live)return;
            try{
                String code="arm".equals(op)?"ready":"put".equals(op)?"put":"enter".equals(op)?"entered":"erase".equals(op)?"erased":"ok";
                JSONObject msg=new JSONObject().put("code",code).put("target","note").put("ms",25);
                if("put".equals(op)){deskN=value.codePointCount(0,value.length());cuts.clear();}
                if("erase".equals(op)){int n=Integer.parseInt(value.substring(33));if(n==0)n=deskN;cuts.push(n);deskN-=n;}
                if("restore".equals(op)&&!cuts.isEmpty()){deskN+=cuts.pop();msg.put("code","restored");}
                if("put".equals(op)||"erase".equals(op)||"restore".equals(op))
                    msg.put("receipt",String.format(java.util.Locale.ROOT,"%032x",++nonce)).put("remaining",deskN).put("restorable",cuts.isEmpty()?0:cuts.peek());
                done.run(msg);
            }
            catch(Exception e){throw new RuntimeException(e);}
        },25);
    }
}

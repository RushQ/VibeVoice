package cn.neobuddy.input;

import java.nio.charset.StandardCharsets;
import org.json.JSONObject;

/** The encrypted recovery copy is never armed or replayed on its own. */
final class DraftVault {
    final Main m;
    PrivateLog log;
    boolean scheduled,dirty,blocked,restoring;
    final Runnable persist=this::flush;
    DraftVault(Main owner){m=owner;}
    void open(){
        log=m.openDraft();if(log==null||!m.on("draftSave"))return;
        try{
            byte[] data=Main.saves.submit(log::load).get();if(data==null)return;
            JSONObject row=new JSONObject(new String(data,StandardCharsets.UTF_8));
            String page=row.optString("pending","");
            if(!page.isEmpty())m.speech.restore(page,row.optInt("pendingSlot",-1));
            String saved=row.getString("text");if(saved.isEmpty()){m.refreshBar();return;}
            int host=row.optInt("slot",-1);restoring=true;
            m.draftHost=host>=0&&host<Main.labels.length?host:-1;
            m.edit(saved);m.heldDraft=m.unknown=true;m.suspend();m.armed=false;m.refreshBar();
            m.say("已恢复未发草稿，核对后再填入电脑",false);
        }catch(Exception e){blocked=true;m.say("草稿副本暂时打不开，已保留原文件",true);}
        finally{restoring=false;}
    }
    void toggle(){
        blocked=false;m.ui.removeCallbacks(persist);scheduled=false;
        if(log==null)return;
        if(m.on("draftSave")){dirty=true;flush();}
        else{dirty=false;Main.saves.execute(()->{try{log.wipe();}catch(Exception e){alert();}});}
    }
    void changed(boolean empty){
        if(restoring||log==null||blocked||!m.on("draftSave"))return;
        dirty=true;
        if(empty){flush();return;}
        if(!scheduled){scheduled=true;m.ui.postDelayed(persist,280);}
    }
    void alert(){
        m.ui.post(()->{
            if(!m.isDestroyed()){dirty=true;m.say("草稿保护失败，请保留当前页面并检查本机存储",true);}
        });
    }
    void flush(){
        m.ui.removeCallbacks(persist);scheduled=false;
        if(!dirty||restoring||log==null||blocked||!m.on("draftSave"))return;
        dirty=false;
        String text=m.draft.getText().toString(),page=m.speech.pending;
        int slot=m.draftHost,host=m.speech.slot;
        Main.saves.execute(()->{
            try{
                if(text.isEmpty()&&page.isEmpty()){ log.file.delete(); if(log.file.getBaseFile().exists())throw new java.io.IOException(); }
                else log.save(new JSONObject().put("text",text).put("slot",slot).put("pending",page).put("pendingSlot",host).toString().getBytes(StandardCharsets.UTF_8));
            }catch(Exception e){alert();}
        });
    }
}

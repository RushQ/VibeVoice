package cn.neobuddy.input;

import android.icu.text.BreakIterator;
import android.os.SystemClock;
import java.util.ArrayList;
import java.util.Locale;
import org.json.JSONObject;

/** Bound each Bluetooth frame, not the length of a spoken session. A continuation
 * is accepted by the desktop only at the end of the last verified insertion. */
final class LongSpeech {
    static ArrayList<String> split(String s,int cap){
        ArrayList<String> parts=new ArrayList<>();
        if(s.length()<=cap){parts.add(s);return parts;}
        BreakIterator chars=BreakIterator.getCharacterInstance(Locale.ROOT);chars.setText(s);
        int from=0;
        while(from<s.length()){
            int end=Math.min(s.length(),from+cap);
            if(end<s.length()){
                int cut=end;
                while(cut>from+cap*2/3&&"。？！；!?\n，,.".indexOf(s.charAt(cut-1))<0)cut--;
                if(cut>from+cap*2/3)end=cut;
                if(!chars.isBoundary(end))end=chars.preceding(end);
                if(end<=from)throw new IllegalArgumentException("cluster");
            }
            parts.add(s.substring(from,end));from=end;
        }
        return parts;
    }
    final Main m;
    final Main.Link link;
    final int revision;
    final long started;
    final ArrayList<String> parts;
    final Main.Done done;
    int index;
    final boolean trailing,paragraphs;
    final ArrayList<Boolean> lines=new ArrayList<>();
    final StringBuilder written=new StringBuilder();
    String wrap="ok";
    LongSpeech(Main owner,String value,Main.Done callback){this(owner,value,callback,false);}
    LongSpeech(Main owner,String value,Main.Done callback,boolean multiline){
        m=owner;trailing=m.deliveringLine;link=m.live;revision=m.revision;started=SystemClock.elapsedRealtime();
        paragraphs=multiline;done=callback;
        if(!paragraphs)parts=split(value,1050);
        else {
            parts=new ArrayList<>();
            int from=0;
            while(from<value.length()){
                int end=value.indexOf('\n',from);boolean br=end>=0;
                if(!br)end=value.length();
                String row=value.substring(from,end);
                if(row.trim().isEmpty())throw new IllegalArgumentException("empty paragraph");
                ArrayList<String> chunks=split(row,1050);
                for(int i=0;i<chunks.size();i++){
                    parts.add(chunks.get(i));lines.add(br&&i==chunks.size()-1);
                }
                from=end+1;
            }
        }
    }
    void next(String receipt){
        if(m.live!=link)return;
        if(!m.readyForInput()||!m.hasWindowFocus()||m.revision!=revision||!m.busy||
            index>0&&!receipt.matches("[0-9a-fA-F]{32}")){
            finish(new JSONObject(),index>0?"partial":"focus");return;
        }
        String text=parts.get(index);m.deliveringLine=paragraphs?lines.get(index):trailing&&index==parts.size()-1;
        m.say("正在填入长段落  "+(index+1)+" / "+parts.size(),false);
        m.request(link,index==0?"put":"more",index==0?text:receipt+text,r->{
            String code=r.optString("code","");
            if(!"put".equals(code)){
                finish(r,index>0?"partial":code);return;
            }
            if(paragraphs){
                written.append(text);
                if(lines.get(index)){
                    String result=r.optString("wrap","unverified");
                    if("ok".equals(result)||"issued".equals(result))written.append('\n');
                    if(!"ok".equals(result))wrap=result;
                }
            }
            if(++index==parts.size()){finish(r,"put");return;}
            next(r.optString("receipt",""));
        });
    }
    void finish(JSONObject r,String code){
        try{if(paragraphs)r.put("written",written.toString()).put("wrap",wrap);
            r.put("code",code).put("ms",SystemClock.elapsedRealtime()-started);}
        catch(Exception ignored){}
        done.run(r);
    }
}

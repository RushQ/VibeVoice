package cn.neobuddy.input;
import android.icu.text.BreakIterator;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import java.util.*;

/** Only text previously acknowledged on this connection. No clipboard or desktop reads. */
final class EditPreview {
    final Main m;
    final ArrayDeque<String> removed=new ArrayDeque<>();
    Main.Link owner;
    String current="";
    int[] cuts={0};
    LinearLayout card;
    TextView summary,text;
    EditPreview(Main host){m=host;}
    void hide(){
        if(card!=null&&card.getParent() instanceof ViewGroup)((ViewGroup)card.getParent()).removeView(card);
        card=null;summary=text=null;
    }
    void clear(){hide();owner=null;current="";cuts=new int[]{0};removed.clear();}
    static int[] boundaries(String value){
        BreakIterator it=BreakIterator.getCharacterInstance(Locale.ROOT);it.setText(value);
        int[] pos=new int[value.length()+1];int n=0;
        for(int i=it.first();i!=BreakIterator.DONE;i=it.next())pos[n++]=i;
        return Arrays.copyOf(pos,n);
    }
    int size(){return cuts.length-1;}
    void set(String s){current=s;cuts=boundaries(s);}
    void put(Main.Link l,String raw,int count,boolean newline){
        String s=raw.replace("\r\n"," ").replaceAll("[\\r\\n\\t\\u2028\\u2029]"," ")+(newline?(l.cursor?"\n":"\u2028"):"");
        putLines(l,s,count);
    }
    void putLines(Main.Link l,String s,int count){
        String old=owner==l?current:"";
        clear();if(count<=0)return;
        owner=l;set(s);
        if(size()<count&&!old.isEmpty())set(old+s);
        if(size()<count){clear();return;}
        if(size()>count)set(current.substring(cuts[size()-count]));
    }
    boolean pick(Main.Link l,String preview,int count){
        clear();
        if(preview.length()>768||count<=0||count>256)return false;
        set(preview);
        if(size()!=count){clear();return false;}
        owner=l;return true;
    }
    void apply(boolean restore,int amount,int remain){
        if(owner!=m.live||amount<1){clear();return;}
        if(restore){
            if(removed.isEmpty()||size()+amount!=remain){clear();return;}
            set(current+removed.pop());
        }else{
            if(size()-amount!=remain){clear();return;}
            removed.push(current.substring(cuts[remain]));
            set(current.substring(0,cuts[remain]));
        }
        if(size()!=remain)clear();
    }
    static String visible(String s){return s.replace('\n','↵').replace('\u2028','↵').replace(' ','·');}
    void preview(boolean radio,Button anchor,boolean undo,int n,boolean all){
        if(n<=0){hide();return;}
        if(card==null){
            card=m.column();card.setBackground(m.box(0xff202832,18));card.setGravity(Gravity.CENTER_VERTICAL);
            m.pad(card,14,6);card.setElevation(m.dp(4));
            summary=m.line("",13,RadioPanel.SUB,true);
            text=m.label("",20,RadioPanel.WHITE,false);text.setMaxLines(2);text.setEllipsize(TextUtils.TruncateAt.END);
            text.setAutoSizeTextTypeUniformWithConfiguration(12,21,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            m.add(card,summary,-1,m.dp(22),0,0);m.add(card,text,-1,0,0,1);
            if(radio)m.radio.stage.addView(card,new FrameLayout.LayoutParams(-1,-1));
            else {
                int[] base=new int[2],pos=new int[2];m.page.getLocationOnScreen(base);anchor.getLocationOnScreen(pos);
                FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,m.dp(104));
                lp.setMargins(m.dp(10),Math.max(0,pos[1]-base[1]-m.dp(112)),m.dp(10),0);m.page.addView(card,lp);
            }
        }
        int accent=undo?RadioPanel.OK:0xffff9488;
        summary.setTextColor(RadioPanel.SUB);summary.setText("松手"+(undo?"恢复":all&&!m.desktopKeys.earlier?"全删":"删除")+" "+n+" 字    ·    滑回原处取消");
        boolean known=owner==m.live&&size()==m.desktopKeys.count;
        if(!known||undo&&removed.isEmpty()||!undo&&n>size()){
            text.setText("无法预览原文，请核对电脑");return;
        }
        int split=undo?size():size()-n;
        String left=visible(current.substring(cuts[Math.max(0,split-16)],cuts[split]));
        String right=undo?removed.peek():current.substring(cuts[split]);
        if(n>20){
            int[] r=undo?boundaries(right):cuts;int start=undo?0:split;
            if(r.length>start+20)right=right.substring(0,r[start+12]-r[start])+"…"+right.substring(r[r.length-8]-r[start]);
        }
        SpannableStringBuilder b=new SpannableStringBuilder((split>16?"…":"")+left+"▏");
        int at=b.length();b.append(visible(right));
        b.setSpan(new ForegroundColorSpan(accent),at,b.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        if(!undo)b.setSpan(new StrikethroughSpan(),at,b.length(),Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        text.setText(b);
    }
}

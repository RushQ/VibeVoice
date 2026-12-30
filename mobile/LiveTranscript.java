package cn.neobuddy.input;

import android.os.SystemClock;
import android.graphics.*;
import android.text.*;
import android.text.style.*;
import android.view.*;
import android.widget.*;
import java.util.Locale;

/** Read-only view of the current Editable. The IME owns its composing region.
 * Revisions replace the current hypothesis and are never appended twice. */
final class LiveTranscript extends LinearLayout {
    final Main m;
    final SpokenLines lines=new SpokenLines();
    final LinearLayout bar;
    final SpeechSignal signal;
    final ImageView expand;
    int drawnField=-1,caret=-1;
    final Paint caretPen=new Paint(Paint.ANTI_ALIAS_FLAG);
    final TextView status,detail,body,mode,clear;
    float downX,downY;
    boolean canSwipe,swiping;
    final ScrollView view;
    boolean following=true,dragging;
    int revision=-1,amount,shape=-1,attempt=-1;
    String label="";
    boolean active,warning,review;
    String prior="";
    LiveTranscript(Main host){
        super(host);m=host;
        setOrientation(VERTICAL);setBackground(m.box(0xff191f28,21));
        setSaveEnabled(false);setImportantForAutofill(IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
        bar=m.row();signal=new SpeechSignal(m);
        m.add(bar,signal,m.dp(22),-1,0,0);status=m.line("",13,RadioPanel.SUB,true);
        status.setGravity(Gravity.START|Gravity.CENTER_VERTICAL);
        status.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        detail=m.line("",13,RadioPanel.SUB,false);
        detail.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        detail.setOnClickListener(v->{dragging=false;following=true;updateDetail();tail();});
        detail.setMinWidth(m.dp(39));detail.setPadding(0,0,m.dp(10),0);
        m.add(bar,status,0,-1,0,1);m.add(bar,detail,-2,-1,0,0);
        clear=m.line("清空",13,RadioPanel.SUB,false);
        clear.setGravity(Gravity.CENTER);
        m.press(clear,0,8,()->{
            if(!m.speech.idle())return;
            if(m.speech.local())m.speech.change(false,m.speech.count());
            else m.speech.fresh();
        });
        mode=m.line("",13,RadioPanel.WHITE,false);mode.setGravity(Gravity.CENTER);
        m.press(mode,0,8,m.speech::choose);
        m.add(bar,clear,m.dp(46),-1,0,0);m.add(bar,mode,m.dp(70),-1,0,0);
        expand=m.icon("expandPreview",RadioPanel.SUB,18);expandState(false);
        m.press(expand,0,12,()->m.radio.expandPreview());
        m.add(bar,expand,m.dp(37),-1,0,0);
        m.add(this,bar,-1,m.dp(32),0,0);
        body=new TextView(m){
            @Override protected void onDraw(Canvas c){
                super.onDraw(c);
                Layout l=getLayout();
                if(l==null||caret<0||caret>length()||!m.field.visible||m.field.selection!=0||m.speech.sliding!=null)return;
                int line=l.getLineForOffset(caret);
                float x=Math.max(1,Math.min(getWidth()-m.dp(2),getTotalPaddingLeft()+l.getPrimaryHorizontal(caret)));
                int top=getExtendedPaddingTop()+l.getLineTop(line),bottom=getExtendedPaddingTop()+l.getLineBottom(line);
                caretPen.setColor(active?RadioPanel.ACCENT:0xff83caff);caretPen.setStrokeWidth(Math.max(2,m.dp(2)));
                c.drawLine(x,top+m.dp(2),x,Math.max(top+2,bottom-m.dp(3)),caretPen);
            }
        };
        body.setTextColor(RadioPanel.WHITE);body.setTextSize(18);body.setIncludeFontPadding(false);
        body.setPadding(m.dp(1),m.dp(3),m.dp(3),m.dp(3));
        body.setGravity(Gravity.START|Gravity.TOP);body.setHorizontallyScrolling(false);
        body.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        body.setSaveEnabled(false);body.setFocusable(false);body.setTextIsSelectable(false);
        body.setHintTextColor(0xffadb1ba);
        view=new ScrollView(m);view.setFocusable(false);view.setOverScrollMode(OVER_SCROLL_NEVER);
        view.addView(body,new ScrollView.LayoutParams(-1,-2));
        view.setVerticalScrollBarEnabled(true);view.setVerticalFadingEdgeEnabled(false);
        m.add(this,view,-1,0,0,1);
        view.setOnTouchListener((v,e)->{
            int action=e.getActionMasked();
            if(action==MotionEvent.ACTION_DOWN){
                if((e.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0){canSwipe=swiping=false;return false;}
                downX=e.getRawX();downY=e.getRawY();swiping=false;dragging=true;
                canSwipe=m.speech.idle()&&(m.speech.local()||m.speech.history()||
                    (!m.desktopKeys.external||m.desktopKeys.rebound)&&(m.desktopKeys.ready()||m.desktopKeys.canRestore()));
            }
            if(!swiping&&(e.getPointerCount()!=1||(e.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0))canSwipe=false;
            if(canSwipe&&!swiping&&action==MotionEvent.ACTION_MOVE){
                float x=Math.abs(e.getRawX()-downX),y=Math.abs(e.getRawY()-downY);
                if(y>m.dp(9)&&y>=x)canSwipe=false;
                else if(x>=m.dp(12)&&x>y*1.4f){
                    swiping=true;dragging=false;
                    swipeEvent(MotionEvent.ACTION_DOWN,downX);
                }
            }
            if(swiping){
                boolean end=action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL||e.getPointerCount()!=1||
                    (e.getFlags()&MotionEvent.FLAG_WINDOW_IS_OBSCURED)!=0;
                swipeEvent(end&&action!=MotionEvent.ACTION_UP?MotionEvent.ACTION_CANCEL:action,e.getRawX());
                if(end){canSwipe=swiping=false;dragging=false;}
                return true;
            }
            if(action==MotionEvent.ACTION_UP||action==MotionEvent.ACTION_CANCEL){
                dragging=false;following=nearEnd();updateDetail();
            }
            return false;
        });
        view.setOnScrollChangeListener((v,x,y,ox,oy)->{
            if(dragging||!following){
                boolean next=nearEnd();
                if(following!=next){following=next;updateDetail();}
            }
        });
        // Scroll after text layout. Never take focus from the real dictation field.
        body.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot)tail();});
        view.addOnLayoutChangeListener((v,l,t,r,b,ol,ot,or,ob)->{if(b-t!=ob-ot)tail();});
        setVisibility(VISIBLE);
    }
    void swipeEvent(int type,float x){
        long now=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(now,now,type,x,downY,0);
        try{m.radio.keys.press(event,true);}finally{event.recycle();}
    }
    void expandState(boolean enlarged){
        String caption=enlarged?"还原预览":"放大预览";
        expand.setContentDescription(caption);expand.setTooltipText(caption);
        expand.setImageDrawable(m.art(enlarged?"compactPreview":"expandPreview",enlarged?RadioPanel.ACCENT:RadioPanel.SUB,18));
    }
    void actions(){
        boolean local=m.speech.local(),busy=m.busy||m.wave.active||m.wave.textWindow||m.draft.length()>0;
        clear.setVisibility(!busy&&(local||!m.field.enabled()&&m.speech.own())?VISIBLE:GONE);
        clear.setText(local?"清空":"完成");
        clear.setContentDescription(local?"清空待上屏草稿，右滑可恢复":"结束这条手机预览，保留电脑原文");
        mode.setText(m.speech.review()?"先预览":"同步上屏");
        mode.setCompoundDrawablesRelative(null,null,m.art("chev",RadioPanel.SUB,13),null);
        mode.setContentDescription(mode.getText()+"，点按切换上屏方式");
        mode.setVisibility(busy?GONE:VISIBLE);
        expand.setVisibility(busy?INVISIBLE:VISIBLE);
    }
    boolean nearEnd(){return body.getHeight()-view.getHeight()-view.getScrollY()<=m.dp(8);}
    void tail(){
        if(!following||dragging)return;
        Layout l=body.getLayout();
        int edge=body.getHeight();
        if(l!=null&&caret>=0&&caret<=l.getText().length()&&caret<l.getText().length()){
            int line=l.getLineForOffset(caret);
            edge=Math.min(edge,l.getLineBottom(line)+m.dp(10)+view.getHeight()/4);
        }
        view.scrollTo(0,Math.max(0,edge-view.getHeight()));
    }
    void content(String text,int inputStart,int inputEnd){
        SpannableStringBuilder b=new SpannableStringBuilder(text);
        boolean cursor=m.field.visible&&m.foreground&&m.speech.sliding==null;
        caret=cursor?Math.min(text.length(),inputEnd>=0?inputEnd:m.speech.prefix().length()+m.speech.pending.length()):-1;
        if(inputEnd>inputStart&&inputStart>=0&&inputEnd<=text.length())
            b.setSpan(new ForegroundColorSpan(0xff9af4ca),inputStart,inputEnd,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        else if(cursor&&m.field.selection>0&&caret+m.field.selection<=text.length())
            b.setSpan(new BackgroundColorSpan(0x774275c1),caret,caret+m.field.selection,Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        body.setText(b);body.post(this::tail);
    }
    void updateDetail(){
        detail.setText(following?(amount==0?"":amount+" 字"):"回到最新 ↓");
        detail.setTextColor(following?RadioPanel.SUB:RadioPanel.ACCENT);
        detail.setClickable(!following);
    }
    void reset(){
        revision=-1;attempt=-1;amount=0;following=true;dragging=false;
        caret=-1;lines.clear();body.setText("");body.setHint("");view.scrollTo(0,0);
    }
    void rest(String title,String confirmed){
        active=false;warning=false;label=title;
        if(!review||!prior.equals(confirmed)||drawnField!=m.field.revision){
            reset();review=true;prior=confirmed;drawnField=m.field.revision;
            content(confirmed,-1,-1);amount=confirmed.codePointCount(0,confirmed.length());
            updateDetail();tail();
        }
        tick();
    }
    void show(String title,boolean error){
        if(review||attempt!=m.wave.attempt){reset();attempt=m.wave.attempt;}
        review=false;prior="";
        if(getVisibility()!=VISIBLE)setVisibility(VISIBLE);
        active=m.wave.active;warning=error;label=title;
        if(revision!=m.revision||drawnField!=m.field.revision){
            revision=m.revision;drawnField=m.field.revision;
            String raw=m.draft.getText().toString();
            lines.observe(raw,SystemClock.elapsedRealtime());
            String page=m.speech.liveText(raw);
            amount=page.codePointCount(0,page.length());
            String partial=lines.render(raw);int start=m.speech.prefix().length()+m.speech.pending.length();
            content(m.speech.liveText(partial),start,start+partial.length());
            if(amount==0){following=true;view.scrollTo(0,0);}
            updateDetail();
        }
        tick();
    }
    void tick(){
        if(getVisibility()!=VISIBLE)return;
        long sec=m.wave.seconds();
        String time=sec<3600?String.format(Locale.ROOT,"%02d:%02d",sec/60,sec%60):
            String.format(Locale.ROOT,"%d:%02d:%02d",sec/3600,(sec/60)%60,sec%60);
        boolean listen=active&&!warning&&!m.wave.releasing;
        boolean processing=!listen&&!warning&&(m.busy||m.wave.releasing||m.wave.textWindow||m.autoEligible&&m.draft.length()>0);
        boolean issue=warning||m.radio!=null&&m.radio.error||label.contains("待核对")||label.contains("待确认");
        int phase=issue?SpeechSignal.ISSUE:listen?SpeechSignal.LISTEN:processing?SpeechSignal.WAIT:
            m.field.visible||label.startsWith("已")?SpeechSignal.OK:SpeechSignal.IDLE;
        signal.setPhase(phase);
        status.setTextColor(phase==SpeechSignal.LISTEN?RadioPanel.ACCENT:phase==SpeechSignal.WAIT?0xff91ccff:
            issue?0xffffc183:RadioPanel.SUB);
        String next=label+(listen?"   "+time:"");
        if(!next.contentEquals(status.getText()))status.setText(next);
        status.setContentDescription(next);
    }
    @Override protected void onMeasure(int w,int h){
        int height=MeasureSpec.getSize(h);
        int next=height<m.dp(48)?0:height<m.dp(90)?1:height<m.dp(142)?2:3;
        if(next!=shape){
            shape=next;
            int side=next>1?14:10;
            setPadding(m.dp(side),m.dp(next<=1?0:4),m.dp(side),m.dp(next<=1?1:next==2?6:10));
            bar.setVisibility(VISIBLE);m.fit(bar,next<=1?23:36,0);
            status.setTextSize(next<=1?12:13);detail.setTextSize(next<=1?11:12);
            body.setTextSize(next<=1?15:next==2?17:19);
            body.setLineSpacing(m.dp(next<=1?2:next==2?4:6),1f);
        }
        super.onMeasure(w,h);
    }
}

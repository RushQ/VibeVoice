package cn.neobuddy.input;

import android.graphics.*;
import android.os.Build;
import android.view.*;
import android.widget.*;
import java.util.*;

/**
 * Keep the IME at its real size, with the real space key visible at the foot of the page.
 * Opaque panels are owned by this activity only. No drawing-over-apps permission and
 * no synthetic touches through a panel. Losing focus immediately removes them.
 */
@SuppressWarnings("deprecation")
final class TalkPanel {
    final Main m;
    final ArrayList<View> windows=new ArrayList<>();
    final Rect opening=new Rect();
    FrameLayout top;
    TextView left,right;
    boolean mounted,warming;
    int lastWidth,lastHeight;
    String lastPackage="";
    Rect lastKey;
    final Runnable finishWarm=this::endWarm;
    void endWarm(){if(warming){hide();m.radioState();}}
    void prepare(){
        if(mounted||Build.VERSION.SDK_INT<30||!m.directMic.available()||!m.strip.preferred()||
           !m.visible||!m.radioMode()||!m.hasWindowFocus()||m.isInMultiWindowMode()||m.wave.active||
           m.directMic.spot.waiting||m.directMic.spot.guide!=null||m.page.getWidth()==0||m.draft.length()>0)return;
        int w=m.page.getWidth(),h=m.page.getHeight();
        if(h<m.dp(650)||w>=h||m.page.getApplicationWindowToken()==null)return;
        // The temporary layout never dispatches input. The real target is still resolved
        // from the live keyboard every single time, independently from this visual cache.
        int x=w/2,y=h-m.dp(80);
        Rect preview=lastKey!=null&&w==lastWidth&&h==lastHeight&&lastPackage.equals(m.imePackage)?
            lastKey:new Rect(x-m.dp(58),y-m.dp(24),x+m.dp(58),y+m.dp(24));
        if(mount(preview,true))m.ui.postDelayed(finishWarm,3200);
    }
    void reveal(){
        if(!warming)return;
        m.ui.removeCallbacks(finishWarm);
        warming=false;
    }
    int areaHeight;
    TalkPanel(Main page){m=page;}
    void add(View v,int x,int y,int w,int h){
        if(w<=0||h<=0)throw new IllegalArgumentException();
        WindowManager.LayoutParams p=new WindowManager.LayoutParams(w,h,WindowManager.LayoutParams.TYPE_APPLICATION_PANEL,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE|WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL|
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN|WindowManager.LayoutParams.FLAG_SPLIT_TOUCH,PixelFormat.OPAQUE);
        p.token=m.page.getApplicationWindowToken();p.setTitle("VibeVoice · 单手输入");
        p.gravity=Gravity.TOP|Gravity.LEFT;p.x=x;p.y=y;
        p.windowAnimations=0;p.softInputMode=WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING;
        if(Build.VERSION.SDK_INT>=30)p.setFitInsetsTypes(0);
        v.setBackgroundColor(RadioPanel.PAPER);
        v.setOnApplyWindowInsetsListener((view,in)->WindowInsets.CONSUMED);
        m.getWindowManager().addView(v,p);windows.add(v);
    }
    FrameLayout side(boolean first,int w,int h){
        FrameLayout pad=new FrameLayout(m);
        Button key=m.button("",false,()->{});
        key.setTextColor(RadioPanel.WHITE);m.pad(key,2,0);key.setGravity(Gravity.CENTER);
        key.setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        m.press(key,RadioPanel.PLATE,16,()->{
            if(m.wave.active||m.busy)return;
            if(first){
                if(m.draft.length()>0)m.send(false);
                else m.usage.show();
            }else m.strip.change(false);
        });
        key.setOnLongClickListener(v->{if(!m.wave.active&&!m.busy)m.waveSetup();return true;});
        int margin=Math.min(m.dp(10),w/9);
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(w-2*margin,Math.min(m.dp(48),h),Gravity.CENTER);
        pad.addView(key,lp);
        if(first)left=key;else right=key;
        return pad;
    }
    void labels(){
        if(left==null||right==null)return;
        boolean text=m.draft.length()>0&&!m.wave.active;
        left.setText(text?"上屏":"统计");
        m.ico(left,text?"enter":"stats",RadioPanel.WHITE,15,5);
        right.setText("展开键盘");m.ico(right,"grid",RadioPanel.WHITE,15,4);
    }
    boolean visible(Rect nativeKey){
        return !mounted||opening.contains(nativeKey.centerX(),nativeKey.centerY());
    }
    boolean show(Rect hit){
        if(Build.VERSION.SDK_INT<30||!m.strip.preferred()||!m.directMic.available()||!m.radioMode()||
            !m.visible||!m.hasWindowFocus()||!m.radio.ime||m.wave.active||m.isInMultiWindowMode())return false;
        lastKey=new Rect(hit);lastWidth=m.page.getWidth();lastHeight=m.page.getHeight();lastPackage=m.imePackage;
        if(mounted&&visible(hit)&&Math.abs(opening.centerX()-hit.centerX())<=m.dp(2)&&Math.abs(opening.centerY()-hit.centerY())<=m.dp(2)){
            reveal();return true;
        }
        return mount(hit,false);
    }
    boolean mount(Rect hit,boolean prepare){
        hide();
        if(m.radio.getParent()!=m.page)return false;
        int sw=m.page.getWidth(),sh=m.page.getHeight();
        int cx=hit.centerX(),cy=hit.centerY();
        int px=Math.min(hit.width()/2-m.dp(1),m.dp(80));
        int py=Math.min(hit.height()/2-m.dp(1),m.dp(31));
        int l=cx-px,t=cy-py,r=cx+px,b=cy+py;
        int topInset=m.page.getPaddingTop();
        if(px<m.dp(12)||py<m.dp(8)||l<m.dp(77)||sw-r<m.dp(88)||t-topInset<m.dp(440)||b>=sh)return false;
        opening.set(l,t,r,b);
        int row=Math.max(m.dp(45),b-t);
        int start=t-(row-b+t)/2,end=start+row;
        if(end>=sh||start<topInset+m.dp(440))return false;
        areaHeight=start-topInset;
        try{
            mounted=true;warming=prepare;
            top=new FrameLayout(m);top.setClickable(true);
            m.page.removeView(m.radio);top.addView(m.radio,new FrameLayout.LayoutParams(-1,-1));
            add(top,0,topInset,sw,areaHeight);
            add(side(true,l,row),0,start,l,row);
            add(side(false,sw-r,row),r,start,sw-r,row);
            if(t>start)add(new View(m),l,start,r-l,t-start);
            if(end>b)add(new View(m),l,b,r-l,end-b);
            if(sh>end)add(new View(m),0,end,sw,sh-end);
            labels();m.radio.requestLayout();
            top.post(()->{
                if(!mounted||top==null)return;
                int[] xy=new int[2];top.getLocationOnScreen(xy);
                if(Math.abs(xy[1]-topInset)>m.dp(2)||Math.abs(top.getHeight()-areaHeight)>m.dp(3)){
                    hide();m.strip.failed=true;m.radioState();
                }
            });
            return true;
        }catch(RuntimeException e){hide();return false;}
    }
    void hide(){
        if(!mounted&&windows.isEmpty())return;
        m.ui.removeCallbacks(finishWarm);warming=false;
        mounted=false;opening.setEmpty();
        if(top!=null&&m.radio!=null&&m.radio.getParent()==top)top.removeView(m.radio);
        for(int i=windows.size()-1;i>=0;i--){
            try{m.getWindowManager().removeViewImmediate(windows.get(i));}catch(RuntimeException ignored){}
        }
        windows.clear();top=null;left=right=null;
        if(m.radio!=null&&m.radio.getParent()==null&&m.page!=null&&!m.isDestroyed())
            m.page.addView(m.radio,new FrameLayout.LayoutParams(-1,-1));
        if(m.radio!=null)m.radio.requestLayout();
    }
}

package cn.neobuddy.input;

import android.view.View;
import android.graphics.*;
import android.os.SystemClock;

/** A visual phase indicator only. The input method owns audio and its level. */
final class SpeechSignal extends View {
    static final int IDLE=0,LISTEN=1,WAIT=2,OK=3,ISSUE=4;
    final Paint pen=new Paint(Paint.ANTI_ALIAS_FLAG);
    int state;
    SpeechSignal(Main host){super(host);setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);}
    void setPhase(int next){if(state!=next){state=next;invalidate();}}
    @Override protected void onDraw(Canvas c){
        float d=getResources().getDisplayMetrics().density,mid=getHeight()*.5f,x=8*d;
        boolean animated=android.animation.ValueAnimator.areAnimatorsEnabled();
        long now=animated?SystemClock.uptimeMillis():200;
        pen.setStrokeCap(Paint.Cap.ROUND);pen.setStyle(Paint.Style.STROKE);pen.setStrokeWidth(1.9f*d);
        if(state==LISTEN){
            pen.setColor(RadioPanel.ACCENT);
            for(int i=0;i<5;i++){
                float k=(float)(.5+.5*Math.sin((now%940)*Math.PI*2/940-i*1.41));
                float v=d*(1.15f+(5.6f-Math.abs(i-2)*1.38f)*k),a=x+(i-2)*3.2f*d;
                c.drawLine(a,mid-v,a,mid+v,pen);
            }
        }else if(state==WAIT){
            float r=5.8f*d;
            pen.setColor(0x4453bcff);c.drawCircle(x,mid,r,pen);
            pen.setColor(0xff83caff);c.drawArc(x-r,mid-r,x+r,mid+r,360*(now%920)/920f,115,false,pen);
        }else if(state==OK){
            pen.setColor(RadioPanel.ACCENT);
            c.drawLine(x-5*d,mid,x-1.5f*d,mid+3.4f*d,pen);
            c.drawLine(x-1.5f*d,mid+3.4f*d,x+5.5f*d,mid-4*d,pen);
        }else{
            pen.setStyle(Paint.Style.FILL);pen.setColor(state==ISSUE?0xffffbd73:0xff8995a7);
            c.drawCircle(x,mid,3.1f*d,pen);
        }
        if(animated&&(state==WAIT||state==LISTEN)&&isShown())postInvalidateDelayed(38);
    }
}

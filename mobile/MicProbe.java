package cn.neobuddy.input;

import android.app.UiAutomation;
import android.accessibilityservice.AccessibilityServiceInfo;
import android.graphics.Rect;
import android.os.Bundle;
import android.view.accessibility.*;
import java.util.*;

/** Local SDK diagnostic for our own screen. No screenshots, text, clipboard, or editing actions. */
final class MicProbe {
    int count=0,buttons=0,found=0,unknown=0;
    int rowStart=Integer.MAX_VALUE;
    final StringBuilder report=new StringBuilder();
    void inspect(AccessibilityNodeInfo n, int depth){
        if(n==null||depth>24||count++>=240||n.isPassword()||n.isEditable()||
            !WaveAccess.IME.equals(String.valueOf(n.getPackageName())))return;
        String id=WaveAccess.resource(n);
        if(WaveAccess.exclude(id))return;
        Rect b=new Rect();n.getBoundsInScreen(b);

        boolean click=WaveAccess.clickAction(n);
        boolean hold=n.isLongClickable();
        String name=WaveAccess.label(n.getContentDescription());
        int kind=WaveAccess.kind(id,name);
        if(kind==0&&click&&name.isEmpty())kind=WaveAccess.kind(id,WaveAccess.label(n.getText()));
        boolean space=click&&(name.contains("空格")||name.toLowerCase(Locale.ROOT).contains("space"));
        if(click&&name.isEmpty())space=WaveAccess.label(n.getText()).contains("空格");
        if(click||hold)buttons++;
        if(kind!=WaveAccess.MISSING)found++;
        if(id.isEmpty())unknown++;
        // Only resource names from the microphone toolbar, not user-entered labels.
        if(report.length()<2300&&!b.isEmpty()&&(depth==0||kind!=0||space||b.width()>180&&(click||hold)||id.equals("native_candidate_bar")||id.contains("keyboard_view"))){
            String clean=id.matches("[a-zA-Z0-9_]{1,55}")?id:"-";
            report.append("\n").append(depth).append(" ").append(clean).append(" ").append(b.toShortString())
                .append(" kind=").append(kind).append(" ").append(click?'C':'-').append(hold?'L':'-')
                .append(space?"Space":name.isEmpty()?"":name.contains("语音")?"Voice":name.contains("说话")?"Talk":"Desc"+name.length())
                .append(n.isVisibleToUser()?'V':'-').append(n.isEnabled()?'E':'-');
        }
        for(int i=0;i<n.getChildCount()&&count<240;i++)inspect(n.getChild(i),depth+1);
    }
    Bundle collect(UiAutomation ui){
        Bundle b=new Bundle();
        if(ui==null){b.putString("state","test API unavailable");return b;}
        AccessibilityServiceInfo opts=ui.getServiceInfo();
        if(opts!=null){
            opts.flags|=AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS|AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS|AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS;
            ui.setServiceInfo(opts);
        }
        android.os.SystemClock.sleep(180);
        List<AccessibilityWindowInfo> windows=ui.getWindows();
        for(int i=0;i<4;i++){
            boolean seen=false;
            for(AccessibilityWindowInfo w:windows)if(w.getType()==AccessibilityWindowInfo.TYPE_INPUT_METHOD)seen=true;
            if(seen)break;
            android.os.SystemClock.sleep(120);windows=ui.getWindows();
        }
        boolean own=false;
        for(AccessibilityWindowInfo w:windows){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION||!w.isFocused())continue;
            AccessibilityNodeInfo n=w.getRoot();if(n==null)continue;
            String pkg=String.valueOf(n.getPackageName());
            own=pkg.equals("cn.neobuddy.input")||pkg.equals("cn.neobuddy.lab")||pkg.equals("cn.neobuddy.talk");
        }
        if(!own){b.putString("state","no receiver screen");return b;}
        for(AccessibilityWindowInfo w:windows){
            if(w.getType()!=AccessibilityWindowInfo.TYPE_INPUT_METHOD)continue;
            Rect r=new Rect();w.getBoundsInScreen(r);
            rowStart=r.top;report.append("IME ").append(r.toShortString());inspect(w.getRoot(),0);
        }
        b.putString("state","nodes="+count+", actionable="+buttons+", voice="+found+", anonymous="+unknown);
        b.putString("toolbar",report.toString());return b;
    }
}

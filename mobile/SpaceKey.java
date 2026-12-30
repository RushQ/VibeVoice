package cn.neobuddy.input;

import android.app.UiAutomation;
import android.graphics.Rect;
import android.os.*;
import android.view.accessibility.*;
import java.util.*;

/**
 * A named space key or a visually confirmed hold key in the selected IME.
 * Never inspect application text, capture a screen, guess
 * a position, or dispatch a tap via the toolbar (long press = toolbar edit).
 */
@SuppressWarnings("deprecation")
final class SpaceKey {
    final Rect ime;
    final float scale;
    final boolean preview;
    final String inputPackage;
    final Rect windowBounds=new Rect();
    Rect hit,calibrated;
    String failure="";
    int window=-1,count;
    SpaceKey(Rect ime,float scale,boolean preview,String inputPackage){
        this.inputPackage=inputPackage;
        this.ime=new Rect(ime);this.scale=scale;this.preview=preview;
    }
    int dp(float value){return Math.round(value*scale);}
    static boolean named(CharSequence raw){
        if(raw==null||raw.length()>90)return false;
        String name=raw.toString().trim().toLowerCase(Locale.ROOT);
        if(name.contains("发送")||name.contains("删除")||name.contains("粘贴")||name.contains("设置")||name.contains("翻译"))return false;
        if(name.contains("切换")||name.contains("语言")||name.contains("移动光标")||name.contains("switch language"))return false;
        name=name.replace('，',',').replace(" ","").replace("。","");
        return name.equals("按住说话")||name.equals("长按说话")||name.equals("长按语音")||name.equals("长按开始语音输入")||
            name.equals("按住讲话")||name.equals("按住语音")||name.equals("0,按住说话")||name.equals("0,长按语音输入")||
            name.equals("holdtospeak")||name.equals("长按语音输入")||name.equals("按住语音输入")||name.equals("holdtotalk")||
            name.startsWith("长按空格")||name.startsWith("空格")||name.equals("space")||name.startsWith("space,")||name.startsWith("spacebar");
    }
    boolean shape(Rect r){
        int width=windowBounds.width();
        return r.width()>=dp(42)&&r.width()<width*.82f&&r.height()>=dp(21)&&r.height()<dp(104)&&
            windowBounds.contains(r.centerX(),r.centerY())&&r.centerX()>windowBounds.left+width*.18f&&
            r.centerX()<windowBounds.left+width*.82f&&r.centerY()>windowBounds.top+windowBounds.height()*.48f;
    }
    void read(AccessibilityNodeInfo n,int depth){
        if(n==null)return;
        try{
            if(depth>28||++count>280){failure="键盘布局不兼容";return;}
            if(!inputPackage.equals(String.valueOf(n.getPackageName()))||n.isEditable()||n.isPassword())return;
            String id=WaveAccess.resource(n);
            if(id.isEmpty()&&n.getViewIdResourceName()!=null&&n.getViewIdResourceName().startsWith(inputPackage+":id/"))
                id=n.getViewIdResourceName().substring(inputPackage.length()+4).toLowerCase(Locale.ROOT);
            if(WaveAccess.exclude(id)||id.equals("native_candidate_bar")||id.contains("toolbar"))return;
            Rect r=new Rect();n.getBoundsInScreen(r);
            boolean label=named(n.getContentDescription())||id.equals("space")||id.equals("space_key")||id.equals("key_space")||id.equals("spacebar")||id.equals("btn_space")||
                id.equals("space_key_view")||id.equals("keyboard_space")||id.equals("key_spacebar")||id.equals("key_space_bar")||
                id.equals("space_button")||id.equals("btn_spacebar")||id.equals("hold_to_talk");
            if(n.isEnabled()&&shape(r)&&label&&(n.isLongClickable()||WaveAccess.clickAction(n))){
                if(hit!=null&&!hit.equals(r)){failure="有多个空格键，请切回普通布局";return;}
                hit=r;
            }
            for(int i=0;i<n.getChildCount()&&failure.isEmpty();i++)read(n.getChild(i),depth+1);
        }finally{if(Build.VERSION.SDK_INT<33)n.recycle();}
    }
    static boolean ours(AccessibilityWindowInfo w,String pkg){
        if(!w.isFocused()||w.getType()!=AccessibilityWindowInfo.TYPE_APPLICATION)return false;
        AccessibilityNodeInfo root=w.getRoot();
        if(root==null)return false;
        try{return pkg.equals(String.valueOf(root.getPackageName()));}
        finally{if(Build.VERSION.SDK_INT<33)root.recycle();}
    }
    void find(UiAutomation ui,String pkg){
        if(Build.VERSION.SDK_INT>=33)ui.clearCache();
        List<AccessibilityWindowInfo> wins=ui.getWindows();
        boolean own=false;
        try{
            for(AccessibilityWindowInfo w:wins){
                if(Build.VERSION.SDK_INT>=33&&w.getDisplayId()!=0)continue;
                if(ours(w,pkg))own=true;
                if(w.getType()!=AccessibilityWindowInfo.TYPE_INPUT_METHOD)continue;
                Rect frame=new Rect();w.getBoundsInScreen(frame);
                android.util.Log.i("TalkKey",(preview?"check":"hold")+" IME "+frame.toShortString()+" expected "+ime.toShortString());
                if(!Rect.intersects(frame,ime)||Math.abs(frame.top-ime.top)>dp(10)||
                    Math.abs(frame.left-ime.left)>dp(5)||Math.abs(frame.width()-ime.width())>dp(10))continue;
                AccessibilityNodeInfo root=w.getRoot();
                if(root==null)continue;
                if(!inputPackage.equals(String.valueOf(root.getPackageName()))){
                    if(Build.VERSION.SDK_INT<33)root.recycle();continue;
                }
                if(window>=0){failure="发现多个输入法窗口";return;}
                window=w.getId();windowBounds.set(frame);
                if(calibrated!=null){
                    if(Build.VERSION.SDK_INT<33)root.recycle();
                    if(!VoiceSpot.safe(ime,calibrated.centerX(),calibrated.centerY(),scale)||!frame.contains(calibrated)){
                        failure="键盘大小已变化，请重新定位";return;
                    }
                    hit=new Rect(calibrated);
                }else read(root,0);
            }
            if(!own){failure="请回到对讲机页面";return;}
            if(window<0){failure="请等键盘就绪再按";return;}
            if(hit==null&&failure.isEmpty())failure="请点大键定位按住说话键";
            if(!preview&&hit!=null&&!ime.contains(hit.centerX(),hit.centerY()))failure="请展开键盘再试";
        }finally{if(Build.VERSION.SDK_INT<33)for(AccessibilityWindowInfo w:wins)w.recycle();}
    }
    boolean matches(UiAutomation ui,String pkg){
        if(hit==null||!failure.isEmpty()||window<0)return false;
        List<AccessibilityWindowInfo> wins=ui.getWindows();
        boolean same=false,focus=false;
        int level=-1;
        try{
            for(AccessibilityWindowInfo w:wins){
                if(Build.VERSION.SDK_INT>=33&&w.getDisplayId()!=0)continue;
                if(ours(w,pkg))focus=true;
                if(w.getId()!=window||w.getType()!=AccessibilityWindowInfo.TYPE_INPUT_METHOD)continue;
                Rect frame=new Rect();w.getBoundsInScreen(frame);
                same=frame.contains(hit.centerX(),hit.centerY())&&Math.abs(frame.top-ime.top)<dp(7);
                level=w.getLayer();
            }
            if(!same||!focus)return false;
            if(preview)return true;
            if(!ime.contains(hit.centerX(),hit.centerY()))return false;
            for(AccessibilityWindowInfo w:wins){
                if(Build.VERSION.SDK_INT>=33&&w.getDisplayId()!=0||w.getLayer()<=level||ours(w,pkg))continue;
                Rect bounds=new Rect();w.getBoundsInScreen(bounds);
                if(bounds.contains(hit.centerX(),hit.centerY()))return false;
            }
            return true;
        }finally{if(Build.VERSION.SDK_INT<33)for(AccessibilityWindowInfo w:wins)w.recycle();}
    }
}

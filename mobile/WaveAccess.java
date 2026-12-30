package cn.neobuddy.input;
import android.view.accessibility.*;
import java.util.*;

final class WaveAccess {
    static final String IME="com.bytedance.android.doubaoime";
    static final int MISSING=0,START=1,STOP=2,AMBIGUOUS=3,REFUSED=4;
    static String label(CharSequence value){
        if(value==null||value.length()>36)return "";
        return value.toString().replaceAll("[\\s，,。!！、·：:]","");
    }
    static boolean exclude(String id){
        return id.contains("clipboard")||id.contains("candidate_list")||id.contains("settings")||
            id.contains("send")||id.contains("phrase")||id.contains("editor_text")||id.contains("translate");
    }
    static int kind(String id,String name){
        if(id.contains("send")||id.contains("back")||id.contains("custom")||id.startsWith("item_voice")||
            name.contains("发送")||name.contains("删除")||name.contains("取消"))return MISSING;
        switch(name){
            case "结束语音":case "我说完了":case "结束语音输入":case "停止语音输入":
            case "点击结束":case "点击结束语音":case "点击停止录音":case "停止录音":
            case "点击键盘结束语音":case "点击键盘任意位置结束":case "结束录音":
            case "停止听写":case "停止语音":case "结束听写":case "点击结束录音":case "说完了":return STOP;
            case "语音转文字":case "点击说话":case "语音输入":case "麦克风":
            case "开始语音输入":case "点击语音输入":case "语音输入按钮":case "语音识别":case "开始听写":case "点击说话开始说话后点击键盘任意位置结束":return START;
        }
        if((name.isEmpty()||name.equals("语音")||name.equals("点击开始说话"))&&DirectMic.voiceId(id))return START;
        return MISSING;
    }
    static boolean allowed(AccessibilityNodeInfo n){
        return n!=null&&IME.equals(String.valueOf(n.getPackageName()))&&n.isEnabled()&&
            n.isVisibleToUser()&&!n.isEditable()&&!n.isPassword();
    }
    static String resource(AccessibilityNodeInfo n){
        String id=n.getViewIdResourceName();
        return id!=null&&id.startsWith(IME+":id/")?id.substring(id.lastIndexOf('/')+1):"";
    }
    static boolean clickAction(AccessibilityNodeInfo n){
        return n.getActionList().contains(AccessibilityNodeInfo.AccessibilityAction.ACTION_CLICK);
    }
}

package cn.neobuddy.input;

import android.app.*;
import android.content.*;
import android.os.*;
import java.util.concurrent.CountDownLatch;

/**
 * Optional, explicit one-process test session launched from an authorized Android SDK.
 * No persistent service, remote command channel, screenshots or general UI testing interface.
 */
public final class TalkTest extends Instrumentation {
    static volatile TalkTest current;
    boolean inspect;
    private final CountDownLatch finished=new CountDownLatch(1);
    @Override public void onCreate(Bundle values){
        super.onCreate(values);
        inspect=values!=null&&"check-ptt".equals(values.getString("session"));
        if(!inspect&&(values==null||!"local-ptt".equals(values.getString("session")))){
            finish(Activity.RESULT_CANCELED,new Bundle());return;
        }
        start();
    }
    @Override public void onStart(){
        Context context=getTargetContext();
        if(!context.getPackageName().equals(getContext().getPackageName())){finish(Activity.RESULT_CANCELED,new Bundle());return;}
        if(inspect){
            Bundle b=new Bundle();
            try{b=new MicProbe().collect(controls());}
            catch(RuntimeException e){b.putString("state",e.getClass().getSimpleName());}
            finish(Activity.RESULT_OK,b);return;
        }
        try{
            current=this;
            Intent open=context.getPackageManager().getLaunchIntentForPackage(context.getPackageName());
            if(open==null)throw new IllegalStateException();
            open.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            context.startActivity(open);
            finished.await();
        }catch(Exception ignored){}finally{
            current=null;
            finish(Activity.RESULT_OK,new Bundle());
        }
    }
    void end(){finished.countDown();}
    UiAutomation controls(){
        return getUiAutomation(UiAutomation.FLAG_DONT_SUPPRESS_ACCESSIBILITY_SERVICES);
    }
}

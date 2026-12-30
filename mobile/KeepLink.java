package cn.neobuddy.input;

import android.app.*;
import android.content.*;
import android.content.pm.ServiceInfo;
import android.os.*;

/** Keeps only an existing paired Bluetooth session alive. Never starts the mic or wakes the display. */
public final class KeepLink extends Service {
    static final String CHANNEL="paired_computer";
    static final int ID=3217;
    static volatile boolean running;
    static boolean start(Main m){
        if(!m.visible||m.live==null||!m.allowed()||!m.on("lockLink"))return false;
        try{m.startForegroundService(new Intent(m,KeepLink.class));return true;}
        catch(RuntimeException denied){return false;}
    }
    static void stop(Context context){
        try{context.stopService(new Intent(context,KeepLink.class));}catch(RuntimeException ignored){}
    }
    @Override public IBinder onBind(Intent i){return null;}
    @Override public int onStartCommand(Intent intent,int flags,int startId){
        try{
            NotificationManager nm=getSystemService(NotificationManager.class);
            NotificationChannel channel=new NotificationChannel(CHANNEL,"电脑连接",NotificationManager.IMPORTANCE_LOW);
            channel.setDescription("锁屏时保留已绑定的蓝牙连接，回到应用后恢复输入");
            channel.setShowBadge(false);channel.setSound(null,null);
            nm.createNotificationChannel(channel);
            Intent launch=getPackageManager().getLaunchIntentForPackage(getPackageName());
            if(launch==null){stopSelf(startId);return START_NOT_STICKY;}
            launch.addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP|Intent.FLAG_ACTIVITY_CLEAR_TOP);
            PendingIntent tap=PendingIntent.getActivity(this,0,launch,PendingIntent.FLAG_IMMUTABLE|PendingIntent.FLAG_UPDATE_CURRENT);
            Notification card=new Notification.Builder(this,CHANNEL)
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("电脑蓝牙已连接").setContentText("锁屏时暂停输入，回到对讲机自动恢复")
                .setContentIntent(tap).setShowWhen(false).setOnlyAlertOnce(true).setOngoing(true)
                .setVisibility(Notification.VISIBILITY_PRIVATE).setCategory(Notification.CATEGORY_SERVICE).build();
            if(Build.VERSION.SDK_INT>=29)startForeground(ID,card,ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE);
            else startForeground(ID,card);
            running=true;
        }catch(RuntimeException denied){running=false;stopSelf(startId);}
        return START_NOT_STICKY;
    }
    @Override public void onTaskRemoved(Intent root){stopSelf();}
    @Override public void onDestroy(){running=false;stopForeground(STOP_FOREGROUND_REMOVE);super.onDestroy();}
}

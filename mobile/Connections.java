package cn.neobuddy.input;

import android.bluetooth.*;
import android.os.SystemClock;
import java.io.IOException;
import java.util.*;
import java.util.concurrent.*;
import org.json.JSONObject;

/** A previously approved phone never asks for approval just because RFCOMM
 * closed. Race the remembered machines; cancel all losing sockets. */
final class Connections {
    final Main m;
    final int epoch,requested;
    final String pin;
    final int n=Main.labels.length;
    final BluetoothSocket[] pending=new BluetoothSocket[n];
    final Main.Link[] found=new Main.Link[n];
    final int[] idle=new int[n];
    boolean ended;
    int asked=-1,paused=-1,remaining;
    long settle;
    Connections(Main main,int cycle,int slot,String code){
        m=main;epoch=cycle;requested=slot;pin=code;
        Arrays.fill(idle,-1);
    }
    static int best(int[] idle,int last){
        int winner=-1;
        for(int i=0;i<idle.length;i++){
            if(idle[i]<0)continue;
            if(winner<0||idle[i]<idle[winner])winner=i;
        }
        if(winner>=0&&last>=0&&last<idle.length&&idle[last]>=0&&idle[last]<=idle[winner]+6)return last;
        return winner;
    }
    void run(){
        ArrayList<Integer> slots=new ArrayList<>();
        for(int i=0;i<n;i++)if((requested<0||requested==i)&&!m.addr(i).isEmpty())slots.add(i);
        remaining=slots.size();
        for(int i:slots)m.workers.execute(()->connect(i));
        m.workers.execute(this::finish);
    }
    void connect(int slot){
        BluetoothSocket socket=null;
        boolean accepted=false;
        try{
            BluetoothDevice dev=m.adapter.getRemoteDevice(m.addr(slot));
            if(dev.getBondState()!=BluetoothDevice.BOND_BONDED)return;
            socket=dev.createRfcommSocketToServiceRecord(Main.SERVICE);
            synchronized(this){
                if(ended||epoch!=m.epoch)return;
                pending[slot]=socket;m.sockets.add(socket);
            }
            final BluetoothSocket current=socket;
            ScheduledFuture<?> timer=m.clock.schedule(()->m.close(current),requested<0?6:10,TimeUnit.SECONDS);
            try{current.connect();}finally{timer.cancel(false);}
            if(epoch!=m.epoch)return;
            Main.Link l=m.new Link(slot,epoch,current);
            JSONObject hello=new JSONObject().put("op","hello").put("client",m.getPackageName().equals("cn.neobuddy.talk")?"talk":"main")
                .put("app","3.7").put("feature","edit1").put("build","3.7.2").put("suite","38").put("edit","cursor1").put("mirror","field1")
                .put("profile",m.profile()).put("key",m.pref.getString("key"+slot,"")).put("pin",pin);
            JSONObject r=l.call(hello,pin.isEmpty()?5:53);
            String status=r.optString("code");
            synchronized(this){
                if(ended||epoch!=m.epoch)return;
                if("paused".equals(status))paused=slot;
                if("unpaired".equals(status))asked=slot;
                if(!"ok".equals(status))return;
                l.keys=r.optInt("shortcuts",0)==1;l.restore=l.keys&&r.optInt("restore",0)==1;
                l.blocks=l.keys&&r.optInt("blocks",0)==1;
                l.suite=l.keys&&r.optInt("suite",0)>=38;
                l.startup=l.suite&&r.optInt("startup")==1;l.cursor=l.suite&&r.optInt("cursor")==1;l.mirror=l.cursor&&r.optInt("mirror")==1;l.version=r.optInt("version",1);l.release=r.optString("build","");
                if(l.release.isEmpty())l.release=r.optString("app","旧版");
                idle[slot]=Math.min(86401,Math.max(0,r.optInt("idle",86401)));
                found[slot]=l;accepted=true;
                if(settle==0)settle=SystemClock.elapsedRealtime()+420;
            }
        }catch(Exception ignored){}
        finally{
            if(!accepted&&socket!=null)m.close(socket);
            synchronized(this){remaining--;notifyAll();}
        }
    }
    void finish(){
        int chosen;
        synchronized(this){
            long deadline=SystemClock.elapsedRealtime()+(pin.isEmpty()?16000:65000);
            while(remaining>0&&epoch==m.epoch){
                long diff=(settle>0?settle:deadline)-SystemClock.elapsedRealtime();
                if(diff<=0)break;
                try{wait(Math.min(diff,350));}catch(InterruptedException x){break;}
            }
            ended=true;chosen=best(idle,m.pref.getInt("lastHost",-1));
        }
        for(int i=0;i<n;i++)if((i!=chosen||epoch!=m.epoch)&&pending[i]!=null)m.close(pending[i]);
        m.ui.post(()->{
            if(epoch!=m.epoch)return;
            m.searching=false;
            if(!m.visible||!m.foreground){m.stopLinks();return;}
            if(chosen>=0){m.joined(epoch,chosen,found[chosen]);return;}
            if(asked>=0&&pin.isEmpty()){
                if(requested==asked){m.start(asked,true);return;}
                m.state.setText("点击完成"+Main.labels[asked]+"授权");
                m.state.setOnClickListener(v->m.start(asked,true));
                m.say("电脑没有此手机的授权，请在两端确认一次",true);
                m.retry(epoch,6500);return;
            }
            if(paused>=0){m.state.setText(Main.labels[paused]+"已暂停");m.say("电脑点「继续接收」即可",false);}
            else if(!pin.isEmpty()){m.state.setText("授权未完成");m.say("请确认电脑端是否已有其他绑定",true);}
            else{
                m.state.setText("正在等待电脑");
                if(!m.unknown)m.say("检查电脑蓝牙和接收端，正在自动重连",false);
            }
            m.retry(epoch,++m.losses<3?850:3200);
        });
    }
}

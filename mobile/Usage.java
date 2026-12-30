package cn.neobuddy.input;

import android.content.SharedPreferences;
import android.graphics.*;
import android.view.*;
import android.widget.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Local numeric counters only. No content, clipboard, package names or device IDs. */
final class Usage {
    final Main m;
    SharedPreferences data;
    Usage(Main host){m=host;}
    static final String[] ways={"按住说","点按说","编辑","快捷短语"};
    void open(){data=m.getSharedPreferences("voice_counts_v1",0);}
    static LocalDate day(long time){return Instant.ofEpochMilli(time).atZone(ZoneId.systemDefault()).toLocalDate();}
    static String dayKey(LocalDate d){return "d"+d.toEpochDay()+".";}
    long read(String key){return data.getLong(key,0);}
    void inc(SharedPreferences.Editor e,String key,long n){e.putLong(key,read(key)+n);}
    void record(long when,int chars,long duration,long latency,int mode,int host,boolean verified){
        if(data==null||m.on("noStats")||chars<=0)return;
        LocalDate today=day(when);
        int hour=Instant.ofEpochMilli(when).atZone(ZoneId.systemDefault()).getHour();
        SharedPreferences.Editor e=data.edit();
        long n=read("all.count");
        for(String scope:new String[]{"all.",dayKey(today)}){
            inc(e,scope+"count",1);inc(e,scope+"chars",chars);
            inc(e,scope+"latency",latency);
            inc(e,scope+"h"+hour,chars);
            inc(e,scope+"mode"+mode,chars);inc(e,scope+"host"+host,chars);
            if(verified)inc(e,scope+"verified",1);
            if(duration>0){inc(e,scope+"ms",duration);inc(e,scope+"spoken",chars);}
        }
        if(read("lastDay")!=today.toEpochDay()){
            e.putLong("lastDay",today.toEpochDay());
            for(String key:data.getAll().keySet())if(key.startsWith("d")&&key.contains(".")){
                try{if(Long.parseLong(key.substring(1,key.indexOf('.')))<today.toEpochDay()-89)e.remove(key);}catch(Exception ignored){}
            }
        }
        if(n==0)e.putLong("since",when);
        int slot=(int)(n%30);
        e.putString("row"+slot,when+","+chars+","+duration+","+latency+","+mode+","+host+","+(verified?1:0)).apply();
    }
    static String mins(long ms){
        long s=ms/1000;return s>=3600?s/3600+" 时 "+(s/60%60)+" 分":s>=60?s/60+" 分 "+s%60+" 秒":s+" 秒";
    }
    static String rate(long count,long ms){return ms<500?"—":String.valueOf(Math.round(count*60000.0/ms));}
    static String date(long when){return Instant.ofEpochMilli(when).atZone(ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern("MM/dd HH:mm"));}
    String unit(long n){return String.format(Locale.CHINA,"%,d",n);}
    void metric(LinearLayout row,String title,String value){
        LinearLayout c=m.column();m.pad(c,10,11);c.setBackground(m.box(m.SURFACE,15));
        TextView v=m.line(value,21,m.INK,true);
        v.setAutoSizeTextTypeUniformWithConfiguration(12,21,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        m.add(c,v,-1,m.dp(31),0,0);m.add(c,m.line(title,12,m.DIM,false),-1,m.dp(19),2,0);m.add(row,c,0,-2,0,1);
    }
    void show(){show(1);}
    void show(int range){
        if(m.busy||m.wave.active||m.wave.textWindow)return;
        Main.Sheet sheet=m.new Sheet("输入统计");
        LocalDate today=day(m.now());
        LinearLayout tabs=m.row();m.add(sheet.body,tabs,-1,m.dp(40),7,0);
        for(int i:new int[]{1,7,30,0}){
            TextView v=m.line(i==1?"今天":i==0?"累计":"近 "+i+" 天",14,i==range?Color.WHITE:m.DIM,true);
            v.setGravity(Gravity.CENTER);m.press(v,i==range?0xff13775a:m.SURFACE,13,()->{sheet.d.dismiss();show(i);});
            if(i!=1)m.gap(tabs,4);m.add(tabs,v,0,-1,0,1);
        }
        long[] h=new long[24],modes=new long[ways.length],hosts=new long[Main.labels.length];
        long count=0,chars=0,ms=0,spoken=0,delay=0,verified=0;
        for(int i=0;i<Math.max(1,range);i++){
            String k=range==0?"all.":dayKey(today.minusDays(i));
            count+=read(k+"count");chars+=read(k+"chars");ms+=read(k+"ms");delay+=read(k+"latency");spoken+=read(k+"spoken");verified+=read(k+"verified");
            for(int j=0;j<h.length;j++)h[j]+=read(k+"h"+j);
            for(int j=0;j<modes.length;j++)modes[j]+=read(k+"mode"+j);
            for(int j=0;j<hosts.length;j++)hosts[j]+=read(k+"host"+j);
        }
        LinearLayout hero=m.column();hero.setBackground(m.box(0xff113e38,23));m.pad(hero,20,17);
        m.add(hero,m.line("传至电脑的文字",14,0xff9fddc5,false),-1,m.dp(20),0,0);
        m.add(hero,m.line(unit(chars)+" 字",32,Color.WHITE,true),-1,m.dp(49),2,0);
        m.add(hero,m.line(unit(count)+" 次上屏   ·   "+unit(verified)+" 次已核对原文",13,0xffc2eee0,false),-1,m.dp(23),0,0);
        m.add(sheet.body,hero,-1,-2,13,0);
        LinearLayout summary=m.row();m.add(sheet.body,summary,-1,-2,9,0);
        metric(summary,"听写时长",mins(ms));m.gap(summary,7);metric(summary,"字 / 分钟",rate(spoken,ms));m.gap(summary,7);
        metric(summary,"平均响应",count==0?"—":Math.round(delay/(double)count)+" ms");
        int peak=0;for(int j=1;j<24;j++)if(h[j]>h[peak])peak=j;
        sheet.section(count==0?"按小时分布":"按小时分布    ·    "+peak+" 时最多，"+unit(h[peak])+" 字");
        final long max=Math.max(1,h[peak]);final int best=peak;
        View plot=new View(m){
            final Paint paint=new Paint(Paint.ANTI_ALIAS_FLAG);
            protected void onDraw(Canvas c){
                float width=getWidth()/24f,base=getHeight()-m.dp(23);
                paint.setTextSize(m.sp(11));paint.setTextAlign(Paint.Align.LEFT);
                for(int i=0;i<24;i++){
                    float x=i*width;
                    paint.setColor(h[i]==0?m.LINE:i==best?0xff1caa78:0xff59c7a2);
                    float height=h[i]==0?m.dp(2):Math.max(m.dp(5),h[i]*(base-m.dp(4))/max);
                    c.drawRoundRect(x+m.dp(1),base-height,x+width-m.dp(1),base,m.dp(3),m.dp(3),paint);
                    if(i%6==0){paint.setColor(m.DIM);c.drawText(String.format(Locale.ROOT,"%02d",i),x,getHeight()-m.dp(5),paint);}
                }
            }
        };
        m.add(sheet.body,plot,-1,m.dp(104),4,0);
        StringBuilder by=new StringBuilder();
        for(int i=0;i<ways.length;i++)if(modes[i]>0)by.append(ways[i]).append("   ").append(unit(modes[i])).append(" 字\n");
        for(int i=0;i<hosts.length;i++)if(hosts[i]>0)by.append(Main.labels[i]).append("   ").append(unit(hosts[i])).append(" 字\n");
        if(by.length()>0){sheet.section("输入方式和电脑");sheet.text(by.toString().trim());}
        if(count>0){
            sheet.section("最近上屏");
            long total=read("all.count");
            for(int i=1;i<=Math.min(30,total);i++){
                try{
                    String[] row=data.getString("row"+((total-i)%30),"").split(",");
                    long t=Long.parseLong(row[0]),len=Long.parseLong(row[1]),span=Long.parseLong(row[2]);
                    if(range>0&&day(t).isBefore(today.minusDays(range-1)))continue;
                    String note=ways[Integer.parseInt(row[4])]+" · "+Main.labels[Integer.parseInt(row[5])]+" · "+row[3]+" ms";
                    if(span>0)note+=" · "+rate(len,span)+" 字/分";
                    sheet.item(null,date(t)+"    "+unit(len)+" 字",note);
                }catch(RuntimeException ignored){}
            }
        }else sheet.text("这段时间还没有上屏记录。成功填入电脑后，统计会自动更新。");
        sheet.text("从 3.9 起统计，按电脑已接收的字数累计，不扣除后续删除。听写速度只计算按住说、点按说的实际说话时段。响应含传输与电脑核对时间。仅在本机保留汇总、近 90 天分布和最近 30 次的数字，不保存原文。");
        sheet.toggle(null,"暂停统计","历史记录保持原设置","noStats",()->{});
        sheet.danger("清空统计",()->{sheet.d.dismiss();m.confirm("清空输入统计？","不会清除历史或草稿。","清空",()->data.edit().clear().apply());});
        sheet.show();
    }
}

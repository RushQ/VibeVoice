package cn.neobuddy.input;
import java.util.*;
public final class Phrases {
    public static final String DEFAULTS="G i t=Git\nA P I=API\nU S B=USB";
    public static final String SHORT="收到，谢谢！\n请稍等一下\n我确认后回复你\n请整理成表格";
    // Literal, longest-match-first, one pass. A corrected term is not reprocessed.
    public static String fix(String raw,String rules) {
        final LinkedHashMap<String,String> dict=new LinkedHashMap<>();
        for(String row:rules.split("\n")){
            int mark=row.indexOf('=');
            if(mark<=0)continue;
            String k=row.substring(0,mark).trim(),v=row.substring(mark+1).trim();
            if(!k.isEmpty()&&!v.isEmpty())dict.put(k,v);
        }
        StringBuilder out=new StringBuilder();
        for(int i=0;i<raw.length();){
            String best="";
            for(String k:dict.keySet())if(k.length()>best.length()&&raw.startsWith(k,i))best=k;
            if(best.isEmpty())out.append(raw.charAt(i++));
            else {out.append(dict.get(best)); i+=best.length();}
            if(out.length()>4096)throw new IllegalArgumentException();
        }
        return out.toString();
    }
    public static int choose(boolean work,boolean home){return work==home?-1:(work?0:1);}

    public static final String MECH="佛罗瑟姆=FloTHERM\n弗洛瑟姆=FloTHERM\n佛洛瑟姆=FloTHERM\n佛罗塞姆=FloTHERM\n克里奥软件=Creo 软件\nC F D=CFD\nP C B=PCB\nS T E P=STEP\nS T L=STL\nT E C=TEC\n三维图纸=3D 图纸";
    public static final String ELEC="E S P 32=ESP32\nESP 三十二=ESP32\nE S P 三十二=ESP32\nP W M=PWM\nG P I O=GPIO\nI 2 C=I²C\nU A R T=UART\nS P I=SPI\nP C B=PCB\nM O S 管=MOS 管";
    public static String format(String raw,String rules,int mode,boolean untouched,boolean filler,boolean trimdot){
        if(raw.length()>4096)throw new IllegalArgumentException();
        if(untouched)return raw;
        String s=fix(raw,(mode==1?MECH:mode==2?ELEC:"")+"\n"+rules);
        if(filler)s=tidy(s,0);
        if(trimdot)s=tidy(s,1);
        if(mode>0){
            String[][] pairs={{"毫米","mm"},{"毫升","mL"},{"摄氏度","°C"},{"千赫兹","kHz"},{"赫兹","Hz"},{"毫安","mA"},{"毫秒","ms"}};
            for(String[] unit:pairs)s=s.replaceAll("([0-9])\\s*"+unit[0],"$1 "+unit[1]);
        }
        if(s.length()>4096)throw new IllegalArgumentException();
        return s;
    }
    public static String tidy(String s,int mode){
        if(mode==0)return s.replaceAll("(^|[。？！\\n])(嗯+|呃+|啊+)[，,、 ]+","$1");
        if(mode==1)return s.replaceAll("。\\s*$","");
        if(mode==2)return s.trim().replaceAll("[ \\t]+"," ").replaceAll("\\n{2,}","\n");
        if(mode==3){String x=s.trim().replaceAll("[。！？!?；]+$","");int end=0;
            for(int i=x.length()-1;i>=0;i--)if("。！？!?；\n".indexOf(x.charAt(i))>=0){end=i+1;break;}
            return x.substring(0,end);}
        return s;
    }
}

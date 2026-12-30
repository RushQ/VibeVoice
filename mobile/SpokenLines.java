package cn.neobuddy.input;

import java.util.BitSet;

/** Keeps boundaries in the current IME hypothesis. The IME may replace the
 * entire unconfirmed suffix at any point. Nothing is added to its Editable. */
final class SpokenLines {
    static final long PAUSE_MS=1550;
    private final BitSet breaks=new BitSet();
    private String previous="";
    private long changed=-1;
    static final String STOPS="。！？!?；;";
    static final String CLAUSE="，,：:";
    static final String CLOSE="”’）】》」』\"'";
    static final String[] TOPICS={"首先","其次","最后","另外","然后","再说","接下来","另一方面","不过","但是","所以","总之","第一","第二","第三","第四","第五","第六","还有一点","换句话说","举个例子","与此同时","再一个"};
    void clear(){previous="";changed=-1;breaks.clear();}
    void observe(String value,long now){
        if(previous.equals(value))return;
        if(value.isEmpty()){clear();return;}
        int n=Math.min(previous.length(),value.length()),shared=0;
        while(shared<n&&previous.charAt(shared)==value.charAt(shared))shared++;
        if(shared<breaks.length())breaks.clear(shared,breaks.length());
        if(changed>=0&&now-changed>=PAUSE_MS&&shared>=8&&shared==previous.length()&&shared<value.length()){
            int pos=shared;
            while(pos<value.length()&&("。，？！；：、.,?!;:".indexOf(value.charAt(pos))>=0||
                 CLOSE.indexOf(value.charAt(pos))>=0))pos++;
            if(pos<value.length()&&safe(value,pos))breaks.set(pos);
        }
        previous=value;changed=now;
    }
    static boolean safe(String s,int i){
        if(i<=0||i>=s.length())return false;
        char l=s.charAt(i-1),r=s.charAt(i);
        if(l=='\n'||l=='\r'||r=='\r'||r=='\n'||Character.isSurrogate(l)||Character.isSurrogate(r)||
           Character.getType(r)==Character.NON_SPACING_MARK||l=='\u200d'||r=='\u200d')return false;
        if((l<128&&Character.isLetterOrDigit(l))&&(r<128&&Character.isLetterOrDigit(r)))return false;
        return !Character.isDigit(l)||".,，。".indexOf(r)<0;
    }
    static boolean topic(String s,int i){
        for(String w:TOPICS)if(s.startsWith(w,i))return true;
        return false;
    }
    String render(String s){
        StringBuilder b=new StringBuilder(s.length()+16);
        int first=0;
        for(int i=0;i<s.length();i++){
            char next=s.charAt(i);
            if(next=='\n'||next=='\r'){first=i+1;b.append(next);continue;}
            int span=i-first;
            if(span>=8&&safe(s,i)&&"。！？!?；;，,、：:…".indexOf(next)<0&&CLOSE.indexOf(next)<0){
                int end=i-1;
                while(end>first&&CLOSE.indexOf(s.charAt(end))>=0)end--;
                char prev=s.charAt(end);
                boolean sentence=STOPS.indexOf(prev)>=0||prev=='.'&&next==' ';
                boolean clause=CLAUSE.indexOf(prev)>=0;
                if((breaks.get(i)&&s.startsWith(previous.substring(0,Math.min(i,previous.length()))))||
                    (sentence&&(span>=28||topic(s,i)))||(clause&&(span>=64||span>=16&&topic(s,i)))||
                    (span>=36&&topic(s,i)&&"另外不过但是首先其次最后接下来".indexOf(next)>=0)){
                    b.append('\n');first=i;
                }
            }
            b.append(next);
        }
        return b.toString();
    }
}

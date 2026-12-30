package cn.neobuddy.input;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
final class Recent {
    static final int MAX=2000, BUDGET=131072;
    static final long DAY=86400000L;
    static final class Item {
        final String text,place;
        final long time;
        Item(String t,String p,long stamp){text=t;place=p;time=stamp;}
    }
    final ArrayList<Item> all=new ArrayList<>();
    int mode=0,units;
    int limit(long now){
        if(mode<0)return 0;
        if(mode>0)return Math.min(mode,MAX);
        int n=0;
        for(Item i:all)if(i.time>now-DAY)n++;
        return Math.min(500,Math.max(50,((2*n+49)/50)*50));
    }
    int size(){return all.size();}
    void apply(int n,long now){mode=Math.max(-1,Math.min(MAX,n));trim(now);}
    void trim(long now){
        int cap=limit(now);
        while(!all.isEmpty()&&(all.size()>cap||(mode==0&&units>BUDGET)))units-=all.remove(all.size()-1).text.length();
    }
    void put(String text,String place,long now){
        if(mode<0||text.isEmpty()||text.length()>4096)return;
        for(int i=0;i<all.size();i++)if(all.get(i).text.equals(text)){units-=all.remove(i).text.length();break;}
        all.add(0,new Item(text,place,now));units+=text.length();trim(now);
    }
    void drop(Item entry){if(all.remove(entry))units-=entry.text.length();}
    void clear(){all.clear();units=0;}
    ArrayList<Item> search(String q){
        String key=q.trim().toLowerCase(Locale.ROOT);
        ArrayList<Item> result=new ArrayList<>();
        for(Item i:all)if(key.isEmpty()||i.text.toLowerCase(Locale.ROOT).contains(key)||i.place.toLowerCase(Locale.ROOT).contains(key))result.add(i);
        return result;
    }
    byte[] encode() throws IOException{
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        try(DataOutputStream d=new DataOutputStream(bytes)){
            d.writeInt(1);d.writeInt(all.size());
            for(Item i:all){d.writeLong(i.time);d.writeUTF(i.place);d.writeUTF(i.text);}
        }
        return bytes.toByteArray();
    }
    void load(byte[] raw,long now)throws IOException{
        Recent next=new Recent();
        try(DataInputStream d=new DataInputStream(new ByteArrayInputStream(raw))){
            if(d.readInt()!=1)throw new IOException();
            int n=d.readInt(); if(n<0||n>MAX)throw new IOException();
            for(int i=0;i<n;i++){
                long time=d.readLong();String place=d.readUTF(),text=d.readUTF();
                if(text.length()>4096||place.length()>80)throw new IOException();
                next.all.add(new Item(text,place,time));next.units+=text.length();
            }
            if(d.available()!=0)throw new IOException();
        }
        clear();all.addAll(next.all);units=next.units;trim(now);
    }
}
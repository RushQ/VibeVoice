package cn.neobuddy.input;

import android.view.*;
import android.widget.*;
import android.text.*;
import java.util.*;

final class ContextBar extends LinearLayout {
    final Main m;
    boolean fits;
    String rendered="";
    final TextView[] buttons=new TextView[3];
    ContextBar(Main host){
        super(host);m=host;setOrientation(HORIZONTAL);setGravity(Gravity.CENTER);setVisibility(GONE);
        for(int i=0;i<3;i++){
            if(i>0)m.gap(this,6);
            TextView b=buttons[i]=m.line("",14,RadioPanel.WHITE,true);
            b.setGravity(Gravity.CENTER);b.setEllipsize(TextUtils.TruncateAt.END);
            b.setAutoSizeTextTypeUniformWithConfiguration(11,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            m.add(this,b,0,-1,0,1);
        }
    }
    static String defaults(String group){
        switch(group){
            case "gpt":return "AI 对话\n继续处理\n总结进展\n请检查可能遗漏的细节，并验证结果。\n给出可执行的步骤。";
            case "wx":return "微信\n收到\n我稍后回复\n我确认一下再回复你。";
            case "fs":return "飞书\n收到，谢谢\n请帮忙确认\n我会跟进，有结果后同步。";
            case "doc":return "文档\n一、背景\n二、结论\n下一步计划";
            case "note":return "记事本\n待办事项\n会议记录\n处理结果";
            case "sheet":return "表格\n待确认\n已完成\n跟进中";
            case "web":return "浏览器\n使用方法\n常见问题\n技术文档";
            case "test":return "试打区\n测试上屏\n第二段文字\n检查回车及删除";
            default:return "";
        }
    }
    String[] items(String group){
        String stock=defaults(group);
        if(stock.isEmpty())return new String[0];
        int idx=stock.indexOf('\n');
        String entries=m.pref.getString("scene."+group,stock.substring(idx+1));
        return (stock.substring(0,idx)+"\n"+entries).split("\n");
    }
    boolean enabledGroup(){
        return m.on("context")&&m.live!=null&&m.live.suite&&!defaults(m.scene).isEmpty();
    }
    void sync(){
        if(!fits||m.speech.local()||m.speech.history()||!enabledGroup()||!m.readyForInput()||m.busy||m.wave==null||m.wave.active||m.wave.textWindow||m.draft.length()>0){
            setVisibility(GONE);return;
        }
        setVisibility(VISIBLE);
        String g=m.scene;
        if(rendered.equals(g))return;
        rendered=g;String[] list=items(g);
        for(int i=0;i<3;i++){
            TextView b=buttons[i];
            b.setVisibility(i<list.length?VISIBLE:GONE);
            if(i>=list.length)continue;
            String v=list[i];b.setText(i==0?v+"  ›":v);b.setTextColor(i==0?RadioPanel.OK:RadioPanel.WHITE);
            if(i==0)m.press(b,0xff193533,13,this::more);
            else m.press(b,RadioPanel.PLATE,13,()->insert(g,v));
            m.pad(b,6,0);
        }
    }
    void insert(String g,String text){
        if(m.radioMode()&&m.speech.local())return;
        if(!enabledGroup()||!g.equals(m.scene)||!m.readyForInput()||m.wave.active||m.busy||m.wave.textWindow)return;
        if(!m.radioMode()){m.addAtCursor(text);return;}
        if(m.draft.length()!=0||m.unknown)return;
        m.draftHost=m.live.slot;m.edit(text);m.armed=false;m.expectedScene=g;
        try{m.send(false);}finally{m.expectedScene="";}
    }
    void more(){
        if(!enabledGroup()){m.quickPhrases();return;}
        String g=m.scene;String[] list=items(g);
        Main.Sheet s=m.new Sheet(list[0]+" · 快捷操作");
        s.text(m.radioMode()?"点短语只填入当前电脑，不触发回车。":"点短语插入手机草稿。");
        for(int i=1;i<list.length;i++){String v=list[i];s.go("chat",v,"",()->insert(g,v));}
        s.go("focus","定位电脑光标","核对当前输入框",()->m.desk("focus"));
        s.go("pen","编辑这些短语","前两条显示在大键上方",()->edit(g));
        s.go("star","全部常用短语","",m::quickPhrases);s.show();
    }
    void edit(String g){
        String[] list=items(g);Main.Sheet s=m.new Sheet(list[0]+" · 编辑短语");
        s.text("每行一句，最多 12 句，每句 100 字。仅保存在这部手机。");
        EditText f=m.entry("每行一句",TextUtils.join("\n",Arrays.copyOfRange(list,1,list.length)));
        f.setSingleLine(false);f.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        f.setGravity(Gravity.TOP);f.setMaxLines(8);f.setMinLines(4);m.add(s.body,f,-1,-2,6,0);
        s.primary("保存",()->{
            ArrayList<String> entries=new ArrayList<>();
            for(String line:f.getText().toString().split("\n")){
                String v=line.trim();if(v.isEmpty())continue;
                if(entries.size()==12||v.length()>100){f.setError("最多 12 行，每行 100 字");return;}
                entries.add(v);
            }
            if(entries.isEmpty()){f.setError("请填入一句短语");return;}
            m.pref.edit().putString("scene."+g,TextUtils.join("\n",entries)).apply();
            rendered="";sync();s.d.dismiss();
        });
        s.action("恢复默认",()->{m.pref.edit().remove("scene."+g).apply();rendered="";sync();s.d.dismiss();});s.show();
    }
}

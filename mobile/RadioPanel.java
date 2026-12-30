package cn.neobuddy.input;

import android.graphics.*;
import android.os.SystemClock;
import android.view.*;
import android.view.inputmethod.BaseInputConnection;
import android.widget.*;

/** A single native hit target owns the mic, its background, the legend and the waveform. */
final class RadioPanel extends LinearLayout {
    static final int PAPER=0xff0e1219,WHITE=0xfff4f7fa,SUB=0xffacb8c8,ACCENT=0xff55e2a2,OK=0xff60dea9,PLATE=0xff1d2530;
    final Main m;
    final LinearLayout head,modes,route,controls,reading;
    boolean expanded;
    final TextView destination,engine,pause,timer,action,wrap;
    final FrameLayout well;
    final Dial dial;
    final DeskKeys.Row keys;
    final Button[] choices=new Button[3];
    final FrameLayout stage;
    final LiveTranscript transcript;
    final ContextBar context;
    boolean ime,error,delivered;
    String report="",receipt="";
    int layoutSize=-1;
    final Runnable expire=()->{report="";delivered=error=false;refresh();};
    RadioPanel(Main host){
        super(host);m=host;setOrientation(VERTICAL);setBackgroundColor(PAPER);
        head=m.row();
        TextView brand=m.line("VibeVoice",23,WHITE,true);brand.setTypeface(Typeface.DEFAULT_BOLD);
        m.ico(brand,"logo",WHITE,31,10);m.add(head,brand,0,-1,0,1);
        m.miniButton(head,"desktop","连接电脑",WHITE,m::devices);
        m.miniButton(head,"history","历史记录",WHITE,m::history);
        m.miniButton(head,"settings","设置",WHITE,m::options);
        m.add(this,head,-1,m.dp(52),0,0);
        modes=m.row();modes.setBackground(m.box(PLATE,17));m.pad(modes,4,4);
        for(int i=0;i<3;i++){
            Button b=m.button("",false,()->{});choices[i]=b;
            b.setAutoSizeTextTypeUniformWithConfiguration(10,15,1,android.util.TypedValue.COMPLEX_UNIT_SP);
            m.pad(b,1,0);m.add(modes,b,0,-1,0,1);
        }
        syncTabs();
        m.add(this,modes,-1,m.dp(48),0,0);
        route=m.row();destination=m.line("",15,WHITE,true);
        m.press(destination,0,12,()->{if(m.live==null)connect();else m.devices();});
        m.add(route,destination,-2,-1,0,0);
        m.gap(route,6);wrap=m.line("换行",13,WHITE,true);wrap.setGravity(Gravity.CENTER);
        wrap.setFilterTouchesWhenObscured(true);wrap.setTooltipText("按住说，松手后换行");
        m.add(route,wrap,m.dp(72),m.dp(34),0,0);
        m.add(route,new Space(m),0,1,0,1);
        engine=m.line("",14,SUB,false);engine.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        engine.setCompoundDrawablesRelative(null,null,m.art("chev",SUB,15),null);
        engine.setCompoundDrawablePadding(m.dp(4));m.press(engine,0,10,m::chooseKeyboard);m.pad(engine,4,0);
        m.add(route,engine,-2,-1,0,0);m.add(this,route,-1,m.dp(46),0,0);
        stage=new FrameLayout(m);m.add(this,stage,-1,0,0,1);
        reading=m.column();
        stage.addView(reading,new FrameLayout.LayoutParams(-1,-1));
        transcript=new LiveTranscript(m);m.add(reading,transcript,-1,0,0,1);
        transcript.status.setOnClickListener(v->{
            if(m.wave.active||m.busy||m.wave.textWindow)return;
            if(m.live==null)connect();
            else if(m.draft.length()>0)m.switchMode(false);
            else if(m.field.visible)m.speech.choose();
            else m.waveSetup();
        });
        context=new ContextBar(m);m.add(reading,context,-1,m.dp(36),6,0);
        keys=m.desktopKeys.new Row(true);m.add(this,keys,-1,m.dp(52),12,0);
        well=new FrameLayout(m);dial=new Dial();dial.setOnClickListener(v->activate());
        well.addView(dial,new FrameLayout.LayoutParams(-1,-1));
        m.add(this,well,-1,m.dp(340),0,0);
        controls=m.row();controls.setBackground(m.box(PLATE,20));m.pad(controls,3,4);
        pause=control(m.usage::show);divide();
        timer=control(m::waveSetup);divide();
        action=control(()->{
            if(m.live==null){m.devices();return;}
            if(m.draft.length()>0){
                if(BaseInputConnection.getComposingSpanStart(m.draft.getText())>=0){m.switchMode(false);return;}
                m.send(false);
            }else if(m.strip.supported()){
                if(m.directMic.available()){m.strip.change(!m.panel.mounted);}
                else if(m.strip.failed&&m.strip.preferred()){m.strip.failed=false;m.keyboard();}
                else m.strip.change(!m.strip.preferred());
            }else m.desk("focus");
        });
        action.setOnLongClickListener(v->{if(!m.busy&&!m.wave.active&&m.strip.supported()){m.stripOptions();return true;}return false;});
        m.add(this,controls,-1,m.dp(58),0,0);
    }
    void syncTabs(){
        for(int i=0;i<3;i++){
            final int which=i;Button t=choices[i];boolean selected=m.radioMode()&&i==(m.tapping()?1:0);
            t.setText(i==0?"按住说":i==1?"点按说":"编辑听写");
            t.setTextColor(selected?WHITE:SUB);m.ico(t,i==0?"radio":i==1?"tap":"pen",selected?ACCENT:SUB,16,4);
            t.setSelected(selected);
            m.press(t,selected?0xff344153:0,13,()->m.selectMode(which));
        }
    }
    void divide(){View s=new View(m);s.setBackgroundColor(0xff3a3e44);m.add(controls,s,Math.max(m.dp(1),1),m.dp(20),0,0);}
    TextView control(Runnable run){
        Button t=m.button("",false,()->{});t.setTextColor(WHITE);
        t.setAutoSizeTextTypeUniformWithConfiguration(10,14,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        m.press(t,0,16,()->{if(!m.busy&&!m.wave.active)run.run();});
        m.pad(t,2,0);m.add(controls,t,0,-1,0,1);return t;
    }
    void connect(){
        if(m.busy)return;
        String state=m.state.getText().toString();
        if(m.searching||state.contains("配对")&&state.contains("确认"))return;
        if(state.contains("授权"))m.state.performClick();
        else m.devices();
    }
    void activate(){
        if(m.tapping()&&m.wave.tapActive()){m.wave.tap();return;}
        if(m.busy||m.wave.active||m.waking)return;
        if(m.live==null){connect();return;}
        if(m.draft.length()>0){if(!m.autoEligible||m.heldDraft)m.switchMode(false);return;}
        if(m.radioPaused){m.pauseRelay();if(!ime)m.keyboard();return;}
        if(m.directMic.running()&&!m.directMic.confirmed&&!m.directMic.alternate){m.waveSetup();return;}
        if(m.panel.warming||m.changingToEdit)return;
        if(!m.directMic.running()&&m.live.startup&&m.pref.getInt("pttMode",0)==WaveHold.DIRECT){
            if(m.resumeKey.state.isEmpty()){m.resumeKey.attempt(true);return;}
            m.waveSetup();return;
        }
        if(!ime)m.keyboard();
        else if(m.wave.direct()&&m.directMic.available()&&!m.directMic.verified){
            if(m.directMic.diagnosis.contains("定位"))m.directMic.spot.begin();else m.directMic.check();
        }
        else if(m.tapping()&&m.wave.enabled()&&m.wave.idle())m.wave.tap();
        else m.waveSetup();
    }
    void setIme(boolean shown){
        if(ime==shown)return;
        ime=shown;
        if(!shown&&m.changingToEdit)return;
        if(!shown&&m.wave!=null&&m.wave.active)m.wave.abort();
        if(m.directMic!=null&&m.wave!=null){
            if(shown)m.directMic.scheduleCheck();
            else m.directMic.invalidate();
        }
        refresh();
    }
    void clearReport(){m.ui.removeCallbacks(expire);report="";error=delivered=false;}
    void feedback(String msg,boolean err){
        clearReport();
        if(!err&&(msg.startsWith("输入法确认")||msg.startsWith("文字确认")||msg.contains("自动上屏")||msg.startsWith("就绪"))) {refresh();return;}
        report=msg;error=err;m.ui.postDelayed(expire,err?5000:2200);refresh();
    }
    int grade;
    String outcome="";
    void received(long ms,boolean corrected,String result,int level){
        clearReport();delivered=true;grade=level;outcome=result;
        receipt=ms+" ms"+(corrected?" · 已纠错":"");
        m.ui.postDelayed(expire,level==3?2000:3800);refresh();

    }
    void refresh(){
        if(!m.radioMode()||m.draft==null||m.state==null||m.wave==null)return;
        boolean online=m.live!=null&&!m.waking, text=m.draft.length()>0, paused=m.radioPaused;
        String state=String.valueOf(m.state.getText());boolean pairing=state.contains("确认配对");
        String computer=online?Main.labels[m.live.slot]:pairing?"正在配对":m.searching?"连接中":"选择电脑";
        destination.setText(computer);
        destination.setCompoundDrawablesRelative(m.art("dot",online?OK:ACCENT,16),null,m.art("chev",SUB,15),null);
        destination.setCompoundDrawablePadding(m.dp(4));
        destination.setContentDescription(online?"已连接"+computer+"，点按切换电脑":state);
        engine.setText(m.imeName);
        pause.setText("统计");m.ico(pause,"stats",WHITE,17,5);pause.setContentDescription("查看输入统计");
        boolean withBreak=m.on("breakHold");
        wrap.setVisibility(m.tapping()?GONE:VISIBLE);
        if(wrap.getTag()==null||wrap.isSelected()!=withBreak){
            wrap.setTag(Boolean.TRUE);wrap.setSelected(withBreak);
            m.press(wrap,withBreak?0xff133e32:PLATE,15,m::changeBreak);
            wrap.setTextColor(withBreak?OK:SUB);m.ico(wrap,withBreak?"check":"enter",withBreak?OK:SUB,15,4);
            wrap.setContentDescription(withBreak?"按住说后换行已开启，点按关闭":"按住说后换行已关闭，点按开启");
        }
        timer.setText("大按键");m.ico(timer,"radio",ACCENT,18,5);timer.setContentDescription("大按键设置与检测");
        boolean composing=text&&BaseInputConnection.getComposingSpanStart(m.draft.getText())>=0;
        boolean holding=m.wave.active;
        String right=!online?"连接":text&&!holding?composing?"校对":"上屏":"找光标";
        action.setText(right);m.ico(action,!online?"desktop":text&&!holding?composing?"pen":"enter":"focus",text&&!holding?ACCENT:WHITE,16,4);
        if(online&&(!text||holding)&&m.strip.supported()){
            boolean slim=m.directMic.available()?m.panel.mounted:m.strip.preferred()&&!m.strip.failed;
            action.setText(slim?"展开键盘":"收起键盘");m.ico(action,slim?"grid":"mic",WHITE,16,4);
        }
        String title,sub,key,hint,glyph="mic";
        if(m.waking){
            title="正在恢复连接";sub="自动检查蓝牙，无需重新配对";key="请稍候";hint="正在唤醒电脑端";glyph="desktop";
        }else if(!online){
            title=pairing?state.substring(Math.max(0,state.length()-6)):m.searching?"正在连接":state.contains("授权")?state:"连接电脑";
            sub=pairing?"核对两端数字，在电脑上允许":m.searching?"正在查找已绑定的电脑":"首次使用，请选择已配对的电脑";
            key=pairing?"等待确认":m.searching?"连接中":"选择电脑";
            hint=pairing?"请看电脑上的弹窗":m.searching?"保持手机蓝牙开启":"工作电脑  /  家庭电脑";glyph="desktop";
        }else if(holding){
            boolean heard=m.wave.observedStop||text;
            title=m.wave.releasing?"正在确认文字":m.wave.textMode()?"正在接收文字":text?"正在听写":heard?"已按下语音键":"正在按下语音键";
            sub=m.wave.releasing?"等待输入法完成识别":heard?"松手后填入"+computer:"请留意麦克风标志";
            key=m.wave.releasing?"正在结束":heard||m.wave.textMode()?"松手上屏":"请按住";
            hint=m.wave.releasing?"等待识别完成":heard||m.wave.textMode()?"上滑取消":"等待输入法响应";
            if(m.wave.tapActive()&&!m.wave.releasing){
                sub="再点一次结束并上屏";
                key="点按结束";hint="结束后上屏";glyph="stop";
            }
            if(m.wave.cancelHint){key="松手取消";hint="移回按键继续";sub="这段话不会填入电脑";}
        }else if(m.busy&&m.desktopKeys.running){
            title=m.desktopKeys.hint();sub=computer;key="请稍候";hint="正在操作电脑";glyph="desktop";
        }else if(m.busy){
            title="正在上屏";sub="等待"+computer+"确认";key="正在上屏";hint="请稍候";glyph="enter";
        }else if(text){
            boolean pending=m.autoEligible&&!m.heldDraft&&!m.unknown&&!paused&&!"manual".equals(m.group);
            title=pending?"等待文字确认":m.unknown?"请核对电脑":"已保留草稿";
            sub=pending?"等待输入法确认":"轻点大键校对文字";
            key=pending?"正在整理":"查看草稿";hint=pending?"输入法识别中":"轻点校对后再上屏";glyph="pen";
        }else if(paused){
            title="已暂停";sub="不会自动填入电脑";key="恢复上屏";hint="点击继续";glyph="play";
        }else if(m.directMic.running()&&!m.directMic.confirmed&&!m.directMic.alternate){
            title=m.imeName;sub="允许后即可用大键说话";
            key="接通语音键";hint="轻点一次授权";
        }else if(m.panel.warming){
            title="输入到 "+(m.name(m.live.slot).equals("未添加")?computer:m.name(m.live.slot));sub="正在准备"+m.imeName;
            key=m.tapping()?"点按说话":"按住说话";hint="准备中";
        }else if(!ime){
            title="准备语音输入";sub="轻点下方，唤起"+m.imeName;key="唤起输入法";hint="使用原生语音";
        }else if(m.wave.mode()==WaveHold.NATIVE){
            title=m.live.startup?"接通大键":"原生听写";sub=m.resumeKey.state.isEmpty()?"可用输入法听写，或接上已授权电脑恢复大键":m.resumeKey.state;key=m.live.startup?"恢复大键":"直接听写";hint="轻点查看方式";
        }else if(!m.wave.enabled()){
            boolean available=m.directMic.running();
            title=available?"本次尚未授权":"大按键尚未接通";
            sub=available?"允许后即可用整块区域说话":"请在电脑启动按键测试，或选择其他输入方式";
            key=available?"接通语音键":"设置大按键";hint=available?"轻点一次授权":"轻点查看方式";
        }else if(m.wave.direct()&&!m.directMic.verified){
            boolean detecting=m.directMic.checking;
            title=detecting?"正在核对语音键":"语音键未就绪";
            sub=m.directMic.status();boolean pick=sub.contains("定位");
            key=detecting?"正在检查":pick?"定位语音键":"重新检测";hint=detecting?"请稍候":pick?"点一下标记按住说话键":"点击核对语音键";
        }else{
            title=delivered?"已上屏":m.wave.problem?"请再试一次":m.wave.direct()?"输入到 "+m.name(m.live.slot):"按住下方说话";
            sub=delivered?computer+"   ·   "+receipt:m.wave.problem?m.wave.message:"松手后，文字填入电脑光标处";
            if(!delivered&&!m.wave.problem&&m.wave.direct()){
                if(m.name(m.live.slot).equals("未添加"))title="输入到"+computer;
                sub=m.panel.mounted?"上滑取消  ·  轻点此处设置":"请把电脑光标放到要输入的位置";
            }
            key=m.tapping()?"点按说话":"按住说话";hint=m.tapping()?"再点一次上屏":"松手上屏";
            if(!delivered&&!m.wave.problem&&m.tapping())sub="轻点开始，再点结束并上屏";

            if(m.wave.textMode()){
                if(!delivered){title="先开启输入法听写";sub="松手只上屏，请手动关麦";}
                key=m.tapping()?"点按传字":"按住传字";hint="输入法控制麦克风";
            }
        }
        // Keep one neutral caption in the same place through the whole cycle.
        // App state never replaces the actual words or the microphone.
        String status=title;
        if(pairing)status="首次授权   "+title;
        else if(!online)status=title;
        else if(holding)status=m.wave.cancelHint?"松手取消":m.wave.releasing?"确认文字中":"正在听写";
        else if(m.busy)status=m.desktopKeys.running?m.desktopKeys.hint():"正在上屏";
        else if(delivered){
            if(outcome.contains("已换行"))status="已上屏 · 已换行";
            else if(outcome.contains("不支持换行"))status="已上屏 · 此处不支持换行";
            else if(outcome.contains("换行"))status="已输入 · 换行待确认";
            else status=grade==3?"已上屏 · 已核对":"已输入 · 待核对";
        }else if(error&&!report.isEmpty())status=report;
        else if(text)status=m.unknown?"请核对电脑":m.autoEligible&&!m.heldDraft?"确认文字中":"已保留草稿";
        else if(m.wave.textWindow)status="等待输入法";
        else if(!report.isEmpty())status=report;
        else if(m.speech.local())status=m.speech.uncertain?"草稿待核对":m.speech.own()?"新增待上屏":"待上屏";
        else if(m.speech.history()||m.desktopKeys.canRestore()&&m.desktopKeys.available()==0)status="已删除 · 右滑恢复";
        else if(m.field.visible)status=m.field.hint();
        else if(m.speech.own())status=m.desktopKeys.ready()?"已上屏":"请核对电脑";
        else if(!paused&&!m.wave.problem&&m.directMic.available()&&m.directMic.verified&&ime)status="就绪";
        transcript.actions();
        if(!m.foreground)transcript.rest("","");
        else if(online&&!pairing&&(holding||text))transcript.show(status,m.wave.cancelHint||error);
        else {
            transcript.rest(status,m.speech.visible());
        }
        if(m.panel!=null&&m.panel.mounted)m.panel.labels();
        keys.refresh();context.sync();
        for(Button b:choices)b.setEnabled(!holding&&!m.busy&&!m.wave.textWindow);
        dial.setEnabled(!m.busy&&!pairing&&!m.waking||holding);dial.setFocusable(!m.busy);
        // Connection, recognition, send progress and acknowledgments stay above
        // the controls. The primary target only describes an available gesture.
        if(holding||m.busy||m.waking||m.searching||pairing||m.panel.warming||m.wave.textWindow||
            text&&m.autoEligible&&!m.heldDraft||m.directMic.checking||delivered){
            boolean talking=holding&&!m.wave.releasing;
            key=m.tapping()?(talking?"点按结束":"点按说话"):(talking?"松手上屏":"按住说话");
            hint=m.tapping()?(talking?"结束后上屏":"再点一次上屏"):(talking?"上滑取消":"松手上屏");
            glyph=talking&&m.tapping()?"stop":"mic";
            if(talking&&m.wave.cancelHint){key="松手取消";hint="移回继续";}
        }
        if(m.speech.staging()&&!m.wave.cancelHint){
            if(key.equals("松手上屏"))key="松手结束";
            if(hint.equals("松手上屏"))hint="松手保留";
            if(hint.equals("再点一次上屏"))hint="再点结束";
            if(hint.equals("结束后上屏"))hint="保留到预览";
        }
        dial.setContentDescription(key+"，"+hint);dial.update(key,hint,glyph,holding&&!m.wave.releasing);
    }
    @Override protected void onDetachedFromWindow(){clearReport();super.onDetachedFromWindow();}
    void expandPreview(){
        if(m.busy||m.wave.active||m.wave.textWindow||keys.pointer>=0)return;
        expanded=!expanded;
        transcript.expandState(expanded);m.pulse(0);
        requestLayout();
        transcript.view.post(transcript::tail);
    }
    // Keep the existing thumb position. The extra space above the button goes to
    // the transcript. Its lower edge can fit shortcuts without moving the button.
    void placeContext(boolean below,int slot){
        ViewGroup parent=below?well:reading;
        if(context.getParent()!=parent){
            ((ViewGroup)context.getParent()).removeView(context);
            if(below)well.addView(context,new FrameLayout.LayoutParams(-1,m.dp(36),Gravity.BOTTOM));
            else m.add(reading,context,-1,m.dp(36),6,0);
        }
        if(below){
            FrameLayout.LayoutParams lp=(FrameLayout.LayoutParams)context.getLayoutParams();
            lp.height=Math.min(m.dp(40),slot-m.dp(7));lp.bottomMargin=0;
        }
    }
    @Override protected void onMeasure(int w,int h){
        int width=MeasureSpec.getSize(w),height=MeasureSpec.getSize(h);
        int space=(int)(height/getResources().getDisplayMetrics().density);
        boolean large=space>=610,compact=space<462,tiny=space<333,flat=space<250;
        int x=Math.max(m.dp(width<m.dp(355)?12:18),(width-m.dp(530))/2);
        int padding=large?12:compact?4:8;
        head.setVisibility(!expanded&&space>=520?VISIBLE:GONE);
        route.setVisibility(space>=415?VISIBLE:GONE);
        int available=width-2*x-m.dp(m.tapping()?6:78);
        destination.setMaxWidth(available*52/100);engine.setMaxWidth(available*48/100);
        controls.setVisibility(m.panel!=null&&m.panel.mounted?GONE:VISIBLE);
        m.fit(controls,large?56:compact?43:49,large?20:compact?6:12);
        keys.setVisibility(space<228?GONE:VISIBLE);
        m.fit(keys,large?54:compact?43:48,large?12:compact?5:8);
        // Use the 3.11.0 anchor independently of which top rows the reader hides.
        int occupied=m.dp(padding)*2;
        if(space>=520)occupied+=m.dp(large?52:44);
        occupied+=m.dp(flat?36:compact?42:48)+m.dp(large?10:compact?0:6);
        if(space>=415)occupied+=m.dp(compact?38:48)+m.dp(large?6:2);
        for(View child:new View[]{controls,keys}){
            if(child.getVisibility()==GONE)continue;
            LayoutParams p=(LayoutParams)child.getLayoutParams();occupied+=p.height+p.topMargin+p.bottomMargin;
        }
        int free=Math.max(0,height-occupied);
        int gap=Math.min(free/8,m.dp(large?12:compact?6:9));
        int target=Math.min(m.dp(380),Math.round((width-x*2)*.93f));
        // Reserve a stable transcript viewport in both states. Text never shifts
        // the dial away from the finger that started this press.
        int usable=Math.max(0,free-gap);
        int reserve=Math.min(usable/2,Math.max(m.dp(large?150:compact?68:96),Math.round(usable*.412f)));
        int button=Math.max(0,Math.min(usable-reserve,Math.max(target,(int)(usable*.58f))));
        // This reference height also accounts for the actual keyboard and the
        // separate controls row. Compute it before changing any upper chrome.
        int trim=Math.min(Math.max(0,(button-m.dp(104))/2),Math.min(m.dp(54),Math.round(button*.155f)));
        boolean dock=trim>=m.dp(42);
        LayoutParams wp=(LayoutParams)well.getLayoutParams();wp.height=button-trim;wp.topMargin=gap;
        ((FrameLayout.LayoutParams)dial.getLayoutParams()).bottomMargin=trim;
        placeContext(dock,trim);
        context.fits=dock||usable-button>=m.dp(142);context.sync();
        setPadding(x,m.dp(large?10:compact?4:6),x,m.dp(padding));
        m.fit(head,large?48:42,0);
        modes.setVisibility(expanded?GONE:VISIBLE);
        m.fit(modes,flat?36:compact?42:46,large?6:compact?0:4);
        m.fit(route,compact?38:large?46:44,large?2:0);
        super.onMeasure(w,h);
    }
    /** No separate icon hit box, and no fixed center point required. */
    final class Dial extends View {
        final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);
        final Path path=new Path();
        final RectF rect=new RectF();
        String label="",hint="",symbol="";
        Art mark;
        boolean moving;
        int style=-1;
        Shader paintFill;
        Dial(){super(m);setFocusable(true);setClickable(true);setBackgroundColor(PAPER);setFilterTouchesWhenObscured(true);}
        @Override public CharSequence getAccessibilityClassName(){return Button.class.getName();}
        void update(String title,String help,String shape,boolean listening){
            label=title;hint=help;
            if(!symbol.equals(shape)){symbol=shape;mark=m.art(shape,WHITE,66);}
            moving=listening;invalidate();
        }
        @Override public boolean onTouchEvent(MotionEvent e){
            if(m.wave.touch(e)){
                int op=e.getActionMasked();
                setPressed(op==MotionEvent.ACTION_DOWN||op==MotionEvent.ACTION_MOVE);
                return true;
            }
            return super.onTouchEvent(e);
        }
        @Override public void setPressed(boolean pressed){
            if(pressed!=isPressed()){
                float scale=pressed?.977f:1f;
                animate().scaleX(scale).scaleY(scale).setDuration(pressed?80:145).start();
            }
            super.setPressed(pressed);invalidate();
        }
        @Override protected void onSizeChanged(int w,int h,int ow,int oh){style=-1;}
        void type(Canvas c,String s,float x,float y,float size,int color,boolean bold){
            p.setShader(null);p.setColor(color);p.setStyle(Paint.Style.FILL);
            p.setTextAlign(Paint.Align.CENTER);p.setTypeface(bold?Typeface.DEFAULT_BOLD:Typeface.DEFAULT);
            p.setTextSize(size);
            if(p.measureText(s)>getWidth()*.83f)p.setTextSize(size*getWidth()*.83f/p.measureText(s));
            c.drawText(s,x,y-(p.ascent()+p.descent())*.5f,p);
        }
        @Override protected void onDraw(Canvas c){
            float w=getWidth(),h=getHeight(),d=getResources().getDisplayMetrics().density;
            if(w<=2||h<=4||mark==null)return;
            boolean hold=m.wave.active&&!m.wave.releasing,pressed=hold||isPressed()&&!m.wave.releasing,cancel=hold&&m.wave.cancelHint;
            int next=cancel?2:pressed?1:0;
            if(next!=style){
                style=next;
                int[] colors=next==2?new int[]{0xffbe5353,0xff973641,0xff722433}:
                    next==1?new int[]{0xff10bf70,0xff05ab64,0xff068857}:
                    new int[]{0xff315f73,0xff21495e,0xff1b3349};
                paintFill=new LinearGradient(w*.1f,0,w*.67f,h,colors,new float[]{0f,.5f,1f},Shader.TileMode.CLAMP);
            }
            float r=Math.min(d*36,h*.22f),dy=pressed?Math.min(3*d,h*.03f):0,base=Math.min(4*d,h*.04f);
            p.setStyle(Paint.Style.FILL);p.setShader(null);p.setColor(next==2?0xff682634:next==1?0xff056b3c:0xff101e2b);
            c.drawRoundRect(0,dy,w,h,r,r,p);
            p.setShader(paintFill);c.drawRoundRect(0,dy,w,h-base+dy,r,r,p);p.setShader(null);
            p.setStyle(Paint.Style.STROKE);p.setStrokeWidth(Math.max(1,d*.8f));p.setColor(0x31ffffff);
            c.drawRoundRect(d,dy+d,w-d,h-base+dy-d,r,r,p);
            c.save();c.translate(0,dy);
            float face=h-base,mid=w/2;
            if(face>=94*d){
                float markSize=Math.min(49*d,Math.min(w*.19f,face*.255f));
                int left=Math.round(mid-markSize/2),top=Math.round(face*.30f-markSize/2);
                mark.setBounds(left,top,left+Math.round(markSize),top+Math.round(markSize));mark.draw(c);
                if(symbol.equals("mic")){
                    float beat=moving?(SystemClock.uptimeMillis()%1800)/1800f:0;
                    p.setStyle(Paint.Style.STROKE);p.setStrokeCap(Paint.Cap.ROUND);
                    float spacing=Math.min(w*.021f,markSize*.16f);
                    for(int j=0;j<2;j++)for(int k=0;k<9;k++){
                        float xx=mid+(j*2-1)*(markSize*.66f+spacing*k);
                        float wave=moving?.56f+.44f*(float)Math.sin(6.2832*(beat*2-k*.16+j*.24)):1f;
                        float length=(.038f+.18f*(float)Math.pow(Math.sin((k+1)*.82),2))*(1-k*.048f)*markSize*wave;
                        p.setColor(Color.argb(215-14*k,255,250,239));p.setStrokeWidth(Math.min(d*3.3f,spacing*.44f));
                        c.drawLine(xx,face*.30f-length,xx,face*.30f+length,p);
                    }
                }
                type(c,label,mid,face*.605f,Math.min(28*d,face*.165f),WHITE,true);
                type(c,hint,mid,face*.815f,Math.min(15*d,face*.105f),0xffe1f7f0,false);
            }else{
                type(c,label,mid,face*.39f,Math.min(26*d,face*.36f),WHITE,true);
                if(face>50*d)type(c,hint,mid,face*.75f,Math.min(14*d,face*.22f),0xffe1f7f0,false);
            }
            c.restore();
            if(moving&&isShown()&&android.animation.ValueAnimator.areAnimatorsEnabled())postInvalidateDelayed(44);
        }
    }
}

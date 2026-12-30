package cn.neobuddy.input;

import android.Manifest;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.os.*;
import android.provider.Settings;
import android.text.*;
import android.view.*;
import android.view.inputmethod.*;
import android.widget.*;
import org.json.JSONObject;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.*;

@SuppressWarnings("deprecation")
public class Main extends Activity {
    static final UUID SERVICE=UUID.fromString("922b0afd-29e4-4558-835b-bdd0764d8b76");
    static final String[] labels={"工作电脑","家庭电脑","电脑 3","电脑 4","电脑 5","电脑 6"};
    int registered(String address){
        for(int i=0;i<labels.length;i++)if(!address.isEmpty()&&address.equals(addr(i)))return i;
        return -1;
    }
    String profile(){return modes()+(on("breakHold")?"1":"0")+(on("context")?"1":"0");}
    final Usage usage=new Usage(this);
    final ResumeKey resumeKey=new ResumeKey(this);
    void changeBreak(){
        if(busy||wave.active||wave.textWindow)return;
        boolean next=!on("breakHold");
        pref.edit().putBoolean("breakHold",next).apply();pulse(0);radioState();
        say(!next?"已关闭段末换行":live!=null&&!live.cursor?"电脑端需更新到 3.9":"按住说，松手后换行",false);
    }
    void resultPulse(int type){
        if(type==5){
            pulse(0);ui.postDelayed(()->{if(readyForInput()&&!wave.active&&!busy)pulse(0);},125);
        }else pulse(type);
    }
    final FieldSync field=new FieldSync(this);
    final SpeechDraft speech=new SpeechDraft(this);
    final EditPreview trail=new EditPreview(this);
    final DraftVault vault=new DraftVault(this);
    long lastTick;
    void pulse(int kind){
        if(!on("buzz")||draft==null||!foreground)return;
        long now=SystemClock.uptimeMillis();
        if(kind==0&&now-lastTick<52||kind==4&&now-lastTick<90||kind==2&&now-lastTick<45)return;
        lastTick=now;
        int code=kind==0?HapticFeedbackConstants.CLOCK_TICK:HapticFeedbackConstants.KEYBOARD_TAP;
        if(Build.VERSION.SDK_INT>=30){
            if(kind==1)code=HapticFeedbackConstants.GESTURE_START;
            if(kind==2)code=HapticFeedbackConstants.GESTURE_END;
            if(kind==3)code=HapticFeedbackConstants.CONFIRM;
            if(kind==4)code=HapticFeedbackConstants.REJECT;
        }
        if(Build.VERSION.SDK_INT>=34&&kind==0)code=HapticFeedbackConstants.SEGMENT_FREQUENT_TICK;
        View target=radio!=null&&radioMode()?radio.dial:draft;
        target.performHapticFeedback(code);
    }
    String scene="";
    void scene(String target){
        scene=on("context")?target:"";if(radio!=null&&radio.context!=null)radio.context.sync();
    }
    final Handler ui=new Handler(Looper.getMainLooper());
    final ExecutorService workers=Executors.newCachedThreadPool(), serial=Executors.newSingleThreadExecutor();
    final ScheduledExecutorService clock=Executors.newSingleThreadScheduledExecutor();
    final Set<BluetoothSocket> sockets=Collections.synchronizedSet(new HashSet<>());
    BluetoothAdapter adapter;
    SharedPreferences pref;

    TextView state,info;
    LinearLayout modesBar;
    TextView dictateTab,talkTab,tapTab;
    final DeskKeys desktopKeys=new DeskKeys(this);
    DeskKeys.Row editKeys;
    boolean tapping(){return pref.getBoolean("tapTalk",false);}
    void selectMode(int index){
        if(busy||wave!=null&&wave.active)return;
        if(index!=2&&radioMode()&&wave!=null&&wave.textWindow)return;
        if(index!=2)pref.edit().putBoolean("tapTalk",index==1).apply();
        if(index!=2&&radioMode()){
            if(wave!=null&&wave.textWindow)return;
            radio.clearReport();radio.syncTabs();tabs();radioState();
            if(!radio.ime)keyboard();
        }else switchMode(index!=2);
    }
    final android.database.ContentObserver imeObserver=new android.database.ContentObserver(ui){
        @Override public void onChange(boolean self){
            if(isDestroyed()||draft==null)return;
            String prev=imePackage;identifyKeyboard();
            if(!prev.equals(imePackage)&&visible&&foreground&&hasWindowFocus()&&live!=null&&radioMode()){
                keyboard();radioState();
            }
        }
    };
    View submitGap;
    RadioPanel radio;
    VoiceStrip strip;
    WaveHold wave;
    DirectMic directMic;
    TalkPanel panel;
    String imePackage="";
    boolean doubao,restoreStrip;
    String imeName="当前输入法";
    boolean radioPaused,heldDraft;
    boolean radioMode(){return pref.getBoolean("talkMode",true);}
    boolean handsFree(){return radioMode()?!radioPaused&&!heldDraft&&(wave==null||!wave.active):auto.isChecked();}
    void identifyKeyboard(){
        String name="当前输入法",inputPkg="";boolean actualDoubao=false;
        try{
            String id=Settings.Secure.getString(getContentResolver(),Settings.Secure.DEFAULT_INPUT_METHOD);
            ComponentName component=id==null?null:ComponentName.unflattenFromString(id);
            String pkg=component==null?"":component.getPackageName().toLowerCase(Locale.ROOT);
            inputPkg=component==null?"":component.getPackageName();
            if(pkg.equals("com.bytedance.android.doubaoime")){name="豆包输入法";actualDoubao=true;}
            else if(pkg.equals("com.vivo.ai.ime.nex"))name="vivo 输入法";
            else if(pkg.equals("com.tencent.wetype"))name="微信输入法";
            else if(!pkg.isEmpty()){
                for(InputMethodInfo item:getSystemService(InputMethodManager.class).getEnabledInputMethodList())
                    if(item.getPackageName().equals(pkg)){
                        String label=String.valueOf(item.loadLabel(getPackageManager())).trim();
                        if(!label.isEmpty()&&label.length()<24)name=label;
                        break;
                    }
            }
        }catch(RuntimeException ignored){}
        if(!inputPkg.equals(imePackage)&&strip!=null){
            if(directMic!=null&&!imePackage.isEmpty()){
                directMic.spot.close();directMic.confirmed=directMic.running()&&directMic.permitted.contains(inputPkg);directMic.approved=directMic.confirmed?inputPkg:"";directMic.alternate=false;directMic.invalidate();
                directMic.diagnosis="";
            }
            if(wave!=null&&wave.active)wave.abort();
            strip.release(true);strip.failed=false;
            if(radioMode()&&live!=null)restoreStrip=true;
        }
        imePackage=inputPkg;doubao=actualDoubao;imeName=name;
        if(!inputPkg.isEmpty()&&directMic!=null&&directMic.running()&&!directMic.alternate&&
             !directMic.confirmed&&pref.getBoolean("allowIme."+inputPkg,false)){
            directMic.permitted.add(inputPkg);directMic.approved=inputPkg;directMic.confirmed=true;
        }
        refreshBar();
    }
    void chooseKeyboard(){
        suspend();
        getSystemService(InputMethodManager.class).showInputMethodPicker();
    }
    void pauseRelay(){
        if(busy)return;
        if(wave!=null&&wave.active){wave.abort();return;}
        suspend();radioPaused=!radioPaused;
        if(draft.length()>0)heldDraft=true;
        refreshBar();
        say(radioPaused?"自动上屏已暂停":heldDraft?"当前文字请手动填入，下一段自动上屏":"已恢复自动上屏",false);
    }
    boolean chatTarget(){return group.equals("gpt")||group.equals("fs")&&pref.getInt("fs",0)>0||group.equals("wx")&&pref.getInt("wx",0)>0;}
    void tabs(){
        boolean walk=radioMode();
        for(TextView tab:new TextView[]{talkTab,tapTab,dictateTab}){
            final int index=tab==talkTab?0:tab==tapTab?1:2;
            boolean chosen=walk?(index==(tapping()?1:0)):index==2;
            String text=index==0?"按住说":index==1?"点按说":"编辑听写";
            String icon=index==0?"radio":index==1?"tap":"pen";
            int color=chosen?TEAL:DIM;
            tab.setText(text);tab.setTextColor(color);tab.setSelected(chosen);ico(tab,icon,color,16,4);pad(tab,1,0);
            press(tab,chosen?SURFACE:0,13,()->selectMode(index));
        }
        currentShape=-1;root.requestLayout();
    }
    // The two screens share the Android input connection, never two competing drafts.
    void showMode(){
        boolean talk=radioMode();
        int background=talk?RadioPanel.PAPER:PAPER;
        page.setBackgroundColor(background);
        getWindow().setStatusBarColor(background);getWindow().setNavigationBarColor(background);
        getWindow().getDecorView().setSystemUiVisibility(talk||night?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        radio.clearReport();
        if(talk&&draft.getParent()!=page){
            editor.removeView(draft);
            page.addView(draft,0,new FrameLayout.LayoutParams(dp(2),dp(2)));
        }else if(!talk&&draft.getParent()!=editor){
            page.removeView(draft);
            editor.addView(draft,1,new LinearLayout.LayoutParams(-1,0,1));
        }
        draft.setShowSoftInputOnFocus(false);
        draft.setCursorVisible(!talk);draft.setVerticalScrollBarEnabled(!talk);
        draft.setImportantForAccessibility(talk?View.IMPORTANT_FOR_ACCESSIBILITY_NO:View.IMPORTANT_FOR_ACCESSIBILITY_YES);
        draft.setLongClickable(!talk);
        root.setVisibility(talk?View.GONE:View.VISIBLE);
        radio.setVisibility(talk?View.VISIBLE:View.GONE);
        tabs();radio.syncTabs();radio.refresh();
    }
    void radioState(){if(radio!=null&&radioMode())radio.refresh();}
    boolean changingToEdit;
    final Runnable finishEdit=()->{
        if(!changingToEdit||isDestroyed())return;
        changingToEdit=false;applyMode(false);
    };
    final Runnable openKeyboard=()->{
        if(this.visible&&radioMode()&&!changingToEdit&&this.draft!=null&&hasWindowFocus()&&this.draft.hasFocus()){
            panel.prepare();
            strip.open();directMic.scheduleCheck();
        }
    };
    void keyboard(){
        if(!visible||draft==null||!radioMode()||changingToEdit)return;
        if(directMic.running()&&!directMic.confirmed&&!directMic.alternate){radioState();return;}
        panel.prepare();draft.requestFocus();
        ui.removeCallbacks(openKeyboard);ui.postDelayed(openKeyboard,54);
    }
    void switchMode(boolean walk){
        if(changingToEdit||busy||wave!=null&&wave.active)return;
        if(walk==radioMode()){if(walk)keyboard();return;}
        ui.removeCallbacks(openKeyboard);
        if(!walk&&panel.mounted&&radio.ime){
            changingToEdit=true;
            directMic.cancel();
            getSystemService(InputMethodManager.class).hideSoftInputFromWindow(draft.getWindowToken(),0);
            ui.postDelayed(finishEdit,305);return;
        }
        applyMode(walk);
    }
    void applyMode(boolean walk){
        if(wave!=null)wave.abort();
        if(!walk){field.stop();getSystemService(InputMethodManager.class).hideSoftInputFromWindow(draft.getWindowToken(),0);}
        strip.release(false);restoreStrip=false;
        suspend();armed=previous=false;lastArm=0;armIndex++;
        heldDraft=draft.length()>0;radioPaused=false;
        pref.edit().putBoolean("talkMode",walk).apply();showMode();
        identifyKeyboard();if(walk){keyboard();field.start();}
        say(walk?(heldDraft?"原草稿已保留，请先确认文字":speech.staging()?"先预览，确认后上屏":"输入法确认文字后自动上屏"):"可校对、整理和手动填入",false);
        refreshBar();
    }
    @Override public void onWindowFocusChanged(boolean focused){
        super.onWindowFocusChanged(focused);
        if(draft==null)return;
        if(focused){
            identifyKeyboard();resumeKey.schedule();field.start();
            if(visible&&live!=null&&radioMode()){
                panel.prepare();
                if(restoreStrip||strip.preferred()&&!strip.shortened&&!strip.pending)keyboard();
                if(directMic!=null)directMic.scheduleCheck();
            }
            restoreStrip=false;
        }else{
            field.stop();resumeKey.cancel();if(wave!=null)wave.abort();
            if(directMic!=null&&wave!=null){directMic.spot.close();directMic.invalidate();}
            if(strip!=null&&(strip.pending||strip.shortened||panel.mounted)){
                restoreStrip=true;strip.release(false);
            }
            suspend();heldKey=false;radioState();
        }
    }
    // Only observe edits in our own field. The IME owns its microphone and gestures.
    class DictationField extends EditText{
        DictationField(){super(Main.this);setShowSoftInputOnFocus(false);}
        @Override public boolean onTouchEvent(MotionEvent e){
            boolean used=super.onTouchEvent(e);
            if(!radioMode()&&e.getActionMasked()==MotionEvent.ACTION_UP&&hasFocus()){
                getSystemService(InputMethodManager.class).showSoftInput(this,0);
            }
            return used;
        }
        // In radio mode the dial and status caption render the session.
        @Override protected void onDraw(Canvas c){if(!radioMode())super.onDraw(c);}
        @Override public boolean onKeyPreIme(int code,KeyEvent event){
            if(code==KeyEvent.KEYCODE_BACK&&strip!=null&&strip.shortened){
                if(event.getAction()==KeyEvent.ACTION_UP&&!event.isCanceled())strip.release(false);
                return true;
            }
            return super.onKeyPreIme(code,event);
        }
        long linkId;
        @Override public InputConnection onCreateInputConnection(EditorInfo info){
            InputConnection target=super.onCreateInputConnection(info);
            if(target==null)return null;
            long id=++linkId;
            return new InputConnectionWrapper(target,false){
                void settled(){
                    if(id==linkId&&draft==DictationField.this&&radioMode()){radioState();if(autoEligible)scheduleText();}
                }
                @Override public boolean commitText(CharSequence text,int cursor){
                    boolean ok=super.commitText(text,cursor);if(ok)settled();return ok;
                }
                @Override public boolean finishComposingText(){
                    boolean ok=super.finishComposingText();if(ok)settled();return ok;
                }
            };
        }
    }
    EditText draft;
    Button enter,submit;
    Switch auto;
    volatile int epoch;
    boolean visible,searching,busy,muting,armed,autoEligible,previous,unknown;
    boolean parked,waking;
    volatile boolean foreground;
    int heart,lockCycle,losses;
    final Runnable dropIdle=()->{if(parked&&!visible)stopLinks();};
    int draftHost=-1, revision=0;
    Link live;
    String original="";
    int armIndex;boolean ready;
    void scheduleText(){
        ui.removeCallbacks(commit);
        radioState();if(!autoEligible||!handsFree()||busy||!visible||unknown)return;
        ui.postDelayed(commit,waitMs());
    }
    final Runnable commit=this::tryCommit;
    void tryCommit(){
        if(group.equals("manual")&&!localSpeech()||live==null||!autoEligible||!handsFree()||busy||!armed||
            !readyForInput()||!hasWindowFocus()||unknown||draftHost!=live.slot)return;
        if(!ready||BaseInputConnection.getComposingSpanStart(draft.getText())>=0){
            ui.postDelayed(commit,110);return;
        }
        if(!draft.getText().toString().trim().isEmpty()){
            if(localSpeech())speech.collect();else send(false);
        }
    }
    int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    int sp(int n){return Math.round(n*getResources().getDisplayMetrics().scaledDensity);}
    int INK,DIM,TEAL,PAPER,MINT,WARN,SURFACE,LINE,FAINT,ACCENT,BTN,DEEP;
    boolean night;
    TextView heroLabel,heroHint,counter,historyTop,projectLabel,barName;
    LinearLayout root,hero,editor,top,toolsRow,bottom,mini,footer,topEdit;
    View divider;
    FrameLayout page;
    boolean shortView;
    int currentShape=-1;
    void colors(){
        int scheme=pref.getInt("appearance",0);
        night=scheme==2||(scheme==0&&(getResources().getConfiguration().uiMode&48)==32);
        INK=night?0xffeff0ff:0xff191d32;DIM=night?0xffb5bcd2:0xff636d84;FAINT=night?0xff9098ad:0xff8790a4;
        TEAL=night?0xff68e0ad:0xff096a4c;ACCENT=night?0xff68e0ad:0xff0a7450;BTN=night?0xff171337:Color.WHITE;
        MINT=night?0xff153a32:0xffddf6ea;DEEP=night?0xff88dfb5:0xff085e45;
        PAPER=night?0xff10111b:0xfff4f5fb;SURFACE=night?0xff1b1e2e:Color.WHITE;LINE=night?0xff2b3044:0xffe6e9f1;
        WARN=night?0xffffb18f:0xffad4a21;
    }
    GradientDrawable box(int color,int radius){GradientDrawable g=new GradientDrawable();g.setColor(color);g.setCornerRadius(dp(radius));return g;}
    Art art(String id,int color,int size){return new Art(id,color,dp(size));}
    void press(View v,int bg,int r,Runnable action){
        v.setBackground(new android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(night?0x33c2bfff:0x227464ec),box(bg,r),box(Color.WHITE,r)));
        v.setClickable(true);v.setFocusable(true);v.setOnClickListener(x->action.run());
    }
    LinearLayout column(){LinearLayout r=new LinearLayout(this);r.setOrientation(LinearLayout.VERTICAL);return r;}
    LinearLayout row(){LinearLayout r=new LinearLayout(this);r.setGravity(Gravity.CENTER_VERTICAL);return r;}
    void add(LinearLayout r,View v,int w,int h,int gap,float weight){
        LinearLayout.LayoutParams p=new LinearLayout.LayoutParams(w,h,weight);p.topMargin=dp(gap);r.addView(v,p);
    }
    void pad(View v,int x,int y){v.setPadding(dp(x),dp(y),dp(x),dp(y));}
    void gap(LinearLayout r,int n){add(r,new Space(this),dp(n),1,0,0);}
    void block(View v,int h,int gap){add(root,v,-1,dp(h),gap,0);}
    TextView label(String s,int size,int color,boolean bold){
        TextView v=new TextView(this);v.setText(s);v.setTextColor(color);v.setTextSize(size);v.setIncludeFontPadding(false);v.setGravity(Gravity.CENTER_VERTICAL);
        if(bold)v.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));return v;
    }
    TextView line(String s,int size,int color,boolean bold){
        TextView t=label(s,size,color,bold);t.setMaxLines(1);t.setHorizontallyScrolling(false);t.setEllipsize(TextUtils.TruncateAt.END);return t;
    }
    void ico(TextView t,String glyph,int color,int size,int space){
        t.setCompoundDrawablesRelative(art(glyph,color,size),null,null,null);t.setCompoundDrawablePadding(dp(space));
    }
    ImageView icon(String glyph,int color,int size){
        ImageView v=new ImageView(this);v.setImageDrawable(art(glyph,color,size));v.setScaleType(ImageView.ScaleType.CENTER);return v;
    }
    void miniButton(LinearLayout parent,String glyph,String title,int color,Runnable what){
        ImageView v=icon(glyph,color,21);v.setContentDescription(title);v.setTooltipText(title);press(v,0,22,()->{suspend();what.run();});
        add(parent,v,dp(43),dp(44),0,0);
    }
    Button button(String text,boolean accent,Runnable run){
        Button b=new Button(this,null,0){
            @Override protected void onDraw(Canvas c){
                android.graphics.drawable.Drawable left=getCompoundDrawables()[0];
                if(left==null){super.onDraw(c);return;}
                float space=left.getBounds().width()+getCompoundDrawablePadding();
                String tx=getText().toString();
                float tw=getPaint().measureText(tx);
                float x=(getWidth()-space-tw)/2;
                c.save();c.translate(Math.max(1,x),(getHeight()-left.getBounds().height())/2f);left.draw(c);c.restore();
                Paint p=getPaint();p.setColor(getCurrentTextColor());c.drawText(tx,Math.max(1,x)+space,getHeight()/2f-(p.descent()+p.ascent())/2,p);
            }
        };b.setAllCaps(false);b.setMinWidth(0);b.setMinimumWidth(0);b.setMinHeight(0);b.setMinimumHeight(0);
        b.setText(text);b.setTextSize(16);b.setTextColor(accent?BTN:DEEP);b.setGravity(Gravity.CENTER);b.setMaxLines(1);b.setHorizontallyScrolling(false);
        b.setTypeface(Typeface.create("sans-serif-medium",Typeface.NORMAL));b.setIncludeFontPadding(false);b.setStateListAnimator(null);
        b.setAutoSizeTextTypeUniformWithConfiguration(11,16,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        press(b,accent?ACCENT:MINT,16,run);pad(b,6,0);return b;
    }
    void say(String s,boolean err){
        if(info==null)return;
        if(radio!=null&&radioMode())radio.feedback(s,err);
        info.setText(s);info.setTextColor(err?WARN:DIM);info.setContentDescription(s);
        if(err&&!radioMode()&&s.length()>24&&visible&&hasWindowFocus())Toast.makeText(this,s,Toast.LENGTH_SHORT).show();
    }
    void configureSwitch(Switch sw){
        sw.setSwitchMinWidth(dp(44));sw.setShowText(false);
        int[][] states={{android.R.attr.state_checked},{}};
        sw.setThumbTintList(new android.content.res.ColorStateList(states,new int[]{ACCENT,night?0xffc8c9da:0xfffbfcff}));
        sw.setTrackTintList(new android.content.res.ColorStateList(states,new int[]{night?0xff954424:0xffffc0a3,night?0xff46495f:0xffcbd1df}));
    }
    void status(){
        if(heroLabel==null)return;
        String s=String.valueOf(state.getText());boolean ok=live!=null&&s.startsWith("●");
        heroLabel.setText(ok?labels[live.slot]:s.replace("＋  ","").replace("添加工作电脑或家庭电脑","添加电脑"));
        heroHint.setText(ok?(kind().isEmpty()?"":kind()+"   ·   ")+name(live.slot):s.contains("确认配对")?"只接受相同的配对码":s.contains("未连接")?"点此重试":"蓝牙连接");
        state.setTextColor(ok?0xffbafae1:0xffe0dffd);
        state.setCompoundDrawablesRelative(art("dot",ok?0xff61e7b1:0xffdfd9ff,17),null,null,null);
        state.setCompoundDrawablePadding(dp(2));
        barName.setText(shortView?(ok?labels[live.slot]:s.contains("确认配对")?s.substring(s.length()-6):"连接电脑"):"VibeVoice");
        radioState();
        if(ok)hero.setContentDescription("切换电脑，已连接"+labels[live.slot]);else hero.setContentDescription(s);
    }
    String kind(){
        return group.equals("gpt")?"Codex / ChatGPT":group.equals("wx")?"微信":group.equals("fs")?"飞书":group.equals("test")?"电脑试打区":group.equals("note")?"记事本":group.equals("other")?"文本框":group.equals("manual")?"需确认":group.equals("doc")?"文档":group.equals("web")?"浏览器":group.equals("sheet")?"表格":"";
    }
    void refreshBar(){
        if(counter==null||auto==null)return;
        int n=Character.codePointCount(draft.getText(),0,draft.length());
        counter.setText(n+" 字"+(n>4096&&live!=null&&live.blocks?" · 分段填入":""));counter.setTextColor(n>4096&&(live==null||!live.blocks)?WARN:FAINT);
        projectLabel.setText(on("raw")?"原文":PROJECTS[pref.getInt("project",0)]);
        detail.setText(auto.isChecked()?"自动  "+(waitMs()%1000==0?(""+waitMs()/1000):Float.toString(waitMs()/1000f))+" s":"自动填入");
        if(live!=null&&heroHint!=null)heroHint.setText((kind().isEmpty()?"":kind()+"   ·   ")+name(live.slot));
        boolean walk=radioMode();
        if(!busy)enter.setText(group.equals("manual")?"确认后填入":"填入电脑");
        radioState();
        desktopKeys.paint();
        boolean chat=!walk&&live!=null&&(chatTarget()||live.version<2);
        submit.setVisibility(chat?View.VISIBLE:View.GONE);submitGap.setVisibility(chat?View.VISIBLE:View.GONE);
    }
    void fit(View v,int h,int gap){
        LinearLayout.LayoutParams p=(LinearLayout.LayoutParams)v.getLayoutParams();p.height=dp(h);p.topMargin=dp(gap);
    }
    class Deck extends LinearLayout {
        Deck(){super(Main.this);setOrientation(VERTICAL);}
        protected void onMeasure(int w,int h){
            int height=MeasureSpec.getSize(h);int width=MeasureSpec.getSize(w);
            int space=Math.round(height/getResources().getDisplayMetrics().density);
            int variant=space<270?0:space<338?1:space<421?2:space<546?3:space<662?4:space<758?5:6;
            int shape=space*10+(width<dp(356)?1:0);
            if(shape!=currentShape){
                currentShape=shape;shortView=variant<=2;
                boolean full=variant>=4;
                int x=width<dp(356)?12:18;
                setPadding(dp(x),dp(full?10:2),dp(x),dp(full?14:6));
                top.setVisibility(variant==0?GONE:VISIBLE);fit(top,full?55:44,0);
                hero.setVisibility(shortView?GONE:VISIBLE);fit(hero,full?108:68,full?10:4);
                state.setVisibility(full?VISIBLE:GONE);heroLabel.setTextSize(full?23:18);
                hero.setPadding(dp(18),dp(full?12:4),dp(18),dp(full?12:4));
                topEdit.setVisibility(variant<2?GONE:VISIBLE);fit(topEdit,full?49:39,0);
                footer.setVisibility(variant==0?GONE:VISIBLE);fit(footer,full?48:40,0);
                divider.setVisibility(variant==0?GONE:VISIBLE);
                ((LinearLayout.LayoutParams)editor.getLayoutParams()).topMargin=dp(full?15:6);
                toolsRow.setVisibility(variant<=1?GONE:VISIBLE);fit(toolsRow,full?69:54,full?7:2);
                mini.setVisibility(variant>=5?VISIBLE:GONE);fit(mini,variant==6?157:104,6);
                recentTail.setVisibility(variant==6?VISIBLE:GONE);
                info.setVisibility(variant==0?GONE:VISIBLE);fit(info,full?35:27,0);fit(bottom,full?57:49,0);
                    draft.setTextSize(pref.getInt("textsize",19));
                modesBar.setVisibility(variant==0?GONE:VISIBLE);fit(modesBar,full?47:40,full?11:3);
                ((LinearLayout.LayoutParams)editor.getLayoutParams()).topMargin=dp(full?10:5);
                mini.setVisibility(space>=725?VISIBLE:GONE);
                fit(mini,space>=800?157:104,5);
                recentTail.setVisibility(space>=800?VISIBLE:GONE);
                if(space<408)toolsRow.setVisibility(GONE);
                if(space>=421&&space<500){hero.setVisibility(GONE);shortView=true;}
                if(space>=546&&space<605){fit(hero,68,3);state.setVisibility(GONE);hero.setPadding(dp(18),dp(3),dp(18),dp(3));}
                if(variant<2)footer.setVisibility(GONE);
                editKeys.setVisibility(space>=210?VISIBLE:GONE);
                fit(editKeys,space>=515?48:41,0);
                fit(bottom,full?55:45,space>=240?6:2);
                if(space<485)toolsRow.setVisibility(GONE);
                if(space<350){footer.setVisibility(GONE);divider.setVisibility(GONE);}
                if(space<570){hero.setVisibility(GONE);shortView=true;}
                if(space>=570&&space<670)fit(hero,68,4);
                if(space<756)mini.setVisibility(GONE);
                bottom.setVisibility(VISIBLE);
                status();
            }
            super.onMeasure(w,h);
        }
    }
    void tool(String glyph,String title,Runnable action){
        LinearLayout tile=column();tile.setGravity(Gravity.CENTER);TextView t=line(title,12,DIM,true);t.setGravity(Gravity.CENTER);
        add(tile,icon(glyph,INK,22),dp(23),dp(23),0,0);add(tile,t,-1,-2,4,0);
        press(tile,0,16,()->{if(!busy){suspend();action.run();}});add(toolsRow,tile,0,-1,0,1);
    }
    TextView recentTail;
    void buildScreen(){
        colors();
        Window window=getWindow();
        window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN|
            (Build.VERSION.SDK_INT>=30?WindowManager.LayoutParams.SOFT_INPUT_ADJUST_NOTHING:WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE));
        window.setStatusBarColor(PAPER);window.setNavigationBarColor(PAPER);
        window.getDecorView().setSystemUiVisibility(night?0:View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR|View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        radio=null;
        page=new FrameLayout(this);page.setBackgroundColor(PAPER);
        if(Build.VERSION.SDK_INT>=30){
            window.setDecorFitsSystemWindows(false);
            page.setOnApplyWindowInsetsListener((v,in)->{
                android.graphics.Insets p=in.getInsets(WindowInsets.Type.systemBars()|WindowInsets.Type.displayCutout()|WindowInsets.Type.ime());
                boolean reduced=strip!=null&&strip.shortened;
                v.setPadding(p.left,p.top,p.right,reduced?strip.bottom:p.bottom);
                if(radio!=null)radio.setIme(reduced||in.isVisible(WindowInsets.Type.ime()));
                return WindowInsets.CONSUMED;
            });
        }
        if(Build.VERSION.SDK_INT<30)page.getViewTreeObserver().addOnGlobalLayoutListener(()->{
            if(radio==null)return;
            Rect area=new Rect();page.getWindowVisibleDisplayFrame(area);
            radio.setIme(page.getRootView().getHeight()-area.bottom>dp(90));
        });
        root=new Deck();page.addView(root,new FrameLayout.LayoutParams(-1,-1));setContentView(page);
        top=row();barName=line("语音上屏",21,INK,true);barName.setTypeface(Typeface.DEFAULT_BOLD);ico(barName,"logo",TEAL,32,10);
        barName.setAutoSizeTextTypeUniformWithConfiguration(13,21,1,android.util.TypedValue.COMPLEX_UNIT_SP);press(barName,0,12,this::devices);add(top,barName,0,-1,0,1);
        miniButton(top,"desktop","连接电脑",INK,this::devices);
        miniButton(top,"history","历史记录",INK,this::history);
        miniButton(top,"settings","设置",INK,this::options);block(top,54,0);
        hero=column();hero.setGravity(Gravity.CENTER_VERTICAL);hero.setBackground(new Art("wave",0,0));
        hero.setOnClickListener(v->{if(!busy){if(live!=null)devices();else state.performClick();}});
        state=new TextView(this){
            @Override public void setText(CharSequence s,BufferType type){
                super.setText(s,type);
                if(this==Main.this.state&&heroHint!=null)status();
            }
            @Override protected void onDraw(Canvas c){
                CharSequence s=getText();
                if(s!=null&&s.toString().startsWith("●")){
                    Paint p=getPaint();p.setColor(0xffadf7d7);c.drawCircle(dp(5),getHeight()/2f,dp(3),p);
                    c.drawText("蓝牙已连接",dp(15),getHeight()/2f-(p.descent()+p.ascent())/2,p);
                }else{Paint p=getPaint();p.setColor(0xffd4d2ff);c.drawCircle(dp(5),getHeight()/2f,dp(3),p);c.drawText("设备连接",dp(15),getHeight()/2f-(p.descent()+p.ascent())/2,p);}
            }
        };
        state.setSingleLine();state.setTextSize(12);state.setOnClickListener(v->{if(live!=null)devices();else if(!busy)start(-1,false);});
        add(hero,state,-1,dp(20),0,0);
        state.setText("正在连接…");heroLabel=line("正在检查蓝牙",23,Color.WHITE,true);heroLabel.setTypeface(Typeface.DEFAULT_BOLD);
        heroLabel.setMaxWidth(dp(215));heroLabel.setAutoSizeTextTypeUniformWithConfiguration(12,22,1,android.util.TypedValue.COMPLEX_UNIT_SP);
        heroLabel.setCompoundDrawablesRelative(null,null,art("arrow",0xcedee5ff,16),null);heroLabel.setCompoundDrawablePadding(dp(5));
        add(hero,heroLabel,-2,dp(34),1,0);
        heroHint=line("蓝牙连接",12,0xffd2d3f6,false);heroHint.setMaxWidth(dp(235));add(hero,heroHint,-2,dp(19),0,0);
        block(hero,108,10);
        modesBar=row();modesBar.setBackground(box(night?0xff282b40:0xffe7e9f3,16));pad(modesBar,4,4);
        dictateTab=button("编辑听写",false,()->{});talkTab=button("按住说",false,()->{});tapTab=button("点按说",false,()->{});
        for(TextView tab:new TextView[]{talkTab,tapTab,dictateTab}){tab.setGravity(Gravity.CENTER);add(modesBar,tab,0,-1,0,1);}
        block(modesBar,47,11);tabs();
        editor=column();GradientDrawable card=box(SURFACE,22);card.setStroke(Math.max(1,dp(1)),LINE);editor.setBackground(card);
        editor.setOutlineProvider(ViewOutlineProvider.BACKGROUND);editor.setClipToOutline(true);
        topEdit=row();pad(topEdit,16,0);
        projectLabel=line("通用",14,TEAL,true);ico(projectLabel,"book",TEAL,17,6);
        projectLabel.setCompoundDrawablesRelative(art("book",TEAL,17),null,art("chev",TEAL,14),null);
        press(projectLabel,0,9,this::projects);add(topEdit,projectLabel,-2,-1,0,0);
        detail=line("自动填入",13,DIM,false);detail.setGravity(Gravity.CENTER_VERTICAL|Gravity.END);
        detail.setOnClickListener(v->delays());add(topEdit,detail,0,-1,0,1);gap(topEdit,8);
        auto=new Switch(this);auto.setContentDescription("自动填入");configureSwitch(auto);auto.setChecked(pref.getBoolean("auto",false));
        auto.setOnCheckedChangeListener((v,yes)->{pref.edit().putBoolean("auto",yes).apply();suspend();refreshBar();say(yes?"停顿后自动填入，发送仍需手动确认":"已切换为手动填入",false);});
        add(topEdit,auto,-2,-1,0,0);add(editor,topEdit,-1,dp(48),0,0);
        draft=new DictationField();draft.setHint("说完后可在这里校对…");draft.setBackgroundColor(0);
        draft.setTextColor(INK);draft.setHintTextColor(FAINT);draft.setHighlightColor(0x44fb6328);
        draft.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE|InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        draft.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI|EditorInfo.IME_FLAG_NO_FULLSCREEN);
        draft.setGravity(Gravity.TOP|Gravity.START);draft.setSaveEnabled(false);draft.setLineSpacing(dp(4),1f);draft.setVerticalScrollBarEnabled(true);
        draft.setPadding(dp(17),dp(8),dp(17),dp(8));if(Build.VERSION.SDK_INT>=29){GradientDrawable cursor=box(ACCENT,1);cursor.setSize(dp(2),dp(25));draft.setTextCursorDrawable(cursor);}
        add(editor,draft,-1,0,0,1);
        divider=new View(this);divider.setBackgroundColor(LINE);LinearLayout.LayoutParams edge=new LinearLayout.LayoutParams(-1,Math.max(1,dp(1)));edge.setMargins(dp(16),0,dp(16),0);editor.addView(divider,edge);
        footer=row();footer.setPadding(dp(17),0,dp(6),0);counter=line("0 字",13,FAINT,false);add(footer,counter,0,-1,0,1);
        miniButton(footer,"undo","撤销",DIM,()->step(true));miniButton(footer,"redo","重做",DIM,()->step(false));miniButton(footer,"eye","查看上屏预览",DIM,this::preview);
        miniButton(footer,"bin","清空草稿",DIM,()->{if(!busy&&draft.length()>0){original=on("nohistory")?"":draft.getText().toString();replaceDraft("");}});
        add(editor,footer,-1,dp(46),0,0);add(root,editor,-1,0,14,1);
        toolsRow=row();
        tool("focus","找光标",()->desk("focus"));tool("chat","短语",()->radio.context.more());tool("grid","模板",this::templates);
        tool("pen","整理",this::polish);tool("more","更多",this::moreTools);block(toolsRow,68,8);
        mini=column();
        recentTail=line("",14,DIM,false);refreshChips();block(mini,155,5);
        info=line("",12,DIM,false);info.setGravity(Gravity.CENTER);info.setOnClickListener(v->{if(info.getText().length()>0)Toast.makeText(this,info.getText(),Toast.LENGTH_LONG).show();});block(info,34,0);
        editKeys=desktopKeys.new Row(false);block(editKeys,46,0);
        bottom=row();enter=button("填入电脑",true,()->send(false));submit=button("填入并发送",false,()->send(true));
        ico(enter,"enter",BTN,20,7);ico(submit,"send",DEEP,19,7);
        add(bottom,enter,0,-1,0,1);gap(bottom,11);submitGap=bottom.getChildAt(1);add(bottom,submit,0,-1,0,1);block(bottom,56,0);
        panel=new TalkPanel(this);strip=new VoiceStrip(this);wave=new WaveHold(this);radio=new RadioPanel(this);
        page.addView(radio,new FrameLayout.LayoutParams(-1,-1));
        showMode();keepScreen();refreshBar();
    }

    // Panels share the same type scale, spacing, colors and touch targets.
    class Sheet {
        Dialog d;
        LinearLayout body,stack;
        ScrollView scroll;
        TextView header;
        Sheet(String title){
            suspend();d=new Dialog(Main.this,android.R.style.Theme_Material_Light_NoActionBar);
            d.requestWindowFeature(Window.FEATURE_NO_TITLE);d.setCanceledOnTouchOutside(true);
            Window w=d.getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0));w.setDimAmount(.38f);w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            w.setGravity(Gravity.BOTTOM);w.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
            w.setNavigationBarColor(PAPER);w.setStatusBarColor(Color.TRANSPARENT);
            if(Build.VERSION.SDK_INT>=30)w.setDecorFitsSystemWindows(true);
            LinearLayout panel=column();panel.setPadding(dp(18),dp(10),dp(18),dp(14));
            GradientDrawable bg=box(PAPER,0);float r=dp(26);bg.setCornerRadii(new float[]{r,r,r,r,0,0,0,0});panel.setBackground(bg);
            View grip=new View(Main.this);grip.setBackground(box(night?0xff444963:0xffd3d6e3,4));
            LinearLayout.LayoutParams h=new LinearLayout.LayoutParams(dp(38),dp(4));h.gravity=Gravity.CENTER_HORIZONTAL;panel.addView(grip,h);
            LinearLayout bar=row();header=line(title,21,INK,true);header.setTypeface(Typeface.DEFAULT_BOLD);add(bar,header,0,-1,0,1);
            miniButton(bar,"close","关闭",DIM,d::dismiss);add(panel,bar,-1,dp(55),3,0);
            stack=panel;body=column();scroll=new ScrollView(Main.this);scroll.setVerticalScrollBarEnabled(false);scroll.addView(body);
            add(panel,scroll,-1,-2,0,0);
            FrameLayout cap=new FrameLayout(Main.this){
                protected void onMeasure(int a,int b){
                    int max=(int)(getResources().getDisplayMetrics().heightPixels*.88f);
                    int h=MeasureSpec.getMode(b)==MeasureSpec.UNSPECIFIED?max:Math.min(MeasureSpec.getSize(b),max);
                    super.onMeasure(a,MeasureSpec.makeMeasureSpec(h,MeasureSpec.AT_MOST));
                }
            };
            cap.addView(panel,new FrameLayout.LayoutParams(-1,-2));
            if(Build.VERSION.SDK_INT>=35)cap.setOnApplyWindowInsetsListener((v,in)->{
                android.graphics.Insets nav=in.getInsets(WindowInsets.Type.navigationBars()|WindowInsets.Type.displayCutout());
                panel.setPadding(dp(18)+nav.left,dp(10),dp(18)+nav.right,dp(12)+nav.bottom);return in;
            });
            d.setContentView(cap);w.setLayout(-1,-2);
            d.setOnDismissListener(v->{suspend();refreshBar();});
        }
        void show(){d.show();d.getWindow().setLayout(-1,-2);}
        void text(String text){TextView t=label(text,14,DIM,false);t.setLineSpacing(dp(4),1f);pad(t,3,7);add(body,t,-1,-2,1,0);}
        void section(String title){TextView t=label(title,13,DIM,true);pad(t,4,3);add(body,t,-1,dp(34),6,0);}
        LinearLayout item(String g,String title,String sub){
            LinearLayout r=row();pad(r,14,10);r.setMinimumHeight(dp(56));
            if(g!=null){ImageView i=icon(g,TEAL,20);add(r,i,dp(24),dp(30),0,0);gap(r,12);}
            LinearLayout labels=column();TextView t=label(title,16,INK,true);add(labels,t,-1,-2,0,0);
            if(sub!=null&&!sub.isEmpty()){TextView second=label(sub,13,DIM,false);second.setLineSpacing(dp(2),1);add(labels,second,-1,-2,4,0);}
            add(r,labels,0,-2,0,1);gap(r,7);add(body,r,-1,-2,5,0);r.setBackground(box(SURFACE,15));return r;
        }
        void go(String g,String title,String sub,Runnable action){
            LinearLayout r=item(g,title,sub);add(r,icon("arrow",FAINT,15),dp(16),dp(22),0,0);
            press(r,SURFACE,15,()->{d.dismiss();action.run();});
        }
        void choice(String title,String sub,boolean selected,Runnable action){
            LinearLayout r=item(null,title,sub);add(r,icon(selected?"check":"",selected?TEAL:LINE,20),dp(24),dp(24),0,0);
            press(r,selected?MINT:SURFACE,15,()->{d.dismiss();action.run();});
        }
        void toggle(String g,String name,String desc,String key,Runnable after){
            LinearLayout r=item(g,name,desc);Switch s=new Switch(Main.this);configureSwitch(s);s.setContentDescription(name);
            s.setChecked(on(key));add(r,s,-2,dp(31),0,0);press(r,SURFACE,15,s::toggle);
            s.setOnCheckedChangeListener((b,v)->{pref.edit().putBoolean(key,v).apply();after.run();});
        }
        void primary(String text,Runnable run){Button b=button(text,true,run);add(body,b,-1,dp(50),14,0);}
        void action(String text,Runnable run){Button b=button(text,false,run);add(body,b,-1,dp(48),10,0);}
        void danger(String text,Runnable run){TextView t=line(text,15,night?0xffffa8a1:0xffbc3945,true);t.setGravity(Gravity.CENTER);
            press(t,0,12,()->{d.dismiss();run.run();});add(body,t,-1,dp(46),8,0);}
    }
    void confirm(String title,String explanation,String verb,Runnable ok){
        Sheet s=new Sheet(title);s.text(explanation);s.primary(verb,()->{s.d.dismiss();ok.run();});s.action("取消",s.d::dismiss);s.show();
    }
    EditText entry(String hint,String val){
        EditText e=new EditText(this);e.setTextColor(INK);e.setHintTextColor(FAINT);e.setBackground(box(SURFACE,14));pad(e,14,12);
        e.setTextSize(16);e.setHint(hint);e.setText(val);e.setSaveEnabled(false);e.setSingleLine(true);e.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);return e;
    }
    void devices(){
        if(busy)return;suspend();
        if(!allowed()){if(Build.VERSION.SDK_INT>=31)requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},9);return;}
        Sheet s=new Sheet("连接电脑");
        s.go("pulse","自动识别电脑","优先最近有人操作的电脑，接近时优先上次选择",()->start(-1,false));
        s.text("偏好随手机切换，词库和短语只保留在手机。"+(live!=null&&live.suite?"此电脑已接收偏好":"电脑端 3.8 起可同步换行与应用快捷操作。"));
        for(int p=0;p<labels.length;p++){
            if(p>1&&addr(p).isEmpty())continue;
            int slot=p;boolean ok=live!=null&&live.slot==slot;
            s.go("desktop",labels[p]+(ok?"   ·   已连接":""),addr(p).isEmpty()?"添加已配对的电脑":name(p),()->{
                if(addr(slot).isEmpty()){pick(slot);return;}
                Sheet menu=new Sheet(labels[slot]);menu.text(name(slot));
                menu.go("bolt",ok?"已连接":"连接这台电脑",ok?"正在使用，无需再次配对":"直接使用已有授权",()->{if(!ok)start(slot,false);});menu.go("desktop","更换电脑","",()->pick(slot));
                menu.danger("移除绑定",()->confirm("移除"+labels[slot]+"？","电脑端也要解除原来的授权，之后才能重新绑定。","移除",()->{
                    pref.edit().remove("identity."+addr(slot)).remove("addr"+slot).remove("label"+slot).remove("key"+slot).apply();start(-1,false);
                }));menu.show();
            });
        }
        for(int i=2;i<labels.length;i++)if(addr(i).isEmpty()){
            final int next=i;s.go("plus","添加其他电脑","最多保存六台电脑",()->pick(next));break;
        }
        s.go("plus","系统蓝牙配对","先配对，再从上方选择电脑",()->startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));
        s.toggle(null,"锁屏保持连接","锁屏时暂停文字输入，解锁后自动恢复","lockLink",this::syncService);
        if(live!=null)s.go("focus","检测连接速度","测量 5 次蓝牙往返时间",()->ui.postDelayed(this::speed,180));
        s.show();
    }
    void pick(int slot){
        if(adapter==null||!adapter.isEnabled()){startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS));return;}
        Sheet s=new Sheet("添加"+labels[slot]);
        for(BluetoothDevice dev:adapter.getBondedDevices()){
            int known=registered(dev.getAddress());if(known>=0&&known!=slot)continue;
            BluetoothClass bc=dev.getBluetoothClass();
            if(bc!=null&&bc.getMajorDeviceClass()!=BluetoothClass.Device.Major.COMPUTER&&bc.getMajorDeviceClass()!=BluetoothClass.Device.Major.UNCATEGORIZED)continue;
            s.go("desktop",dev.getName(),"蓝牙地址末四位  "+dev.getAddress().replace(":","").substring(8),()->{
                String address=dev.getAddress(),prior=addr(slot);
                for(int i=0;i<labels.length;i++)if(i!=slot&&address.equals(addr(i))){
                    if(live==null||live.slot!=i)start(i,false);
                    else say("已通过"+labels[i]+"连接，无需重复添加",false);
                    return;
                }
                if(!address.equals(prior)){
                    SharedPreferences.Editor change=pref.edit();
                    if(!prior.isEmpty())change.putString("identity."+prior,pref.getString("key"+slot,""));
                    String saved=pref.getString("identity."+address,"");
                    change.putString("addr"+slot,address).putString("label"+slot,dev.getName())
                        .putString("key"+slot,saved.isEmpty()?UUID.randomUUID().toString():saved).apply();
                }else if(live!=null&&live.slot==slot)return;
                start(slot,false);
            });
        }
        s.go("plus","配对新电脑","",()->startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));s.show();
    }
    void quickPhrases(){
        Sheet s=new Sheet("常用短语");
        s.go("pen","管理短语","每行一句，点击短语可插入光标处",()->editList(false));
        if(draft.length()>0)s.go("star","收藏现在的草稿","",()->star(draft.getText().toString()));
        for(String p:pref.getString("short",Phrases.SHORT).split("\n")){
            String t=p.trim();if(!t.isEmpty())s.go(null,t,"",()->addAtCursor(t));
        }
        s.show();
    }
    void editList(boolean words){
        Sheet s=new Sheet(words?"自定义词库":"常用短语");
        String k=words?"dict":"short";
        s.text(words?"每行一组，用等号分隔。自定义词优先，同一位置先匹配较长的词。":"每行一句。常用的放在前面，修改后立即生效。");
        EditText f=entry(words?"原词=替换词":"输入短语",pref.getString(k,words?Phrases.DEFAULTS:Phrases.SHORT));
        f.setSingleLine(false);f.setInputType(InputType.TYPE_CLASS_TEXT|InputType.TYPE_TEXT_FLAG_MULTI_LINE);
        f.setGravity(Gravity.TOP);f.setMaxLines(9);f.setMinLines(4);add(s.body,f,-1,-2,6,0);
        s.primary("保存",()->{
            String text=f.getText().toString();
            if(f.length()>16000||text.split("\n").length>500){f.setError("最多 500 行、16000 字");return;}
            if(words)for(String z:text.split("\n")){String a=z.trim();int i=a.indexOf('=');if(!a.isEmpty()&&(i<=0||i==a.length()-1)){f.setError("每行请写成 原词=替换词");return;}}
            pref.edit().putString(k,text).apply();refreshChips();s.d.dismiss();say("已保存在这部手机上",false);
        });s.show();
    }
    void moreTools(){
        Sheet s=new Sheet("更多工具");
        s.go("clip","复制到电脑","保留换行，不自动粘贴",this::copyToPc);
        s.go("eye","上屏预览","查看即将填入的文字",this::preview);
        s.go("star","收藏草稿","添加到常用短语",()->star(draft.getText().toString()));
        s.go("undo","恢复上一段",original.isEmpty()?"暂时没有可恢复的内容":"替换当前草稿，可撤销",()->{if(!original.isEmpty())replaceDraft(original);});
        s.go("book","自定义词库","",()->editList(true));
        s.go("pulse","连接测速","",()->ui.postDelayed(this::speed,180));s.go("settings","设置","",this::options);s.show();
    }
    void projects(){
        Sheet s=new Sheet("项目词库");
        String[] caption={"使用自定义纠错词","Creo、FloTHERM、TEC 与常用单位","ESP32、GPIO、PWM 与常用单位"};
        for(int i=0;i<3;i++){
            int k=i;s.choice(PROJECTS[i],caption[i],!on("raw")&&pref.getInt("project",0)==i,()->{
                pref.edit().putInt("project",k).putBoolean("raw",false).apply();refreshBar();say("已切换到"+PROJECTS[k],false);
            });
        }
        s.choice("原文","跳过纠错和语气词处理",on("raw"),()->{pref.edit().putBoolean("raw",true).apply();refreshBar();});
        s.go("pen","编辑自定义词","",()->editList(true));s.show();
    }
    void delays(){
        boolean walk=radioMode();Sheet s=new Sheet(walk?"松手后等待":"自动填入");
        s.text("从输入法确认文字后开始计时。若长句经常被分成多段，可适当调慢。不会自动发送消息。");
        String[] tags={"快速","短句","日常","慢速","长句","长段落"};int selected=waitMs();
        for(int j=0;j<WAITS.length;j++){int delay=WAITS[j];s.choice(tags[j]+"    "+(delay<1000?delay+" 毫秒":Float.toString(delay/1000f)+" 秒"),"",selected==delay,()->{
            pref.edit().putInt(walk?"talkDelay":"delay",delay).apply();refreshBar();say(walk||auto.isChecked()?"已更新自动填入时间":"时间已保存，打开自动填入后生效",false);
        });}
        s.show();
    }
    void imSettings(String key,String name){
        Sheet s=new Sheet(name+"快捷发送");s.text("与电脑客户端的发送键保持一致。只在主动发送且确认是聊天输入框时生效。");
        for(int j=0;j<3;j++){int i=j;s.choice(MODES[i],"",pref.getInt(key,0)==j,()->pref.edit().putInt(key,i).apply());}s.show();
    }
    void chooseWave(int mode){
        if(wave.active||busy)return;
        boolean readyNow=draft.length()==0;
        suspend();heldDraft=!readyNow;armed=false;armIndex++;lastArm=0;
        pref.edit().putInt("pttMode",mode).putBoolean("thumbLift",false).apply();
        wave.problem=false;wave.message="";wave.consumed();
        if(mode==WaveHold.DIRECT){
            strip.failed=false;strip.release(true);restoreStrip=true;
            directMic.approved=imePackage;directMic.permitted.add(imePackage);
        }else{pref.edit().remove("allowIme."+imePackage).apply();directMic.permitted.remove(imePackage);directMic.approved="";panel.hide();}
        directMic.alternate=mode!=WaveHold.DIRECT;directMic.confirmed=mode==WaveHold.DIRECT;
        directMic.verified=false;directMic.diagnosis="";
        if(!directMic.confirmed)directMic.cancel();
        else directMic.scheduleCheck();
        radio.clearReport();radioState();
        if(live!=null&&radioMode())keyboard();
    }
    void enableDirect(boolean pick){
        chooseWave(WaveHold.DIRECT);
        if(pick)directMic.spot.begin();
    }
    void waveSetup(){
        if(busy||wave.active)return;
        String status=wave.probe();
        Sheet s=new Sheet("大按键");
        if(directMic.running()&&!directMic.confirmed&&!directMic.alternate){
            boolean wx=VoiceSpot.WX.equals(imePackage),pick=wx&&!directMic.spot.saved();
            s.section(imeName);
            s.text(wx?"请用微信输入法的按住说话键。九宫格通常是底部中间带麦克风的 0 键。":"大键会操作输入法的按住说话键。请先在输入法中开启长按说话。");
            s.text("本次由已授权电脑启动，可以操作其他窗口。本应用仅在VibeVoice前台操作当前输入法的语音键，不截图、不录音。记住后只对这个输入法生效，可在大按键中撤销。");
            String source=imePackage;
            s.primary(pick?"允许并记住，定位微信语音键":"允许并记住此输入法",()->{
                s.d.dismiss();if(!source.equals(imePackage)||source.isEmpty())return;
                pref.edit().putBoolean("allowIme."+source,true).apply();enableDirect(pick);
            });
            s.primary(pick?"本次允许，定位微信语音键":directMic.spot.saved()?"本次允许使用已定位的按键":"本次允许控制语音键",()->{s.d.dismiss();enableDirect(pick);});
            if(!pick)s.action("手动定位按住说话键",()->{s.d.dismiss();enableDirect(true);});
            s.action("直接用输入法，不接管按键",()->{s.d.dismiss();chooseWave(WaveHold.NATIVE);});s.show();return;
        }
        s.text(status);
        if(directMic.running()){
            s.section("原生按住说话");
            s.text("调试可以跨应用。仅在本应用前台核对当前输入法，由你操作大按键触发语音键，不录音、不截图。");
            s.primary(directMic.confirmed&&wave.direct()?"本次已启用，返回试说":"本次允许操作空格语音键",()->{
                s.d.dismiss();chooseWave(WaveHold.DIRECT);
            });
            if(pref.getBoolean("allowIme."+imePackage,false))s.action("忘记此输入法的授权",()->{
                s.d.dismiss();chooseWave(WaveHold.NATIVE);say("已切回原生听写",false);
            });
            else if(directMic.confirmed)s.action("下次自动接通此输入法",()->{
                pref.edit().putBoolean("allowIme."+imePackage,true).apply();s.d.dismiss();say("已记住当前输入法",false);
            });
            s.action("重新定位按住说话键",()->{s.d.dismiss();enableDirect(true);});
            if(directMic.spot.saved())s.action("恢复自动识别",()->{s.d.dismiss();directMic.spot.forget();enableDirect(false);});
            s.action("关闭本次按键测试",()->{s.d.dismiss();finish();});
        }else{
            s.section("原生按住说话");
            if(live!=null&&live.startup)s.primary("接线后恢复大键",()->{s.d.dismiss();pref.edit().putInt("pttMode",WaveHold.DIRECT).apply();ui.postDelayed(()->resumeKey.attempt(true),420);});
            s.text("由已授权的电脑启动按键测试。支持长按空格说话、并能识别空格键的输入法可接通大键。其他输入法可直接使用原生语音，把确认的文字传给电脑。");
        }
        s.section("其他方式");
        s.go("grid","直接使用输入法","使用原生语音键或打字，等文字确认后自动上屏",()->chooseWave(WaveHold.NATIVE));
        s.go("bolt","上屏等待",waitMs()+" 毫秒",this::delays);
        s.show();
    }
    void keySizeGuide(){
        if(busy)return;
        Sheet s=new Sheet("放大语音键");
        s.text("底下这排按键由豆包绘制，调高语音栏只能多露出一些键盘。也可以展开键盘，使用长按空格说话。");
        s.section("豆包工具栏");
        s.text("打开豆包工具箱，找「定制工具栏」。如果当前版本提供较宽的「点击说话」样式，可以换上它，拖到拇指顺手的位置。改完回到这里继续用。");
        s.go("mic","打开豆包输入法设置","查看当前版本提供的工具栏样式",()->{
            try{
                for(InputMethodInfo i:getSystemService(InputMethodManager.class).getEnabledInputMethodList()){
                    if(!i.getPackageName().equals("com.bytedance.android.doubaoime")||i.getSettingsActivity()==null)continue;
                    startActivity(new Intent().setClassName(i.getPackageName(),i.getSettingsActivity()));return;
                }
            }catch(RuntimeException ignored){}
            Toast.makeText(this,"请点豆包工具栏最左侧的工具箱",Toast.LENGTH_LONG).show();
        });
        s.show();
    }
    void stripOptions(){
        if(directMic.available()){
            Sheet mode=new Sheet("大键布局");
            mode.choice("单手大键","只保留输入法原生空格键，大键放到拇指附近",strip.preferred(),()->strip.change(true));
            mode.choice("完整键盘","某些输入法必须展开才能响应长按",!strip.preferred(),()->strip.change(false));
            mode.go("radio","大按键设置","更换输入方式或调整上屏等待",this::waveSetup);mode.show();return;
        }
        Sheet s=new Sheet("豆包语音栏");
        s.text("上下拖动语音栏下方的滑条，松手自动保存。点「下移」或「上移」可微调，实际范围取决于手机键盘。");
        int old=pref.getInt("stripDp",56);
        boolean enabled=pref.getBoolean("strip",true),lift=pref.getBoolean("thumbLift",false);
        s.section("语音键位置");
        s.choice("下三分之一","还原到拇指附近",enabled&&lift&&!pref.contains("thumbPermille"),()->strip.reset());
        if(pref.contains("thumbPermille"))s.choice("上次拖动的位置","按屏幕比例记住",enabled&&lift,()->{
            pref.edit().putBoolean("thumbLift",true).apply();strip.change(true);
        });
        s.choice("贴底显示","只保留一行工具栏",enabled&&!lift,()->{
            pref.edit().putBoolean("thumbLift",false).apply();strip.change(true);
        });
        s.choice("完整键盘","显示全部按键",!enabled,()->strip.change(false));
        s.go("search","按键大小","查看豆包和系统提供的放大方式",this::keySizeGuide);
        s.section("可见范围");
        s.text("如果语音键露不全，可增加这一行的高度。麦克风本身的大小由豆包控制。");
        for(int value:new int[]{48,52,56,60,64,76,92,120}){
            s.choice((value==56?"默认高度   ":"")+value+" dp","",enabled&&old==value,()->{
                pref.edit().putInt("stripDp",value).apply();strip.change(true);
            });
        }
        s.text("仅用于VibeVoice和豆包输入法。若系统不支持位置调节，可选贴底显示或完整键盘。");
        s.show();
    }
    void options(){
        if(busy)return;Sheet s=new Sheet("设置");
        s.section("语音输入");
        s.go("radio","大按键",wave.textMode()?"按住传字":wave.direct()?"原生按住说话":"原生听写",this::waveSetup);
        s.go("mic",radioMode()?"切换到编辑听写":"切换到按住说",radioMode()?"校对后手动填入，可用快捷发送":"按住大键，松手上屏",()->switchMode(!radioMode()));
        s.go("pulse","输入统计","字数、速度、常用时段和最近上屏",usage::show);
        s.go("settings","切换手机输入法",imeName,this::chooseKeyboard);
        if(directMic.available())s.go("grid","大键布局",panel.mounted?"单手大键":"完整键盘",this::stripOptions);
        else if(Build.VERSION.SDK_INT>=30&&doubao)s.go("radio","豆包语音栏",pref.getBoolean("strip",true)?(pref.getBoolean("thumbLift",false)?"单手位置":"贴底显示")+"  ·  "+pref.getInt("stripDp",56)+" dp":"完整键盘",this::stripOptions);
        s.toggle("phone","音量键操作","下键填入文字。仅在编辑听写中，长按上键 0.7 秒可尝试发送。","vol",()->{heldKey=false;});
        s.go("bolt","自动填入等待",waitMs()+" 毫秒",this::delays);
        s.go("send","飞书快捷发送",MODES[pref.getInt("fs",0)],()->imSettings("fs","飞书"));
        s.go("send","微信快捷发送",MODES[pref.getInt("wx",0)],()->imSettings("wx","微信"));
        s.go("history","历史记录",capacityText()+"   ·   "+savedAs(),this::capacity);
        s.section("编辑与显示");
        s.go("book","项目词库",on("raw")?"原文":PROJECTS[pref.getInt("project",0)],this::projects);
        s.go("pen","自定义纠错词","",()->editList(true));
        s.go("moon","外观和字号",new String[]{"跟随系统","浅色","深色"}[pref.getInt("appearance",0)],this::appearance);
        s.toggle(null,"隐藏首页记录","只在历史页显示输入记录","hideRecent",this::refreshChips);
        s.toggle(null,"去掉句首语气词","","filler",()->{});
        s.toggle(null,"去掉末尾句号","","trimdot",()->{});
        s.toggle("desktop","锁屏保持连接","待机时只维持蓝牙，回到应用后自动检查连接。可在系统中看到连接服务。","lockLink",this::syncService);
        s.toggle(null,"前台保持亮屏","","keep",this::keepScreen);
        s.toggle(null,"接线自动恢复大键","重启后，打开本应用并连接已授权的电脑。仅在前台、无草稿时恢复按键会话。","bootKey",()->{if(on("bootKey"))resumeKey.schedule();else resumeKey.cancel();});
        s.toggle(null,"按住说后换行","仅按住说。已识别的对话编辑器会用 Shift + Enter。其他软件需支持多行。需电脑端 3.9。","breakHold",this::radioState);
        s.toggle(null,"跟随电脑输入框","打开语音页时，同步电脑当前可编辑文字。Word 和长文只取光标前片段。锁屏或离开页面即停止，不写入历史。","fieldSync",()->{field.stop();field.start();});
        s.toggle(null,"应用快捷栏","跟随电脑当前应用类别，只显示相关短语和操作。","context",()->scene(""));
        s.toggle(null,"保护未发草稿","单独加密保存在手机。恢复后需确认再上屏，关闭将移除备份。","draftSave",vault::toggle);
        s.toggle(null,"操作触感","按下、松手、滑动选字和电脑反馈，遵循系统设置。","buzz",()->pulse(3));
        s.section("设备");s.go("desktop","连接电脑","",this::devices);
        s.go("pulse","连接诊断","蓝牙往返与输入框检测",()->ui.postDelayed(this::speed,180));

        s.go("book","使用说明","VibeVoice   3.11.1",this::guide);s.show();
    }
    void guide(){
        Sheet s=new Sheet("使用说明");s.section("01    连接电脑");s.text("先在系统蓝牙里配对电脑。点首页的电脑图标，选择工作或家庭电脑。核对两端显示的六位码，再在电脑上允许。回到前台会尝试自动连接。");
        s.section("02    语音输入");
        s.text("先点电脑输入框。「按住说」按下说话，松手结束，向上滑出大键可取消。「点按说」轻点开始，再点结束。两种说法共用一份预览。点预览右上角的双箭头可以放大正文，再点还原。默认同步上屏。说完直接填到电脑，同时保留手机预览。继续说只追加新文字。点预览右上角可切到「先预览」，再点「确认上屏」填入。开启「跟随电脑输入框」时，程序会自动更新电脑里的原文、光标和选区。请在设置里开关同步。VibeVoice不设听写时长上限，听写中保持亮屏。锁屏中断时不会自动上屏。上方按停顿和标点分段显示，可滑动回看。若输入法只在结束后交回文字，预览也会稍晚出现。");
        s.text("重启后请接线，解锁并打开本应用，等待电脑恢复大键。也可在已授权电脑运行大键启动脚本 Start-Talk.ps1。");
        s.text("「按住传字」仅控制文字提交，需单独打开和关闭语音听写。请留意系统麦克风标记。断开连接或中断操作时，先检查麦克风和电脑内容。");
        s.section("03    电脑回车和删除");
        s.text("同步开启时，手机只在语音页前台读取当前可编辑框。普通短框显示全文，文档和长文显示光标前的片段。关闭同步后，主动按删除键可预览光标前最多 256 字。电脑原文不计入历史和统计。密码框、只读框、选区和无法核对的输入框不可用。");
        s.text("点删除退一字，左滑按距离删字，向上或斜上滑清空本段，右滑或下滑逐次恢复。优先编辑待上屏草稿。上屏后只修改电脑已核对的范围。松手执行，滑回原位取消。回车会触发当前聊天框的发送、引导或排队按钮，其他输入框按一次 Enter。请在 90 秒内操作。换窗口、移动光标或电脑无法核对文字时会停止。");
        s.section("04    编辑听写");s.text("点文字区展开键盘，校对后填入电脑。草稿右侧的清空和撤销只在手机生效。电脑快捷键只处理已上屏的文字。");
        s.section("05    更换输入法");s.text("点输入法名称切换。微信九宫格首次使用时，核对橙框是否对准下排带麦克风的 0 键。切换布局后可轻点状态标题重新定位。只支持点击语音或长按用于切换语言的输入法，请选择直接用输入法。语音识别和麦克风权限由输入法管理。");s.show();
    }
    void appearance(){
        Sheet s=new Sheet("外观和字号");s.section("颜色");
        String[] n={"跟随系统","浅色","深色"};
        for(int j=0;j<3;j++){int i=j;s.choice(n[i],"",pref.getInt("appearance",0)==i,()->{
            pref.edit().putInt("appearance",i).apply();redraw();
        });}
        s.section("草稿字号");
        for(int i:new int[]{16,19,22,25})s.choice(i+"    示范文字  Aa","",pref.getInt("textsize",19)==i,()->{pref.edit().putInt("textsize",i).apply();draft.setTextSize(i);});
        s.show();
    }


    final Recent recent=new Recent();
    static final ExecutorService saves=Executors.newSingleThreadExecutor();
    PrivateLog storage;
    boolean readFailed,writeFailed;
    long now(){return System.currentTimeMillis();}
    boolean persistent(){return recent.mode>=0 && pref.getBoolean("persist",true);}
    String savedAs(){
        if(recent.mode<0)return "不记录";
        if(!persistent())return "仅本次使用";
        return readFailed?"本机记录读取失败":writeFailed?"加密保存失败":"本机加密保存";
    }
    PrivateLog openDraft(){return new PrivateLog(this,true);}
    PrivateLog openHistory(){return new PrivateLog(this);}
    void readHistory(){
        storage=openHistory();
        recent.apply(on("nohistory")?-1:pref.getInt("limit",0),now());
        if(!persistent())return;
        // Serialize a recreated Activity's initial read behind any pending atomic write.
        try{
            byte[] raw=saves.submit(storage::load).get();
            if(raw!=null)recent.load(raw,now());
        }catch(Exception ex){
            readFailed=true;
            ui.post(()->say("历史暂时无法读取，旧文件已保留。点历史记录重试",true));
        }
    }
    void recoverHistory(){
        if(!readFailed){saveHistory();return;}
        ArrayList<Recent.Item> pending=new ArrayList<>(recent.all);
        try{
            byte[] raw=saves.submit(storage::load).get();
            if(raw==null)throw new java.io.IOException();
            recent.load(raw,now());
            for(int i=pending.size()-1;i>=0;i--){
                Recent.Item e=pending.get(i);recent.put(e.text,e.place,e.time);
            }
            readFailed=false;saveHistory();say("原记录已恢复",false);
        }catch(Exception ex){say("暂时无法读取，旧记录未被覆盖",true);}
    }
    void saveHistory(){
        refreshChips();if(readFailed||!persistent())return;
        Recent snapshot=new Recent();snapshot.all.addAll(recent.all);
        saves.execute(()->{
            try{storage.save(snapshot.encode());ui.post(()->{if(!isDestroyed())writeFailed=false;});}
            catch(Exception ex){ui.post(()->{if(!isDestroyed()&&persistent()){writeFailed=true;say("加密保存失败，点历史记录重试",true);}});}
        });
    }
    void eraseLocal(){
        readFailed=writeFailed=false;
        saves.execute(()->{try{storage.wipe();}catch(Exception ex){ui.post(()->{if(!isDestroyed())say("本地记录清理未完成，请稍后重试",true);});}});
    }
    void remember(String text){
        if(text.isEmpty())return;
        batches++;chars+=text.codePointCount(0,text.length());
        String loc=live==null?"":labels[live.slot];if(!kind().isEmpty())loc+=" · "+kind();
        if(text.length()<=4096)recent.put(text,loc,now());
        else{
            ArrayList<String> parts=LongSpeech.split(text,4000);
            for(int i=parts.size()-1;i>=0;i--)recent.put(parts.get(i),loc+" · "+(i+1)+"/"+parts.size(),now());
        }
        saveHistory();
    }
    void clearMemory(){recent.clear();original=before="";undo.clear();redo.clear();eraseLocal();refreshChips();say("历史已清空，当前草稿保留",false);}
    String when(long t){
        String f=android.text.format.DateUtils.isToday(t)?"HH:mm":"MM/dd HH:mm";
        return new java.text.SimpleDateFormat(f,Locale.CHINA).format(new Date(t));
    }
    String capacityText(){
        return recent.mode<0?"不保留":recent.mode==0?"自动管理，当前上限 "+recent.limit(now())+" 条":"上限 "+recent.mode+" 条";
    }
    void refreshChips(){
        if(mini==null)return;mini.removeAllViews();
        boolean has=recent.size()>0&&!on("hideRecent");
        LinearLayout r=row();historyTop=line("",15,INK,true);historyTop.setTypeface(Typeface.DEFAULT_BOLD);historyTop.setText(has?"最近记录":"常用短语");
        add(r,historyTop,0,-1,0,1);TextView all=line("查看全部",13,TEAL,true);all.setCompoundDrawablesRelative(null,null,art("arrow",TEAL,13),null);all.setCompoundDrawablePadding(dp(4));add(r,all,-2,-1,0,0);
        press(r,0,10,()->{if(has)history();else quickPhrases();});add(mini,r,-1,dp(39),0,0);
        List<String> shortcut=new ArrayList<>();for(String x:pref.getString("short",Phrases.SHORT).split("\n"))if(!x.trim().isEmpty())shortcut.add(x.trim());
        for(int n=0;n<2;n++){
            int i=n;
            boolean actual=has&&i<recent.size();
            int k=has?i-Math.min(2,recent.size()):i;
            Recent.Item data=actual?recent.all.get(i):null;
            if(!actual&&(has||k<0||k>=shortcut.size()))continue;
            TextView t=i==0?line("",15,INK,false):recentTail;
            String text=actual?data.text:shortcut.get(k);
            t.setText(text.replace('\n',' '));t.setTextSize(14);t.setTextColor(INK);t.setMaxLines(1);t.setHorizontallyScrolling(false);t.setEllipsize(TextUtils.TruncateAt.END);
            t.setCompoundDrawablesRelative(art(actual?"history":"chat",actual?DIM:TEAL,18),null,art("restore",TEAL,17),null);
            t.setCompoundDrawablePadding(dp(11));pad(t,14,0);
            press(t,SURFACE,14,()->{if(!busy){suspend();if(actual)useItem(data);else addAtCursor(text);}});
            add(mini,t,-1,dp(49),5,0);
        }
    }
    void useItem(Recent.Item item){
        Sheet s=new Sheet("这条记录");
        s.text(when(item.time)+"    "+item.place);
        TextView text=label(item.text,17,INK,false);text.setTextIsSelectable(true);text.setLineSpacing(dp(4),1);text.setBackground(box(SURFACE,16));pad(text,15,14);
        add(s.body,text,-1,-2,6,0);
        s.primary("插入光标处",()->{s.d.dismiss();addAtCursor(item.text);});
        s.go("restore","替换草稿","可撤销",()->replaceDraft(item.text));
        s.go("star","收藏为常用短语","",()->star(item.text));
        s.danger("删除这条",()->{recent.drop(item);saveHistory();say("已删除这条记录",false);});s.show();
    }
    void history(){
        if(busy)return;
        applyAutoLimit();refreshChips();
        Sheet s=new Sheet("历史记录");
        s.go("settings",capacityText(),recent.size()+" 条记录"+(recent.mode<0?"":"   ·   "+savedAs()),this::capacity);
        if(readFailed||writeFailed)s.go("lock","重试加密存储","原文件不会被空记录覆盖",this::recoverHistory);
        if(recent.size()==0){
            s.text(recent.mode<0?"当前未记录输入。可以在上方打开。":"填入电脑的文字会出现在这里。重复内容只显示最新一条。");s.show();return;
        }
        EditText query=entry("搜索文字、电脑或应用","");ico(query,"search",FAINT,18,9);add(s.body,query,-1,dp(48),12,0);
        ListView list=new ListView(this);list.setDivider(new android.graphics.drawable.ColorDrawable(PAPER));list.setDividerHeight(dp(6));
        list.setNestedScrollingEnabled(true);list.setVerticalScrollBarEnabled(true);list.setBackgroundColor(PAPER);
        ArrayList<Recent.Item> filtered=recent.search("");
        BaseAdapter entries=new BaseAdapter(){
            public int getCount(){return filtered.size();}
            public Recent.Item getItem(int i){return filtered.get(i);}
            public long getItemId(int i){return i;}
            public View getView(int pos,View unused,ViewGroup parent){
                Recent.Item entry=getItem(pos);
                LinearLayout r=column();pad(r,15,12);r.setBackground(box(SURFACE,15));
                TextView caption=line(when(entry.time)+"   ·   "+entry.place,12,DIM,false);add(r,caption,-1,-2,0,0);
                TextView body=label(entry.text,16,INK,false);body.setMaxLines(2);body.setLineSpacing(dp(3),1);body.setEllipsize(TextUtils.TruncateAt.END);
                add(r,body,-1,-2,6,0);return r;
            }
        };
        list.setAdapter(entries);list.setOnItemClickListener((v,b,pos,id)->{s.d.dismiss();useItem(filtered.get(pos));});
        list.setOnTouchListener((v,e)->{if(e.getActionMasked()==MotionEvent.ACTION_DOWN)v.getParent().requestDisallowInterceptTouchEvent(true);return false;});
        add(s.body,list,-1,Math.min(dp(415),getResources().getDisplayMetrics().heightPixels*42/100),10,0);
        TextView empty=label("没有匹配的记录",14,DIM,false);empty.setGravity(Gravity.CENTER);empty.setVisibility(View.GONE);add(s.body,empty,-1,dp(85),0,0);
        query.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence t,int a,int b,int c){}
            public void onTextChanged(CharSequence t,int a,int b,int c){}
            public void afterTextChanged(Editable e){
                filtered.clear();filtered.addAll(recent.search(e.toString()));entries.notifyDataSetChanged();
                empty.setVisibility(filtered.isEmpty()?View.VISIBLE:View.GONE);list.setVisibility(filtered.isEmpty()?View.GONE:View.VISIBLE);
                list.setSelection(0);
            }
        });
        s.danger("清空历史",()->confirm("清空全部历史？","将清除本机历史和撤销记录，当前草稿与收藏保留。","清空历史",this::clearMemory));s.show();
    }
    void setLimit(int n){
        Recent test=new Recent();test.all.addAll(recent.all);test.units=recent.units;test.apply(n,now());int lost=recent.size()-test.size();
        Runnable change=()->{
            pref.edit().putInt("limit",n).putBoolean("nohistory",n<0).apply();
            if(n<0){pref.edit().remove("persist").apply();clearMemory();}
            recent.apply(n,now());saveHistory();say(capacityText(),false);
        };
        if(lost>0)confirm("将移除最早的 "+lost+" 条记录","保留最近使用的内容，已收藏的短语不受影响。","确认调整",change);
        else change.run();
    }
    void applyAutoLimit(){
        int count=recent.size();recent.trim(now());if(count!=recent.size())saveHistory();
    }
    void capacity(){
        applyAutoLimit();
        Sheet s=new Sheet("历史记录管理");
        s.text("已保留 "+recent.size()+" 条    ·    "+capacityText());
        s.choice("自动管理","近 24 小时用得越多，上限越高，上限为 50～500 条，总量约 13 万字。",recent.mode==0,()->setLimit(0));
        s.choice("自定义数量","可设置 1 到 2000 条，超过上限移除最早记录。",recent.mode>0,this::customCount);
        s.choice("不保留","关闭并清空历史记录，已收藏的短语不变。",recent.mode<0,()->setLimit(-1));
        if(recent.mode>=0){
            s.section("保存位置");
            if(readFailed||writeFailed)s.go("lock","重试加密存储","原文件不会被空记录覆盖",this::recoverHistory);
            s.choice("本机加密保存","默认开启。退出后仍可查看，仅保存在这部手机。",persistent(),()->{
                if(readFailed){recoverHistory();return;}
                pref.edit().putBoolean("persist",true).apply();saveHistory();say("已选择本机加密保存",false);
            });
            s.choice("仅本次使用","应用进程结束后清空，不写入文件。",!persistent(),()->{
                if(persistent())confirm("改为仅本次使用？","会删除本机保存的历史，当前内存中的记录仍可用。","确认",()->{
                    pref.edit().putBoolean("persist",false).apply();eraseLocal();say("已改为仅本次使用",false);
                });
            });
            s.toggle(null,"隐藏首页记录","仍可在历史页查看","hideRecent",this::refreshChips);
        }
        s.show();
    }
    void customCount(){
        Sheet s=new Sheet("保留多少条？");s.text("输入 1 到 2000 的整数，也可以选一个常用值。");
        EditText n=entry("输入条数",String.valueOf(recent.mode>0?recent.mode:100));
        n.setInputType(InputType.TYPE_CLASS_NUMBER);n.setSelectAllOnFocus(true);add(s.body,n,-1,dp(55),8,0);
        LinearLayout r=row();for(int i:new int[]{20,50,100,300,500}){if(i!=20)gap(r,6);Button b=button(""+i,false,()->{n.setText(""+i);n.setSelection(n.length());});add(r,b,0,dp(45),0,1);}
        add(s.body,r,-1,-2,12,0);
        s.primary("保存上限",()->{try{int count=Integer.parseInt(n.getText().toString());if(count<1||count>Recent.MAX)throw new NumberFormatException();
            s.d.dismiss();setLimit(count);}catch(NumberFormatException e){n.setError("请输入 1 到 2000 的整数");}});s.show();
    }


    @Override public void onCreate(Bundle b){
        super.onCreate(b);
        pref=getSharedPreferences("buddy",MODE_PRIVATE);
        usage.open();directMic=new DirectMic(this);
        adapter=getSystemService(BluetoothManager.class).getAdapter();
        readHistory();buildScreen();watch();vault.open();
        try{getContentResolver().registerContentObserver(Settings.Secure.getUriFor(Settings.Secure.DEFAULT_INPUT_METHOD),false,imeObserver);}catch(RuntimeException ignored){}
        if(Build.VERSION.SDK_INT>=31&&!allowed())requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT},9);
    }
    void redraw(){
        if(panel!=null)panel.hide();wave.abort();strip.release(false);restoreStrip=true;
        String content=draft.getText().toString(),caption=state.getText().toString(),feedback=info.getText().toString();
        int position=draft.getSelectionStart();
        currentShape=-1;heroHint=null;counter=null;auto=null;shortView=false;
        buildScreen();watch();state.setText(caption);edit(content);
        if(position>=0&&position<=content.length())draft.setSelection(position);
        say(feedback,false);refreshBar();
        if(live==null&&visible)start(-1,false);else if(live!=null&&visible&&radioMode())keyboard();
    }
    @Override public void onConfigurationChanged(android.content.res.Configuration newConfig){
        directMic.spot.close();
        if(wave!=null)wave.abort();
        if(panel!=null&&panel.mounted){panel.hide();directMic.invalidate();directMic.scheduleCheck();}
        super.onConfigurationChanged(newConfig);
        boolean dark=pref.getInt("appearance",0)==2||pref.getInt("appearance",0)==0&&(newConfig.uiMode&48)==32;
        if(draft!=null&&night!=dark&&!busy)redraw();
        else if(strip!=null&&(strip.pending||strip.shortened||panel.mounted)){strip.release(true);keyboard();}
    }
    void watch(){
        draft.addTextChangedListener(new TextWatcher(){
            public void beforeTextChanged(CharSequence s,int i,int n,int a){if(!muting){long now=SystemClock.elapsedRealtime();if(now-lastEdit>750||s.length()==0||a==0&&n==s.length())noteUndo(s.toString());lastEdit=now;redo.clear();}}
            public void onTextChanged(CharSequence s,int i,int n,int a){}
            public void afterTextChanged(Editable e){
                revision++;suspend();if(e.length()!=0)resumeKey.cancel();vault.changed(e.length()==0);if(e.length()==0&&!wave.active)heldDraft=false;
                if(radioMode())radio.clearReport();
                refreshBar();
                if(e.length()==0&&wave.active)return;
                if(e.length()==0){lastArm=0;armed=ready=false;armIndex++;draftHost=-1;unknown=false;submit.setText(previous?"发送已填内容":"填入并发送");return;}
                submit.setText("填入并发送");
                if(muting||!readyForInput()||busy||live==null||unknown){
                    if(radioMode()){heldDraft=true;radioState();}return;
                }
                if(radioMode()&&radioPaused)heldDraft=true;
                if(radioMode()&&!wave.active&&!wave.textWindow&&wave.enabled()){
                    heldDraft=true;radioState();return;
                }
                if(radioMode()&&heldDraft)return;
                if(draftHost<0)draftHost=live.slot;
                if(draftHost!=live.slot)return;
                autoEligible=true;
                if(!armed&&(lastArm==0||SystemClock.elapsedRealtime()-lastArm>=1500))prepare();
                if(autoEligible&&handsFree()&&armed)scheduleText();
            }
        });
    }
    void edit(String s){suspend();if(radioMode()&&!s.isEmpty())heldDraft=true;muting=true;draft.setText(s);draft.setSelection(draft.length());muting=false;}
    boolean allowed(){return Build.VERSION.SDK_INT<31||checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)==PackageManager.PERMISSION_GRANTED;}
    @Override public void onRequestPermissionsResult(int c,String[] p,int[] r){super.onRequestPermissionsResult(c,p,r);if(visible)start(-1,false);}
    String addr(int i){return pref.getString("addr"+i,"");}
    String name(int i){return pref.getString("label"+i,"未添加");}
    final class Link {
        boolean keys,restore,blocks,suite,cursor,startup,mirror;
        int idle=-1;
        boolean standbyProtocol(){return keys||release.equals("3.6")||release.equals("3.7");}
        String release="";int version=1;final int slot, gen;final BluetoothSocket s; final BufferedReader reader;final OutputStream writer;
        Link(int i,int g,BluetoothSocket b)throws Exception{slot=i;gen=g;s=b;reader=new BufferedReader(new InputStreamReader(s.getInputStream(),StandardCharsets.UTF_8));writer=s.getOutputStream();}
        JSONObject call(JSONObject req,int seconds)throws Exception{
            ScheduledFuture<?> timeout=clock.schedule(()->close(s),seconds,TimeUnit.SECONDS);
            try {
                writer.write((req.toString()+"\n").getBytes(StandardCharsets.UTF_8));writer.flush();
                String line=reader.readLine();if(line==null||line.length()>("follow".equals(req.optString("op"))?32768:6500))throw new IOException();
                return new JSONObject(line);
            }finally{timeout.cancel(false);}
        }
    }
    void close(BluetoothSocket s){sockets.remove(s);try{s.close();}catch(Exception ignored){}}
    void syncService(){
        if(!on("lockLink")||live==null){KeepLink.stop(this);return;}
        if(visible&&foreground&&!KeepLink.running)KeepLink.start(this);
    }
    void stopLinks(){
        if(directMic!=null)directMic.spot.close();
        field.stop();speech.detach();resumeKey.cancel();desktopKeys.clear();desktopKeys.running=false;scene("");trail.clear();expectedScene="";deliveringLine=false;
        if(panel!=null)panel.hide();
        heart++;lockCycle++;parked=waking=false;
        ui.removeCallbacks(dropIdle);
        KeepLink.stop(this);
        if(wave!=null)wave.abort();
        if(strip!=null&&(strip.pending||strip.shortened||panel.mounted))strip.release(false);
        armIndex++;ready=false;lastArm=0;
        epoch++;heldKey=false;if(radioMode()&&draft.length()>0)heldDraft=true;group="";refreshBar();ui.removeCallbacks(commit);autoEligible=armed=previous=searching=false;
        if(busy){unknown=draft.length()>0;resultPulse(5);say("连接中断，结果未知。请核对电脑后再操作",true);}
        busy=false;live=null;refreshBar();submit.setText("填入并发送");
        BluetoothSocket[] now=sockets.toArray(new BluetoothSocket[0]);for(BluetoothSocket s:now)close(s);
    }
    boolean screenLocked(){
        try{return !getSystemService(PowerManager.class).isInteractive()||getSystemService(KeyguardManager.class).isKeyguardLocked();}
        catch(RuntimeException ignored){return false;}
    }
    boolean readyForInput(){return visible&&foreground&&!parked&&!waking;}
    void standby(){
        desktopKeys.clear();
        if(parked||live==null)return;
        parked=true;waking=false;heart++;int round=++lockCycle;
        final Link l=live;
        // Never queue, replay or re-arm a previous utterance on unlock.
        suspend();armIndex++;heldKey=false;ready=armed=previous=false;lastArm=0;
        if(draft.length()>0)heldDraft=true;
        if(wave!=null)wave.abort();
        if(strip!=null&&(strip.pending||strip.shortened||panel.mounted))strip.release(false);
        group="";restoreStrip=radioMode();
        if(l.standbyProtocol())request(l,"park","",r->{
            if(l==live&&parked&&round==lockCycle&&!"ok".equals(r.optString("code")))stopLinks();
        });
        heartbeat(l);
    }
    void recover(){
        final Link l=live;
        if(l==null||!parked||!visible||!foreground)return;
        parked=false;waking=true;heart++;int round=++lockCycle;
        state.setText("恢复连接…");refreshBar();
        request(l,l.standbyProtocol()?"wake":"ping","",r->{
            if(live!=l||parked||round!=lockCycle)return;
            if(!"ok".equals(r.optString("code"))){stopLinks();if(visible&&foreground)start(-1,false);return;}
            waking=false;losses=0;state.setText("●  "+labels[l.slot]+"   ·   "+name(l.slot));refreshBar();
            heartbeat(l);syncService();field.start();
            if(l.version>=2)request(l,"check","",reply->{if(readyForInput()){group=reply.optString("target");scene(group);refreshBar();}});
            if(radioMode()&&readyForInput()){if(!radio.ime)keyboard();directMic.scheduleCheck();}
        });
        // A socket can appear connected after deep sleep. Bound the time spent on this stale link.
        ui.postDelayed(()->{
            if(live==l&&round==lockCycle&&waking&&visible&&foreground){stopLinks();start(-1,false);}
        },2200);
    }
    @Override protected void onResume(){
        super.onResume();visible=foreground=true;ui.removeCallbacks(dropIdle);
        applyAutoLimit();identifyKeyboard();
        if(live!=null){
            syncService();field.start();
            if(parked)recover();
            if(radioMode()){panel.prepare();if(!radio.ime)keyboard();}
        }else if(!searching)start(-1,false);
    }
    @Override protected void onPause(){
        ui.removeCallbacks(openKeyboard);ui.removeCallbacks(finishEdit);changingToEdit=false;
        field.stop();speech.detach();trail.clear();desktopKeys.reset();directMic.spot.close();
        if(radio!=null)radio.transcript.rest("","");
        if(wave!=null)wave.abort();
        foreground=false;suspend();heldKey=false;
        if(draft.length()>0&&radioMode())heldDraft=true;
        if(on("lockLink")&&live!=null&&!busy&&screenLocked())standby();
        resumeKey.cancel();vault.flush();super.onPause();
    }
    @Override protected void onStop(){
        visible=false;
        if(searching)stopLinks();
        if(!isFinishing()&&on("lockLink")&&live!=null&&!busy&&allowed()){
            standby();
            // Leaving for another app is different from the phone being put to sleep.
            // Let short app switches reuse the link and release it if the user moves on.
            if(!screenLocked())ui.postDelayed(dropIdle,600000);
        }else{restoreStrip=false;stopLinks();}
        super.onStop();
    }
    @Override protected void onDestroy(){
        try{getContentResolver().unregisterContentObserver(imeObserver);}catch(RuntimeException ignored){}
        visible=foreground=false;stopLinks();vault.flush();ui.removeCallbacksAndMessages(null);
        if(directMic!=null)directMic.close();
        workers.shutdownNow();serial.shutdownNow();clock.shutdownNow();super.onDestroy();
    }
    void retry(int g,int delay){ui.postDelayed(()->{if(visible&&foreground&&epoch==g&&!searching&&live==null)start(-1,false);},delay);}
    void start(int requested,boolean adding){
        if(!visible||!foreground||busy||wave!=null&&wave.active)return;
        stopLinks();final int g=epoch;
        if(!allowed()){state.setText("允许附近设备");state.setOnClickListener(v->devices());return;}
        if(adapter==null||!adapter.isEnabled()){state.setText("蓝牙未打开");state.setOnClickListener(v->startActivity(new Intent(Settings.ACTION_BLUETOOTH_SETTINGS)));retry(g,5000);return;}
        boolean any=false;
        for(int i=0;i<labels.length;i++)if(!addr(i).isEmpty())any=true;
        if(!any){
            state.setText("＋  添加工作电脑或家庭电脑");state.setOnClickListener(v->devices());
            say("点电脑图标，添加已配对的电脑",false);return;
        }
        state.setOnClickListener(v->{if(live!=null)devices();else if(!busy)start(-1,false);});
        searching=true;state.setText("正在连接…");
        String pin=adding?String.valueOf(100000+new java.security.SecureRandom().nextInt(900000)):"";
        if(adding){getSystemService(InputMethodManager.class).hideSoftInputFromWindow(draft.getWindowToken(),0);state.setText("确认配对  "+pin);say("首次授权请在电脑核对数字，之后自动连接",false);}
        new Connections(this,g,requested,pin).run();
    }
    void joined(int g,int slot,Link selected){
                live=selected;losses=0;pref.edit().putInt("lastHost",slot).apply();
                syncService();state.setText("●  "+labels[slot]+"   ·   "+name(slot));
                if(draft.length()>0&&(draftHost!=slot||unknown)){
                    unknown=true;say("保留了上次草稿，确认目标电脑后再填入",true);
                }else say(radioMode()?speech.staging()?"先预览，确认后上屏":"文字确认后自动上屏  ·  不发送消息":"就绪  ·  可使用输入法的语音键",false);
                resumeKey.schedule();field.start();heartbeat(live);if(live.version>=2)request(live,"check","",r->{group=r.optString("target");scene(group);refreshBar();});
                keyboard();
    }
    void heartbeat(Link l){
        int key=++heart;
        ui.postDelayed(()->{
            if(heart==key&&live==l&&(visible||parked))request(l,"ping","",r->{
                if(heart==key&&live==l){
                    if(!parked&&l.suite&&readyForInput()&&"ok".equals(r.optString("code")))scene(r.optString("target",""));
                    heartbeat(l);
                }
            });
        },parked&&l.standbyProtocol()?60000:l.suite?1800:3900);
    }
    interface Done{void run(JSONObject r);}
    JSONObject command(String op,String value)throws Exception{
        JSONObject q=new JSONObject().put("op",op);
        if("resumeKey".equals(op))return q.put("ticket",value);
        if("follow".equals(op))return q.put("since",value);
        if("preview".equals(op))return q;
        if("enter".equals(op)||"restore".equals(op))return q.put("receipt",value);
        if("more".equals(op))return q.put("receipt",value.substring(0,32)).put("text",value.substring(32));
        if("erase".equals(op)){
            int stop=value.indexOf('/');
            return q.put("receipt",value.substring(0,stop)).put("count",Integer.parseInt(value.substring(stop+1)));
        }
        return q.put("text",value).put("modes",modes());
    }
    boolean deliveringLine;
    String expectedScene="";
    void request(Link l,String op,String text,Done done){
        long at=SystemClock.elapsedRealtime();
        final boolean append=deliveringLine;
        final String prefs=append?modes()+"1"+(on("context")?"1":"0"):profile(),expected=expectedScene;
        serial.execute(()->{
            if(l.gen!=epoch)return;
            if(!foreground&&!("ping".equals(op)||"park".equals(op)||"wake".equals(op))){
                if("preview".equals(op)||"enter".equals(op)||"erase".equals(op)||"restore".equals(op)||"more".equals(op)||
                   "put".equals(op)||"type".equals(op)||"both".equals(op)||"send".equals(op))ui.post(()->{
                    if(live!=l)return;
                    speech.detach();desktopKeys.running=false;busy=false;deliveringLine=false;expectedScene="";
                    armed=false;heldDraft=draft.length()>0;unknown=heldDraft&&"more".equals(op);
                    desktopKeys.reset();trail.clear();refreshBar();
                    if(heldDraft)say("已暂停输入，请核对电脑后继续",true);
                });
                return;
            }
            try{
                JSONObject q=command(op,text);
                if(l.suite&&("ping".equals(op)||"wake".equals(op)||"put".equals(op)||"more".equals(op)||"send".equals(op)||"both".equals(op))){
                    q.put("profile",prefs);
                    if("put".equals(op)||"more".equals(op)){
                        if(append)q.put("line","1");
                        if(!expected.isEmpty())q.put("expected",expected);
                    }
                }
                JSONObject r=l.call(q,"wake".equals(op)?2:"ping".equals(op)?3:6);
                long elapsed=SystemClock.elapsedRealtime()-at;
                r.put("ms",elapsed);ui.post(()->{if(l==live)done.run(r);});
            }catch(Exception e){ui.post(()->{if(l==live){boolean fast=waking;stopLinks();state.setText("自动重连中…");if(visible&&foreground)retry(epoch,fast?80:550);}});}
        });
    }
    boolean localSpeech(){return radioMode()&&speech.staging()&&wave!=null&&(wave.active||wave.textWindow);}
    void prepare(){
        if(live==null)return;
        if(localSpeech()){armed=ready=true;armIndex++;return;}
        // The arm request does not change the existing verified PC span. Keep the
        // edit receipt available if this utterance is canceled or returns no text.
        if(!radioMode()||!wave.active)desktopKeys.reset();
        lastArm=SystemClock.elapsedRealtime();armed=true;ready=false;
        final int attempt=++armIndex;
        request(live,"arm","",r->{
            if(attempt!=armIndex)return;
            ready="ready".equals(r.optString("code"));
            group=r.optString("target");scene(group);refreshBar();if("manual".equals(r.optString("code"))){autoEligible=false;say("请点右下角按钮确认上屏",false);}
            else if(!"ready".equals(r.optString("code"))){
                armed=autoEligible=false;
                if(wave.active||wave.textWindow)heldDraft=true;
                say("请点电脑输入框，再手动填入",true);
            }
        });
    }
    boolean holdBreak(boolean quick,boolean manual){
        return on("breakHold")&&live!=null&&live.suite&&radioMode()&&!tapping()&&wave.textWindow&&!quick&&!manual&&expectedScene.isEmpty();
    }
    void send(boolean quick){send(quick,false);}
    void send(boolean quick,boolean manual){send(quick,manual,false);}
    void send(boolean quick,boolean manual,boolean staged){
        if(busy||!readyForInput()||radioMode()&&quick||wave!=null&&wave.active)return;
        ui.removeCallbacks(commit);autoEligible=false;
        if(live==null){say("请先连接电脑，草稿仍在手机上",true);return;}
        String raw=staged?speech.pending:draft.getText().toString();
        if(staged&&(!radioMode()||draft.length()!=0||!speech.local()))return;
        if(raw.trim().isEmpty()&&(!raw.isEmpty()||!quick||!previous)){say("请先输入文字",true);return;}
        if(!staged&&(unknown||(draftHost>=0&&draftHost!=live.slot))){
            Link target=live;
            confirm("填入"+labels[target.slot]+"？","电脑已切换或上一笔结果未知。请先核对电脑，避免重复输入。","继续",()->{if(live==target){unknown=false;draftHost=target.slot;armed=false;send(quick);}});return;
        }
        String val;
        try{val=staged?raw:correct(raw);}catch(IllegalArgumentException e){say("词库替换后内容过长，请在编辑听写中校对",true);return;}
        if(val.length()>4096&&(!live.blocks||manual||quick)){
            heldDraft=true;wave.consumed();radioState();
            say(!live.blocks?"长文请更新电脑接收端到 3.7.2":"长文请先填入普通输入框，再确认发送",true);return;
        }
        if(!raw.isEmpty()&&val.trim().isEmpty()){say("整理后没有可填入的文字",true);return;} int rev=revision; boolean only=quick&&raw.isEmpty();
        if(manual&&!armed){say("输入位置已变化，请重新定位",true);return;}
        if(!only&&!armed)prepare();
        final boolean multiline=staged&&val.contains("\n")&&!manual&&live.blocks&&live.cursor;
        final boolean addBreak=multiline||holdBreak(quick,manual);
        final boolean nativeSpeech=wave.textWindow&&!manual&&!quick&&radioMode()&&expectedScene.isEmpty();
        final long speechMs=staged?speech.duration:nativeSpeech?wave.spokenMs:0;
        final int sourceMode=staged?speech.source:nativeSpeech?(tapping()?1:0):!expectedScene.isEmpty()?3:2;
        deliveringLine=addBreak;speech.sending=staged;
        final int pageId=speech.revision;
        vault.flush();
        field.invalidate();desktopKeys.clear();busy=true;desktopKeys.paint();radioState();enter.setText("处理中…");
        Done completed=r->{
            deliveringLine=false;boolean contextual=!expectedScene.isEmpty();expectedScene="";
            busy=false;enter.setText("填入电脑");armed=false;
            String code=r.optString("code");
            group=r.optString("target",group);refreshBar();
            if(code.equals("manual")&&!contextual&&!manual&&!only&&rev==revision){
                speech.sending=false;armed=true;Link destination=live;
                confirm("只向当前窗口输入文字？","请确认电脑光标在可编辑位置。未知控件无法判断用途，请避开密码和命令行。","确认填入",()->{
                    if(live==destination&&revision==rev&&armed&&pageId==speech.revision)send(false,true,staged);
                });return;
            }
            boolean inserted=code.equals("put")||code.equals("sent")||code.equals("held");
            if(inserted){
                wave.consumed();
                boolean matched=code.equals("put")&&!r.optString("receipt","").isEmpty();
                String wrap=r.optString("wrap","");
                boolean broke=addBreak&&(!live.cursor||"ok".equals(wrap)||"issued".equals(wrap));
                boolean verified=matched&&(!addBreak||live.cursor&&"ok".equals(wrap));
                int level=code.equals("held")?5:verified?3:2;
                if(!only)usage.record(now(),EditPreview.boundaries(val).length-1,speechMs,Math.max(0,r.optLong("ms")),sourceMode,live.slot,matched);
                previous=code.equals("put")&&(chatTarget()||live.version<2);if(!only)remember(val);
                if(!staged&&!only&&rev==revision){original=on("nohistory")?"":raw;undo.clear();redo.clear();edit("");}
                else if(!staged&&!only){unknown=true;autoEligible=false;}
                submit.setText(previous&&draft.length()==0?"发送已填内容":"填入并发送");
                String what=code.equals("sent")?"已触发发送，请以电脑为准":code.equals("held")?"已填入，未确认发送，请检查电脑":"已提交到电脑输入框";
                if(code.equals("put"))what=matched?"已上屏 · 已核对原文":"已输入 · 请看电脑确认";
                if(addBreak)what+=verified?" · 已换行":"issued".equals(wrap)?" · 请核对换行":"unsupported".equals(wrap)?" · 此处不支持换行":" · 换行未确认";
                if(addBreak&&!verified)level=5;
                resultPulse(level);
                say(what+"  ·  "+r.optLong("ms")+" ms"+(val.equals(raw)?"":"  ·  已纠错"),code.equals("held"));
                if(code.equals("put")&&!only&&!manual&&!unknown&&draft.length()==0){
                    desktopKeys.accept(r);
                    if(multiline)trail.putLines(live,r.optString("written",val),desktopKeys.count);
                    else trail.put(live,val,desktopKeys.count,broke);
                }
                if(code.equals("put")&&!only&&radioMode()){
                    String written=multiline?r.optString("written",val):SpeechDraft.normalize(val)+(broke?"\n":"");
                    if(staged&&pageId==speech.revision)speech.sending=true;
                    speech.done(written,matched);
                    desktopKeys.restrictToPage();
                }else if(code.equals("sent")){
                    speech.forget();trail.clear();
                }
                if(radioMode()&&code.equals("put")&&draft.length()==0)radio.received(r.optLong("ms"),!val.equals(raw),what,level);
            }else{
                speech.sending=false;
                resultPulse(code.equals("partial")?5:4);trail.clear();
                if(code.equals("partial")){
                    if(staged)speech.uncertain=true;else unknown=true;
                }
                if(radioMode()){wave.consumed();heldDraft=true;radioState();}
                say(contextual?"请核对当前应用和光标，短语已留在草稿":code.equals("partial")?"部分文字可能已填入，请核对电脑，勿重复操作":code.equals("blocked")?"快捷发送未执行，请在原聊天输入框确认":"未填入，请点电脑可编辑文本框后再试",true);
            }
        };
        if(multiline||live.blocks&&!quick&&!manual&&val.length()>1200){
            try{new LongSpeech(this,val,completed,multiline).next("");}
            catch(IllegalArgumentException problem){speech.sending=false;deliveringLine=false;expectedScene="";busy=false;heldDraft=true;refreshBar();say("请在编辑听写校对长段落",true);}
        }else request(live,only?"send":manual?"type":quick?"both":"put",val,completed);
    }


    final ArrayDeque<String> undo=new ArrayDeque<>(),redo=new ArrayDeque<>();
    long lastEdit,lastArm,roundTrip;
    int batches=0,chars=0;
    boolean heldKey;
    String before="",group="";
    TextView detail;
    static final int[] WAITS={250,450,850,1500,2500,4000};
    static final String[] MODES={"只填入","Enter 发送","Ctrl + Enter 发送"};
    static final String[] PROJECTS={"通用","结构 / 仿真","嵌入式"};
    int waitMs(){return radioMode()?pref.getInt("talkDelay",250):pref.getInt("delay",850);}
    String modes(){return ""+pref.getInt("wx",0)+pref.getInt("fs",0);}
    boolean on(String k){return pref.getBoolean(k,"fieldSync".equals(k)||"bootKey".equals(k)||"lockLink".equals(k)||"context".equals(k)||"buzz".equals(k)||"draftSave".equals(k));}
    void suspend(){autoEligible=false;ui.removeCallbacks(commit);}
    void noteUndo(String s){
        if(s.length()<=4096&&(undo.isEmpty()||!undo.peek().equals(s))){undo.push(s);if(undo.size()>28)undo.removeLast();}
        redo.clear();lastEdit=SystemClock.elapsedRealtime();
    }
    void step(boolean back){
        if(busy)return;
        ArrayDeque<String> from=back?undo:redo,to=back?redo:undo;
        if(from.isEmpty()){say(back?"没有更早的草稿":"没有可重做的修改",false);return;}
        to.push(draft.getText().toString());edit(from.pop());lastEdit=0;
        say(back?"已撤销手机上的修改":"已重做手机上的修改",false);
    }
    void replaceDraft(String v){if(busy)return;noteUndo(draft.getText().toString());edit(v);lastEdit=0;}
    void addAtCursor(String s){
        if(busy)return;
        int a=Math.max(0,draft.getSelectionStart()),b=Math.max(a,draft.getSelectionEnd());
        String raw=draft.getText().toString();replaceDraft(raw.substring(0,a)+s+raw.substring(b));
        draft.setSelection(a+s.length());draft.requestFocus();
    }
    void star(String s){
        s=s.trim().replace('\n',' ');if(s.length()==0){say("先写一句想收藏的话",true);return;}
        String old=pref.getString("short",Phrases.SHORT);
        if(s.length()>300||old.length()+s.length()>15999){say("请精简短语或词库",true);return;}
        if(!Arrays.asList(old.split("\n")).contains(s))pref.edit().putString("short",s+"\n"+old).apply();
        refreshChips();say("已加入常用短语",false);
    }
    String correct(String s){
        if(on("raw"))return s;
        String rules=pref.getString("dict",Phrases.DEFAULTS);
        int project=pref.getInt("project",0);
        if(s.length()<=4096)return Phrases.format(s,rules,project,false,on("filler"),on("trimdot"));
        StringBuilder b=new StringBuilder(s.length());
        for(String part:LongSpeech.split(s,1900))b.append(Phrases.format(part,rules,project,false,false,false));
        String out=b.toString();
        if(on("filler"))out=Phrases.tidy(out,0);
        return on("trimdot")?Phrases.tidy(out,1):out;
    }
    void preview(){
        suspend();String raw=draft.getText().toString();
        if(raw.isEmpty()){say("草稿为空",true);return;}
        String fixed;
        try{fixed=correct(raw);}catch(Exception e){say("请先精简草稿",true);return;}
        Sheet s=new Sheet("上屏预览");s.text(fixed.replace("\r\n"," ").replace('\n',' ').replace('\t',' '));
        s.primary("应用到草稿",()->{s.d.dismiss();replaceDraft(fixed);});s.action("继续编辑",s.d::dismiss);s.show();
    }
    void templates(){
        String[] titles={"接着做","分析问题","结构评审","仿真对比","试验方案","飞书纪要","代码检查","待办整理","自定义短语"};
        String[] texts={
         "请接着完成剩余工作，验证结果后告诉我还有哪些限制。",
         "请依据已有证据分析原因，列出验证办法和下一步建议。",
         "请检查装配干涉、公差、材料、工艺和成本，按风险排序并给出修改建议。",
         "请对比两版模型的边界条件、收敛情况、能量平衡和关键温度，并标明仍需实测的部分。",
         "请整理试验目的、变量、样本、步骤和判定条件，附原始数据记录表。",
         "请将这段内容整理为会议结论、待办、负责人和截止日期，缺失的信息标为待确认。",
         "请检查刚才的修改，优先复现问题，修复并补充回归测试。",
         "请按优先级整理待办，给出下一步动作和需要我决定的事项。"};
        Sheet s=new Sheet("插入模板");
        for(int n=0;n<texts.length;n++){int j=n;s.go(null,titles[n],texts[n],()->addAtCursor(texts[j]));}
        s.go("pen","自定义短语","",()->editList(false));s.show();
    }
    void polish(){
        String raw=draft.getText().toString();Sheet sheet=new Sheet("整理草稿");
        String[] titles={"去掉常见语气词","删掉末尾句号","合并空行和多余空格","删掉最后一句","添加换行","转成项目符号列表","复制到手机剪贴板"};
        for(int i=0;i<titles.length;i++){
            int j=i;sheet.go(null,titles[i],"",()->{
                if(j==4){addAtCursor("\n");return;}
                if(j==6){getSystemService(android.content.ClipboardManager.class).setPrimaryClip(ClipData.newPlainText("语音上屏",raw));say("已复制到手机剪贴板",false);return;}
                if(j==5){replaceDraft("• "+raw.trim().replaceAll("[。！？；\\n]+(?=.)","\n• "));return;}
                replaceDraft(Phrases.tidy(raw,j));
            });
        }
        sheet.show();
    }
    void keepScreen(){if(on("keep")||wave!=null&&wave.active)getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);else getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);}
    @Override public boolean dispatchKeyEvent(KeyEvent e){
        if(wave!=null&&wave.active&&e.getKeyCode()==KeyEvent.KEYCODE_BACK){wave.abort();return true;}
        int c=e.getKeyCode();
        if(radioMode()&&c==KeyEvent.KEYCODE_VOLUME_UP)return super.dispatchKeyEvent(e);
        if((c==KeyEvent.KEYCODE_VOLUME_DOWN||c==KeyEvent.KEYCODE_VOLUME_UP)&&visible&&hasWindowFocus()&&live!=null&&on("vol")){
            if(e.getAction()==KeyEvent.ACTION_DOWN&&e.getRepeatCount()==0){heldKey=true;suspend();}
            if(e.getAction()==KeyEvent.ACTION_UP&&heldKey){
                heldKey=false;
                if(!e.isCanceled()&&!busy){
                    if(c==KeyEvent.KEYCODE_VOLUME_DOWN)send(false);
                    else if(e.getEventTime()-e.getDownTime()>=700)send(true);
                    else say("长按音量上键 0.7 秒再松手才会发送",false);
                }
            }
            return true;
        }
        return super.dispatchKeyEvent(e);
    }
    boolean enhanced(){
        if(live==null){say("尚未连接，请点电脑选择设备",true);return false;}
        if(live.version<2){say("请先升级电脑端到 1.1",true);return false;}
        return true;
    }
    void desk(String op){
        if(!enhanced())return;
        desktopKeys.reset();suspend();armed=false;
        request(live,op,"",r->{group=r.optString("target");scene(group);refreshBar();say("ready".equals(r.optString("code"))?"已定位电脑输入框":"请手动点一下目标输入框",group.isEmpty());});
    }
    void copyToPc(){
        if(!enhanced()||busy)return;
        String s=draft.getText().toString();if(s.trim().isEmpty()){say("请先输入文字",true);return;}
        Link target=live;
        confirm("复制到"+labels[target.slot]+"？","电脑剪贴板将被草稿原文覆盖。保留换行，不会粘贴或发送。","复制",()->{
            if(live!=target||busy)return;
            desktopKeys.reset();previous=armed=false;request(target,"copy",s,r->{boolean ok="copied".equals(r.optString("code"));if(ok)remember(s);say(ok?"已复制到电脑，请在目标处粘贴":"复制失败，请检查电脑",!ok);});
        });
    }
    void speed(){
        if(live==null){say("尚未连接，请点「电脑」添加或重连",true);return;}
        say("正在测试蓝牙往返…",false);measure(live,new long[5],0);
    }
    void measure(Link l,long[] samples,int i){
        request(l,"ping","",r->{samples[i]=r.optLong("ms");
            if(i<4)measure(l,samples,i+1);
            else{
                Arrays.sort(samples);
                if(!visible||isFinishing()||!hasWindowFocus())return;
                say("蓝牙往返中位数 "+samples[2]+" ms",false);
                Sheet sheet=new Sheet("连接诊断");
                sheet.text(name(l.slot)+"   ·   "+labels[l.slot]);
                sheet.section("5 次蓝牙往返");
                sheet.text("中位数 "+samples[2]+" ms    最快 "+samples[0]+" ms    最慢 "+samples[4]+" ms\n不含语音识别时间");
                sheet.section("本次使用");sheet.text(batches+" 段，共 "+chars+" 字\n电脑端 "+l.release+"    手机端 3.11.1");
                sheet.primary("检查输入框",()->{sheet.d.dismiss();desk("check");});sheet.show();
            }
        });
    }


}

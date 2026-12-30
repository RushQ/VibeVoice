package cn.neobuddy.input;
import static org.junit.Assert.*;
import android.os.*;
import android.view.*;
import android.view.inputmethod.*;
import org.json.JSONObject;
import org.junit.*;
import org.junit.runner.RunWith;
import org.robolectric.*;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.*;
import java.util.*;
import java.time.Duration;

/** Real Activity, lifecycle, EditText / InputConnection, gesture and timer tests.
 * Only the Bluetooth transport and native IME endpoint are doubles. */
@RunWith(RobolectricTestRunner.class)
@Config(sdk=35,manifest=Config.NONE,qualifiers="zh-rCN-w412dp-h914dp-xhdpi")
@LooperMode(LooperMode.Mode.PAUSED)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
public class Smoke {
    public static class Page extends Main {
        final List<String> log=new ArrayList<>();
        int connections; boolean combine,refusePut,refuseErase; final List<String> insertions=new ArrayList<>();
        boolean brokenWake,notReady;
        int erasedCount=-1,deskN,nonce;
        ArrayDeque<Integer> redoCuts=new ArrayDeque<>();
        PrivateLog fake;
        ArrayList<Boolean> breaks=new ArrayList<>();
        String expected="",atCaret="",wrap="ok"; JSONObject observed;
        @Override PrivateLog openDraft(){return fake;}
        @Override boolean allowed(){return true;}
        @Override public boolean hasWindowFocus(){return true;}
        @Override void identifyKeyboard(){doubao=true;imeName="豆包输入法";}
        @Override void keyboard(){}
        @Override void syncService(){}
        @Override boolean screenLocked(){return true;}
        @Override void start(int req,boolean add){
            if(!visible||live!=null)return;
            ++connections;live=new Link(1);live.release="3.6";live.version=3;
            state.setText("●  家庭电脑   ·   测试");refreshBar();
        }
        @Override void request(Link l,String op,String val,Done done){
            log.add(op);
            if(op.equals("put")||op.equals("more")){insertions.add(op.equals("put")?val:val.substring(32));breaks.add(deliveringLine);expected=expectedScene;}
            if(op.equals("erase"))erasedCount=Integer.parseInt(val.split("/")[1]);
            if(brokenWake&&"wake".equals(op))return;
            ui.postDelayed(()->{
                if(live!=l)return;
                try{
                    String result=op.equals("put")?"put":op.equals("arm")?(notReady?"focus":"ready"):"ok";
                    if(op.equals("enter"))result="entered";
                    if(op.equals("erase"))result="erased";
                    JSONObject r=new JSONObject().put("code",result).put("target","note").put("ms",25);
                    if(op.equals("preview")&&!atCaret.isEmpty()){
                        deskN=atCaret.length();redoCuts.clear();
                        r.put("code","preview").put("preview",atCaret).put("receipt",String.format(Locale.ROOT,"%032x",++nonce)).put("remaining",deskN);
                    }
                    if((op.equals("put")||op.equals("more"))&&deliveringLine&&l.cursor)r.put("wrap",wrap);
                    if(l.keys&&(op.equals("put")||op.equals("more")||op.equals("erase")||op.equals("restore"))){
                        if(op.equals("put")){deskN=(combine?deskN:0)+val.length()+(deliveringLine?1:0);redoCuts.clear();}
                        if(op.equals("more")){r.put("code","put");deskN=val.length()-32;}
                        if(op.equals("erase")){int n=erasedCount==0?deskN:erasedCount;deskN-=n;redoCuts.push(n);}
                        if(op.equals("restore")){deskN+=redoCuts.pop();r.put("code","restored");}
                        r.put("receipt",String.format(Locale.ROOT,"%032x",++nonce)).put("remaining",deskN).put("restorable",redoCuts.isEmpty()?0:redoCuts.peek());
                    }
                    if(op.equals("put")&&refusePut)r.put("code","blocked");
                    if(op.equals("erase")&&refuseErase)r.put("code","moved");
                    if(op.equals("follow")&&observed!=null)r=observed;
                    done.run(r);
                }catch(Exception e){throw new AssertionError(e);}
            },25);
        }
    }
    static class Key extends WaveHold{
        int startCount,stopCount;
        boolean stuck,refuse,listening;
        Key(Page m){super(m);}
        @Override int mode(){return AUTO;}
        @Override boolean enabled(){return true;}
        @Override int control(int op){
            if(op==WaveAccess.START){
                startCount++;
                if(refuse)return WaveAccess.MISSING;
                listening=true;return WaveAccess.START;
            }
            if(op==WaveAccess.STOP){
                stopCount++;if(!stuck)listening=false;return WaveAccess.STOP;
            }
            return listening?WaveAccess.STOP:WaveAccess.START;
        }
    }
    ActivityController<Page> c;
    Page p;
    Key k;
    long start;
    int puts(){return Collections.frequency(p.log,"put");}
    void step(long ms){Shadows.shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms));}
    void focus(){
        p.draft.requestFocus();p.radio.setIme(true);
        assertTrue(p.draft.hasFocus());assertNotNull(p.live);
    }
    @Before public void setup(){
        c=Robolectric.buildActivity(Page.class);p=c.get();
        c.create().start().resume().visible();
        p.pref.edit().putBoolean("persist",false).apply();
        p.wave=k=new Key(p);step(165);focus();
        int w=824,h=1828;
        p.page.measure(View.MeasureSpec.makeMeasureSpec(w,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(h,View.MeasureSpec.EXACTLY));
        p.page.layout(0,0,w,h);focus();
    }
    @After public void teardown(){if(c!=null)c.pause().stop().destroy();}
    void action(int type,float x,float y){
        if(type==MotionEvent.ACTION_DOWN)start=SystemClock.uptimeMillis();
        MotionEvent event=MotionEvent.obtain(start,SystemClock.uptimeMillis(),type,x,y,0);
        try{p.radio.dial.dispatchTouchEvent(event);}finally{event.recycle();}
    }
    void down(){action(MotionEvent.ACTION_DOWN,48,64);assertTrue(k.active);}
    void up(){action(MotionEvent.ACTION_UP,48,64);}
    void text(String words){
        InputConnection input=p.draft.onCreateInputConnection(new EditorInfo());assertNotNull(input);
        assertTrue(input.commitText(words,1));
    }
    @Test public void wholeButton(){
        int w=p.radio.dial.getWidth(),h=p.radio.dial.getHeight();
        int[] top=new int[2];p.radio.dial.getLocationOnScreen(top);
        System.out.println("dial="+w+"x"+h+" center="+(top[1]+h/2)+" of "+p.page.getHeight());
        assertTrue(w>680&&h>=380&&h<=445);
        assertEquals(1348,top[1]+h/2,2);
        for(int[] point:new int[][]{{3,3},{w-3,3},{w/2,h/2},{3,h-3},{w-3,h-3}}){
            action(MotionEvent.ACTION_DOWN,point[0],point[1]);assertTrue(k.active);
            step(160);action(MotionEvent.ACTION_UP,point[0],point[1]);step(200);
        }
        assertEquals(5,k.startCount);assertEquals(5,k.stopCount);
    }
    @Test public void releaseOnly(){
        down();step(240);text("测试中文");step(1630);
        assertEquals(0,puts());up();step(190);assertEquals(0,puts());
        step(600);assertEquals(1,puts());assertEquals(0,p.draft.length());step(5000);
        assertEquals(1,puts());assertFalse(p.log.contains("send"));assertFalse(p.log.contains("both"));
    }
    @Test public void delayedFinalText(){
        down();step(590);up();step(530);text("稍晚返回");step(540);assertEquals(1,puts());
    }
    @Test public void composition(){
        down();step(220);
        InputConnection in=p.draft.onCreateInputConnection(new EditorInfo());in.setComposingText("正在听",1);up();step(1400);
        assertEquals(0,puts());in.commitText("结束了",1);step(550);assertEquals(1,puts());
    }
    @Test public void rejectedStart(){
        k.refuse=true;action(MotionEvent.ACTION_DOWN,17,19);up();text("留在手机");step(4800);
        assertFalse(k.active);assertTrue(k.problem);assertEquals(0,puts());
    }
    @Test public void failedStop(){
        k.stuck=true;down();step(240);text("不应发送");up();step(5500);
        assertFalse(k.active);assertTrue(p.radioPaused);assertEquals(0,puts());
    }
    @Test public void cancelSlide(){
        down();step(340);text("取消");action(MotionEvent.ACTION_MOVE,100,-80);assertTrue(k.cancelHint);
        action(MotionEvent.ACTION_UP,100,-80);step(2800);assertEquals(0,puts());
    }
    @Test public void interrupt(){
        down();step(320);text("未结束");action(MotionEvent.ACTION_CANCEL,9,11);step(5000);
        assertFalse(k.active);assertEquals(0,puts());
    }
    @Test public void focusInvalid(){
        p.notReady=true;down();step(350);text("不能写入");up();step(5400);
        assertEquals(0,puts());assertTrue(p.draft.length()>0);
    }
    @Test public void lockCycle(){
        Main.Link same=p.live;assertTrue(p.on("lockLink"));
        c.pause().stop();step(70000);assertTrue(p.parked);assertTrue(p.log.contains("park"));assertTrue(p.log.contains("ping"));
        c.restart().start().resume();step(1000);assertSame(same,p.live);assertTrue(p.log.contains("wake"));
        assertEquals(1,p.connections);assertTrue(p.readyForInput());assertEquals(0,puts());
    }
    @Test public void wakeTimeout(){
        Main.Link old=p.live;p.brokenWake=true;c.pause().stop();step(5000);c.restart().start().resume();step(2600);
        assertNotSame(old,p.live);assertEquals(2,p.connections);assertEquals(0,puts());
    }
    @Test public void lockDuringSpeech(){
        down();text("草稿");step(350);c.pause().stop();step(5200);c.restart().start().resume();step(1800);
        assertFalse(k.active);assertEquals(0,puts());assertTrue(p.draft.length()>0);
    }
    @Test public void lockAfterRelease(){
        down();text("还没确认");step(320);up();step(100);c.pause().stop();step(5400);c.restart().start().resume();step(850);
        assertEquals(0,puts());
    }
    @Test public void twoTaps(){
        p.selectMode(1);assertTrue(p.tapping());
        p.radio.dial.performClick();step(640);assertTrue(k.tapActive());assertEquals(1,k.startCount);
        assertTrue(k.wantsPress());text("前半段");step(2400);assertEquals(0,puts());
        p.radio.dial.performClick();step(750);assertEquals(1,k.stopCount);assertEquals(1,puts());assertFalse(k.tapActive());
        assertFalse(p.log.contains("enter"));
    }
    @Test public void tapCancelAndSleep(){
        p.selectMode(1);p.radio.dial.performClick();step(240);text("不要上屏");step(200);
        p.radio.keys.enter.performClick();step(960);assertFalse(k.active);assertEquals(0,puts());assertFalse(p.log.contains("enter"));
    }
    @Test public void tapInterrupted(){
        p.selectMode(1);p.radio.dial.performClick();step(240);text("不要上屏");step(260);
        c.pause().stop();step(980);assertFalse(k.active);assertEquals(0,puts());assertFalse(p.log.contains("enter"));
    }
    @Test public void tapNoTimeout(){
        p.selectMode(1);p.radio.dial.performClick();step(61500);
        assertTrue(k.active);assertEquals(0,puts());assertFalse(p.log.contains("enter"));
        assertTrue((p.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)!=0);
        text("第一段测试正在进行，应该看到我刚才说的这句话。");step(1950);
        text("另外这一句要接在下一行，结尾也不能被截断。");
        step(170);
        String live=p.radio.transcript.body.getText().toString();
        assertTrue(live.contains("\n"));assertTrue(live.endsWith("不能被截断。"));
        assertTrue(p.radio.transcript.body.getMaxLines()<0||p.radio.transcript.body.getMaxLines()>3);
        assertEquals(0,puts());p.radio.dial.performClick();step(950);assertEquals(1,puts());
        assertTrue((p.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)==0);
    }
    @Test public void holdNoTimeout(){
        down();text("还没结束");step(63500);assertTrue(k.active);assertEquals(0,puts());up();step(1100);assertEquals(1,puts());
    }
    @Test public void hypothesesReplace(){
        down();InputConnection c=p.draft.onCreateInputConnection(new EditorInfo());
        c.setComposingText("天气",1);step(120);c.setComposingText("天气真好",1);step(180);
        assertEquals("天气真好",p.radio.transcript.body.getText().toString());
        assertTrue(p.radio.transcript.isShown());assertEquals(0,puts());c.commitText("天气真好。",1);
        up();step(950);assertEquals(1,puts());
    }
    @Test public void multiBlock() throws Exception {
        p.live.keys=p.live.blocks=true;
        String data="段落含有数字12.34和汉字。".repeat(375);
        assertEquals(data,String.join("",LongSpeech.split(data,1050)));
        assertTrue(data.length()>4096);
        down();step(440);text(data);up();step(1750);
        assertEquals(1,puts());assertTrue(p.log.contains("more"));assertEquals("",p.draft.getText().toString());
        assertFalse(p.log.contains("enter"));assertFalse(p.log.contains("both"));
    }
    void posted(){
        p.live.keys=p.live.restore=true;down();step(500);text("测试删除回车");up();step(900);
        assertTrue(p.desktopKeys.ready());assertEquals(6,p.desktopKeys.count);
    }
    @Test public void enterOnce(){
        posted();p.radio.keys.enter.performClick();p.radio.keys.enter.performClick();step(420);
        assertEquals(1,Collections.frequency(p.log,"enter"));assertFalse(p.desktopKeys.ready());
        assertEquals(1,puts());
    }
    @Test public void clearOnEditScreen(){
        posted();p.switchMode(false);step(500);assertFalse(p.radioMode());assertFalse(p.draft.getShowSoftInputOnFocus());
        p.editKeys.erase.performClick();step(400);
        assertEquals(1,p.erasedCount);assertEquals(1,Collections.frequency(p.log,"erase"));
    }
    void glide(int type,float x,float y){
        MotionEvent e=MotionEvent.obtain(0,SystemClock.uptimeMillis(),type,x,y,0);
        try{p.radio.keys.erase.dispatchTouchEvent(e);}finally{e.recycle();}
    }
    @Test public void swipeCharacters(){
        posted();glide(0,p.dp(135),20);glide(2,p.dp(108),20);assertEquals(-1,p.erasedCount);glide(1,p.dp(108),20);step(340);
        assertEquals(2,p.erasedCount);assertFalse(p.log.contains("enter"));
    }
    void vertical(int dy){
        glide(0,p.dp(95),p.dp(22));glide(2,p.dp(96),p.dp(22+dy));glide(1,p.dp(96),p.dp(22+dy));step(135);
    }
    @Test public void tapThenRestore(){
        posted();glide(0,120,31);glide(1,120,31);step(110);assertEquals(1,p.erasedCount);
        assertEquals(5,p.desktopKeys.count);assertTrue(p.desktopKeys.canRestore());vertical(45);
        assertEquals(6,p.desktopKeys.count);assertFalse(p.desktopKeys.canRestore());
    }
    @Test public void clearThenRestore(){
        posted();vertical(-55);assertEquals(0,p.erasedCount);assertFalse(p.desktopKeys.ready());
        assertTrue(p.desktopKeys.canRestore());assertEquals(6,p.desktopKeys.restorable);
        p.radio.keys.enter.performClick();assertFalse(p.log.contains("enter"));
        vertical(48);assertTrue(p.desktopKeys.ready());assertEquals(6,p.desktopKeys.count);
        assertEquals(1,Collections.frequency(p.log,"restore"));
    }
    @Test public void repeatAndRecoverEach(){
        posted();for(int i=0;i<3;i++)p.radio.keys.erase.performClick();step(300);
        assertEquals(3,p.desktopKeys.count);assertEquals(3,Collections.frequency(p.log,"erase"));
        vertical(46);assertEquals(4,p.desktopKeys.count);vertical(47);assertEquals(5,p.desktopKeys.count);
        vertical(48);assertEquals(6,p.desktopKeys.count);vertical(46);assertEquals(3,Collections.frequency(p.log,"restore"));
    }
    @Test public void verticalCancel(){
        posted();glide(0,210,20);glide(2,210,-150);glide(1,210,19);step(200);
        assertEquals(-1,p.erasedCount);assertTrue(p.desktopKeys.ready());vertical(38);assertFalse(p.log.contains("restore"));
    }
    @Test public void swipeCancel(){
        posted();glide(0,212,10);glide(2,120,10);glide(1,211,10);step(180);
        assertEquals(-1,p.erasedCount);assertTrue(p.desktopKeys.ready());
        glide(0,212,10);glide(2,120,10);glide(3,10,10);step(400);
        assertEquals(-1,p.erasedCount);assertTrue(p.desktopKeys.ready());
    }
    @Test public void wakeCannotEditOldText(){
        posted();c.pause().stop();step(900);c.restart().start().resume();step(1250);
        assertFalse(p.desktopKeys.ready());p.radio.keys.enter.performClick();p.radio.keys.erase.performClick();
        assertFalse(p.log.contains("erase"));assertFalse(p.log.contains("enter"));
    }
    @Test public void legacyDoesNotSendKeys(){
        p.radio.keys.enter.performClick();p.radio.keys.erase.performClick();
        assertFalse(p.log.contains("erase"));assertFalse(p.log.contains("enter"));
    }
    @Test public void protocol() throws Exception {
        String id="0123456789abcdef0123456789abcdef";
        JSONObject ret=p.command("enter",id), cut=p.command("erase",id+"/4");
        JSONObject undo=p.command("restore",id);assertEquals(id,undo.getString("receipt"));assertEquals(2,undo.length());
        JSONObject more=p.command("more",id+"续写");assertEquals("续写",more.getString("text"));assertEquals(id,more.getString("receipt"));
        assertFalse(ret.has("text"));assertFalse(ret.has("modes"));assertFalse(ret.has("count"));
        assertEquals(id,cut.getString("receipt"));assertEquals(4,cut.getInt("count"));assertFalse(cut.has("text"));
    }
    @Test public void weTypeProfile(){
        android.graphics.Rect ime=new android.graphics.Rect(0,1752,1260,2800);
        float scale=490/160f;
        android.graphics.Rect key=VoiceSpot.preset(ime,scale,"com.tencent.wetype");
        assertNotNull(key);assertTrue(new android.graphics.Rect(425,2480,833,2635).contains(key));
        assertFalse(VoiceSpot.safe(ime,1120,2540,scale));assertFalse(VoiceSpot.safe(ime,630,1840,scale));
        assertTrue(VoiceSpot.safe(ime,630,2558,scale));
        assertTrue(SpaceKey.named("按住说话"));assertTrue(SpaceKey.named("长按语音输入"));
    }
    @Test public void names(){
        assertTrue(SpaceKey.named("空格，长按语音输入"));assertTrue(SpaceKey.named("Space"));
        assertFalse(SpaceKey.named("发送"));assertFalse(SpaceKey.named("空格设置"));assertFalse(SpaceKey.named("退格"));assertFalse(SpaceKey.named(null));
    }

    @Test public void dragPreviewTracksWordsAndCancel(){
        posted();glide(0,p.dp(135),20);glide(2,p.dp(108),20);
        assertEquals("测试删除▏回车",p.trail.text.getText().toString());
        assertEquals(-1,p.erasedCount);glide(2,p.dp(93),20);
        assertEquals("测试删▏除回车",p.trail.text.getText().toString());
        glide(2,p.dp(135),20);assertNull(p.trail.card);glide(1,p.dp(135),20);
        step(330);assertFalse(p.log.contains("erase"));
        vertical(-60);assertEquals("",p.trail.current);
        glide(0,95,80);glide(2,95,180);assertEquals("▏测试删除回车",p.trail.text.getText().toString());
        glide(1,95,180);step(340);assertEquals("测试删除回车",p.trail.current);
    }
    @Test public void graphemeAndJoin(){
        p.trail.put(p.live,"中👋🏽",2,false);assertEquals(2,p.trail.size());
        p.trail.put(p.live,"文",3,true);assertEquals("👋🏽文\u2028",p.trail.current);
        p.trail.apply(false,2,1);assertEquals("👋🏽",p.trail.current);
        p.trail.apply(true,2,3);assertEquals("👋🏽文\u2028",p.trail.current);
        p.trail.clear();assertEquals("",p.trail.current);
    }
    @Test public void onlyHoldBreak(){
        p.live.keys=p.live.suite=p.live.restore=true;
        assertEquals("0001",p.profile());p.pref.edit().putBoolean("breakHold",true).apply();
        down();step(520);text("第一段");up();step(1100);
        assertEquals(Arrays.asList(true),p.breaks);assertEquals("第一段\u2028",p.trail.current);
        assertEquals("mic",p.radio.dial.symbol);assertEquals("按住说话",p.radio.dial.label);
        p.selectMode(1);focus();step(220);p.radio.dial.performClick();step(590);text("第二段");p.radio.dial.performClick();step(1000);
        assertEquals(Arrays.asList(true,false),p.breaks);assertFalse(p.log.contains("enter"));
    }
    @Test public void lineOnLastBlock(){
        p.live.keys=p.live.suite=p.live.blocks=true;p.pref.edit().putBoolean("breakHold",true).apply();
        down();step(590);text(String.join("",Collections.nCopies(2450,"文")));up();step(1200);
        assertEquals(Arrays.asList(false,false,true),p.breaks);assertFalse(p.log.contains("enter"));
    }
    @Test public void contextDoesNotSubmit(){
        p.live.keys=p.live.suite=true;p.scene("wx");
        p.radio.context.insert("fs","旧窗口");assertEquals(0,puts());
        p.radio.context.insert("wx","收到");step(430);
        assertEquals(1,puts());assertEquals("wx",p.expected);assertFalse(p.log.contains("enter"));assertFalse(p.log.contains("both"));
        p.pref.edit().putBoolean("context",false).apply();p.scene("fs");
        assertEquals("",p.scene);p.radio.context.insert("fs","跳过");step(200);assertEquals(1,puts());
    }
    @Test public void hostPreference(){
        assertEquals(-1,Connections.best(new int[]{-1,-1},1));
        assertEquals(1,Connections.best(new int[]{0,4},1));
        assertEquals(0,Connections.best(new int[]{0,50},1));
        assertEquals(4,Connections.best(new int[]{-1,60,-1,-1,5,24},0));
    }
    @Test public void perKeyboardLayout(){
        VoiceSpot spot=p.directMic.spot;p.imePackage=VoiceSpot.WX;
        android.graphics.Rect a=new android.graphics.Rect(0,1300,824,1990),b=new android.graphics.Rect(0,1380,824,1990);
        spot.remember(a,405,1820);spot.remember(b,415,1810);
        assertEquals(405,p.pref.getInt(spot.layout(a)+"x",0));assertEquals(415,p.pref.getInt(spot.layout(b)+"x",0));
        p.imePackage="com.vivo.ai.ime.nex";assertFalse(spot.saved());
        assertTrue(SpaceKey.named("0，长按语音输入"));assertTrue(SpaceKey.named("长按说话"));
        assertFalse(SpaceKey.named("空格，长按切换语言"));
    }
    @Test public void encryptedRecoveryNeverAutoSends()throws Exception{
        p.fake=new PrivateLog(p,true){
            final javax.crypto.SecretKey local=javax.crypto.KeyGenerator.getInstance("AES").generateKey();
            @Override javax.crypto.SecretKey key(boolean create){return local;}
        };
        p.vault.open();p.draftHost=1;p.edit("示例草稿");step(370);
        Main.saves.submit(()->{}).get();
        assertFalse(new String(p.fake.file.readFully(),"UTF-8").contains("示例草稿"));
        p.vault.restoring=true;p.edit("");p.vault.restoring=false;p.vault.open();step(5000);
        assertEquals("示例草稿",p.draft.getText().toString());assertEquals(1,p.draftHost);assertTrue(p.unknown);
        assertEquals(0,puts());p.edit("");Main.saves.submit(()->{}).get();assertNull(p.fake.load());
    }

    void cursor(String s){
        p.live.cursor=p.live.suite=p.live.keys=p.live.restore=true;p.atCaret=s;
    }
    @Test public void oldTextTapThenUndo(){
        cursor("已有原文");assertEquals(0,p.desktopKeys.count);
        glide(0,100,85);glide(1,100,85);step(150);
        assertEquals(1,p.erasedCount);assertEquals("已有原",p.trail.current);
        assertTrue(p.desktopKeys.external);p.radio.keys.enter.performClick();step(50);assertFalse(p.log.contains("enter"));
        vertical(50);assertEquals("已有原文",p.trail.current);
    }
    @Test public void oldTextPreviewBeforeDeletion(){
        cursor("旧的原文");step(1300);assertFalse(p.log.contains("preview"));
        glide(0,p.dp(135),20);glide(2,p.dp(108),20);step(90);
        assertEquals("旧的▏原文",p.trail.text.getText().toString());assertFalse(p.log.contains("erase"));
        glide(1,p.dp(108),20);step(140);assertEquals("旧的",p.trail.current);
        assertEquals(2,p.erasedCount);step(26000);assertTrue(p.trail.current.isEmpty());
    }
    @Test public void invalidAndCancelledCaret(){
        cursor("");glide(0,90,32);glide(1,90,32);step(240);assertFalse(p.log.contains("erase"));
        cursor("文档");glide(0,90,32);glide(3,90,32);step(240);assertFalse(p.log.contains("erase"));assertFalse(p.busy);
    }
    @Test public void diagonalClearAndUndo(){
        posted();glide(0,220,200);glide(2,100,85);glide(1,100,85);step(200);
        assertEquals(0,p.desktopKeys.count);vertical(54);assertEquals(6,p.desktopKeys.count);
        glide(0,110,220);glide(2,220,100);glide(1,220,100);step(200);assertEquals(0,p.desktopKeys.count);
    }
    @Test public void progressNeverReplacesMic(){
        cursor("");p.radio.wrap.performClick();assertTrue(p.on("breakHold"));
        down();step(570);text("真实换行");up();step(85);
        assertEquals("mic",p.radio.dial.symbol);assertEquals("按住说话",p.radio.dial.label);
        step(780);assertEquals(3,p.radio.grade);assertTrue(p.radio.outcome.contains("已换行"));assertEquals("真实换行\n",p.trail.current);
        assertEquals(4,p.usage.read("all.chars"));assertTrue(p.usage.read("all.ms")>=550);
        assertEquals(1,p.usage.read("all.count"));p.usage.show();step(160);
    }
    @Test public void feedbackWhenNoBreak(){
        cursor("");p.wrap="unsupported";p.changeBreak();
        down();step(580);text("文字");up();step(830);
        assertEquals(5,p.radio.grade);assertTrue(p.radio.outcome.contains("不支持换行"));assertEquals("按住说话",p.radio.dial.label);
    }
    @Test public void voiceStats(){
        p.usage.record(p.now(),48,12000,80,0,1,true);
        p.usage.record(p.now(),10,0,100,2,0,false);
        assertEquals(58,p.usage.read("all.chars"));assertEquals(2,p.usage.read("all.count"));
        assertEquals(1,p.usage.read("all.verified"));assertEquals("240",Usage.rate(p.usage.read("all.spoken"),p.usage.read("all.ms")));
        assertEquals(48,p.usage.read("all.host1"));p.pref.edit().putBoolean("noStats",true).apply();
        p.usage.record(p.now(),50,1000,0,0,0,true);assertEquals(58,p.usage.read("all.chars"));
    }
    @Test public void noKeyRestartWhileLockedOrDrafted(){
        p.live.startup=true;p.pref.edit().putInt("pttMode",WaveHold.DIRECT).apply();
        p.resumeKey.attempt(true);step(700);assertFalse(p.log.contains("resumeKey"));
        p.edit("待发草稿");p.resumeKey.schedule();step(1200);assertFalse(p.log.contains("resumeKey"));
    }

    @Test public void neutralHeaderNeverReplacesWords(){
        cursor("");p.radio.wrap.performClick();
        LiveTranscript line=p.radio.transcript;
        down();step(510);
        assertTrue(line.status.getText().toString().contains("正在听写"));assertEquals("",line.body.getHint().toString());
        text("真实内容");assertEquals("真实内容",line.body.getText().toString());
        up();step(1010);
        assertEquals("已上屏 · 已换行",line.status.getText().toString());
        assertEquals("真实内容\n",line.body.getText().toString());assertEquals(RadioPanel.SUB,line.status.getCurrentTextColor());
        assertEquals("按住说话",p.radio.dial.label);step(3500);
        assertEquals("真实内容\n",line.body.getText().toString());assertEquals(View.VISIBLE,line.getVisibility());
        p.radio.feedback("需要核对",true);
        assertEquals("需要核对",line.status.getText().toString());assertEquals(0xffffc183,line.status.getCurrentTextColor());assertEquals(SpeechSignal.ISSUE,line.signal.state);
        assertFalse(line.body.getText().toString().contains("核对"));
    }
    @Test public void noPreviewRetainedAcrossLock(){
        posted();step(200);
        assertEquals("测试删除回车",p.radio.transcript.body.getText().toString());
        c.pause().stop();step(150);assertEquals("",p.radio.transcript.body.getText().toString());
        c.restart().start().resume();step(250);assertEquals("",p.radio.transcript.body.getText().toString());
    }
    @Test public void caretTextNeverBecomesTranscript(){
        cursor("已有内容");glide(0,100,91);glide(1,100,91);step(350);
        assertEquals("",p.radio.transcript.body.getText().toString());
        assertEquals(RadioPanel.SUB,p.radio.transcript.status.getCurrentTextColor());
    }

    void reviewPage(){
        cursor("");p.live.blocks=true;p.pref.edit().putBoolean("reviewFirst",true).apply();
        p.refreshBar();assertTrue(p.speech.review());assertEquals("先预览",p.radio.transcript.mode.getText().toString());
    }
    void speak(String text){
        if(p.tapping()){p.radio.dial.performClick();step(430);text(text);p.radio.dial.performClick();}
        else{down();step(460);text(text);up();}
        step(910);
    }
    String shown(){return p.radio.transcript.body.getText().toString();}
    void right(){
        glide(0,60,48);glide(2,180,49);glide(1,180,49);step(155);
    }
    void confirmPage(){p.radio.keys.enter.performClick();step(480);}
    @Test public void reviewDefaultSharedPage(){
        reviewPage();speak("首句");
        assertEquals("首句",shown());assertEquals(0,puts());assertFalse(p.log.contains("arm"));
        p.selectMode(1);focus();step(150);p.radio.dial.performClick();step(410);
        assertEquals("首句",shown());text("再续");assertEquals("首句再续",shown());
        p.radio.dial.performClick();step(850);p.selectMode(0);focus();step(180);
        assertEquals("首句再续",shown());assertEquals(0,puts());assertEquals("确认上屏",p.radio.keys.enter.getText().toString());
        confirmPage();assertEquals(1,puts());assertEquals("首句再续",shown());assertFalse(p.log.contains("enter"));
        assertTrue(p.desktopKeys.ready());assertTrue(p.speech.pending.isEmpty());
        speak("第三");assertEquals("首句再续第三",shown());assertEquals(1,puts());
        confirmPage();assertEquals(Arrays.asList("首句再续","第三"),p.insertions);
        assertEquals("首句再续第三",shown());assertEquals(2,puts());assertFalse(p.log.contains("enter"));
        confirmPage();assertEquals(1,Collections.frequency(p.log,"enter"));assertEquals("",shown());
    }
    @Test public void reviewTouchLocalFast(){
        reviewPage();speak("甲乙丙丁");
        glide(0,p.dp(135),20);glide(2,p.dp(108),20);
        assertEquals("甲乙",shown());assertEquals("甲乙丙丁",p.speech.pending);
        glide(2,p.dp(135),20);assertEquals("甲乙丙丁",shown());glide(1,p.dp(135),20);
        glide(0,p.dp(135),20);glide(2,p.dp(108),20);glide(1,p.dp(108),20);
        assertEquals("甲乙",shown());right();assertEquals("甲乙丙丁",shown());
        p.radio.keys.erase.performClick();assertEquals("甲乙丙",shown());
        vertical(-55);assertEquals("",shown());right();assertEquals("甲乙丙",shown());
        vertical(55);assertEquals("甲乙丙丁",shown());
        p.radio.transcript.clear.performClick();assertEquals("",shown());right();assertEquals("甲乙丙丁",shown());
        assertEquals(0,puts());assertFalse(p.log.contains("erase"));assertFalse(p.log.contains("preview"));
    }
    @Test public void reviewUnicodeAndDiscardRedo(){
        reviewPage();speak("甲👋🏽");p.radio.keys.erase.performClick();assertEquals("甲",shown());
        right();assertEquals("甲👋🏽",shown());p.radio.keys.erase.performClick();speak("新字");right();
        assertEquals("甲新字",shown());assertEquals(0,puts());
    }
    @Test public void confirmedPreviewSwipeAndRestore(){
        reviewPage();speak("甲乙丙丁");confirmPage();assertTrue(p.desktopKeys.ready());
        glide(0,p.dp(135),20);glide(2,p.dp(108),20);
        assertEquals("甲乙",shown());assertFalse(p.log.contains("erase"));
        glide(1,p.dp(108),20);step(220);assertEquals("甲乙",shown());assertEquals(2,p.erasedCount);
        right();assertEquals("甲乙丙丁",shown());assertEquals(1,Collections.frequency(p.log,"restore"));
        vertical(-60);assertEquals("",shown());right();assertEquals("甲乙丙丁",shown());
        p.radio.transcript.clear.performClick();assertEquals("",shown());assertEquals(2,Collections.frequency(p.log,"erase"));
    }
    @Test public void reviewLineBreaksSurviveModeChange(){
        reviewPage();p.radio.wrap.performClick();speak("一段");speak("二段");
        p.selectMode(1);focus();step(190);speak("点按");
        assertEquals("一段\n二段\n点按",shown());assertEquals(0,puts());confirmPage();
        assertEquals(Arrays.asList("一段","二段","点按"),p.insertions);
        assertEquals(Arrays.asList(true,true,false),p.breaks);
        assertEquals("一段\n二段\n点按",shown());assertFalse(p.log.contains("enter"));
    }
    @Test public void noReplayOnReviewWake(){
        reviewPage();speak("未发");c.pause().stop();step(200);assertEquals("",shown());
        c.restart().start().resume();step(520);focus();step(4000);assertEquals("未发",shown());assertEquals(0,puts());
        p.speech.mode(false);assertEquals(0,puts());speak("继续");assertEquals("未发继续",shown());assertEquals(0,puts());
    }
    @Test public void phoneDraftProtected()throws Exception{
        reviewPage();
        final int[] writes={0,0};
        p.fake=new PrivateLog(p,true){
            @Override synchronized void save(byte[] data)throws Exception{
                ++writes[0];
                if(!new JSONObject(new String(data,"UTF-8")).optString("pending","").isEmpty())writes[1]++;
                super.save(data);
                // Robolectric runs Android AtomicFile on Windows. File.renameTo cannot
                // replace an existing destination there. Finish that rename using NIO.
                java.nio.file.Path base=file.getBaseFile().toPath();
                java.nio.file.Path staged=base.resolveSibling(base.getFileName()+".new");
                if(java.io.File.separatorChar=='\\'&&java.nio.file.Files.isRegularFile(staged))
                    java.nio.file.Files.move(staged,base,java.nio.file.StandardCopyOption.ATOMIC_MOVE,
                        java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            }
            final javax.crypto.SecretKey local=javax.crypto.KeyGenerator.getInstance("AES").generateKey();
            @Override javax.crypto.SecretKey key(boolean create){return local;}
        };
        p.vault.open();speak("草稿不丢");Main.saves.submit(()->{}).get();
        assertFalse(new String(p.fake.file.readFully(),"UTF-8").contains("草稿不丢"));
        assertTrue("pending in memory",p.speech.local());
        assertFalse("vault before",p.vault.blocked);
        JSONObject snapshot=new JSONObject(new String(p.fake.load(),"UTF-8"));
        assertFalse("saved last IME writes="+writes[0]+"/"+writes[1],snapshot.optString("pending","").isEmpty());
        assertTrue("saved duplicate",snapshot.getString("text").isEmpty());
        p.speech.set("");p.refreshBar();p.vault.open();
        assertFalse("vault after",p.vault.blocked);
        assertTrue("restored staged",p.speech.local());
        assertTrue("gate before",p.speech.uncertain);step(800);
        assertEquals("草稿不丢",shown());assertTrue("gate after",p.speech.uncertain);assertEquals(0,puts());
        p.radio.transcript.clear.performClick();Main.saves.submit(()->{}).get();assertNull(p.fake.load());
    }
    @Test public void liveModeKeepsPriorDuringNextUtterance(){
        cursor("");speak("第一段");
        down();step(500);text("二");assertEquals("第一段二",shown());up();step(900);
        assertEquals("第一段二",shown());assertEquals(Arrays.asList("第一段","二"),p.insertions);
        step(92000);assertEquals("第一段二",shown());assertFalse(p.desktopKeys.ready());
    }
    @Test public void reviewFailureLeavesPage(){
        reviewPage();speak("先留着");p.refusePut=true;confirmPage();step(1400);
        assertEquals("先留着",shown());assertEquals("先留着",p.speech.pending);assertEquals(1,puts());
        p.refusePut=false;confirmPage();assertEquals(2,puts());assertEquals("先留着",shown());assertTrue(p.speech.pending.isEmpty());
    }

    @Test public void defaultDuplexSameBuffer(){
        cursor("");p.combine=true;p.refreshBar();assertFalse(p.speech.review());
        assertEquals("同步上屏",p.radio.transcript.mode.getText().toString());
        speak("第一段");p.selectMode(1);focus();step(210);speak("第二段");
        assertEquals(Arrays.asList("第一段","第二段"),p.insertions);
        assertEquals("第一段第二段",shown());assertEquals("第一段第二段",p.trail.current);
        assertEquals(6,p.desktopKeys.available());assertFalse(p.log.contains("enter"));
        glide(0,p.dp(150),20);glide(2,p.dp(89),20);assertEquals("第一",shown());assertEquals(-1,p.erasedCount);
        glide(1,p.dp(89),20);step(160);assertEquals(4,p.erasedCount);assertEquals(2,p.deskN);
        assertEquals("第一",shown());right();assertEquals("第一段第二段",shown());assertEquals(6,p.deskN);
        p.selectMode(0);focus();step(190);speak("末尾");assertEquals(8,p.deskN);assertEquals("第一段第二段末尾",shown());
        confirmPage();assertEquals(3,puts());assertEquals(1,Collections.frequency(p.log,"enter"));assertEquals("",shown());
    }
    @Test public void expiredReceiptCannotEraseNeighbour(){
        cursor("");speak("我的字");step(91000);assertEquals("我的字",shown());
        p.atCaret="别的输入框";glide(0,100,31);glide(1,100,31);step(200);assertFalse(p.log.contains("erase"));
        p.atCaret="保留我的字";vertical(-64);step(450);
        assertEquals(3,p.erasedCount);assertEquals(2,p.deskN);assertEquals("",shown());
        right();assertEquals("我的字",shown());assertEquals(5,p.deskN);
    }
    @Test public void confirmedBufferSurvivesLockButNotCommand(){
        cursor("");speak("我的字");c.pause().stop();step(300);assertEquals("",shown());
        c.restart().start().resume();step(550);focus();assertEquals("我的字",shown());
        assertEquals(1,puts());assertFalse(p.desktopKeys.ready());assertFalse(p.log.contains("enter"));
    }
    void slideBody(int type,int x,int y){
        MotionEvent e=MotionEvent.obtain(0,SystemClock.uptimeMillis(),type,p.dp(x),p.dp(y),0);
        try{p.radio.transcript.view.dispatchTouchEvent(e);}finally{e.recycle();}
    }
    @Test public void bodySwipesAreHorizontalAndCancelable(){
        cursor("");speak("这是一段话");slideBody(0,150,18);slideBody(2,120,21);
        assertEquals("这是一",shown());slideBody(3,120,21);step(280);assertEquals("这是一段话",shown());
        assertFalse(p.log.contains("erase"));slideBody(0,150,16);slideBody(2,148,75);slideBody(1,148,80);step(220);
        assertFalse(p.log.contains("erase"));slideBody(0,150,20);slideBody(2,120,20);slideBody(1,120,20);step(260);
        assertEquals("这是一",shown());slideBody(0,70,20);slideBody(2,150,20);slideBody(1,150,20);step(250);
        assertEquals("这是一段话",shown());
    }

    @Test public void rejectedEraseRollsBackPhoneImmediately(){
        cursor("");speak("完整句子");p.refuseErase=true;
        glide(0,p.dp(135),20);glide(2,p.dp(108),20);glide(1,p.dp(108),20);
        assertEquals("完整",shown());step(260);assertEquals("完整句子",shown());
        assertEquals(1,Collections.frequency(p.log,"erase"));assertFalse(p.desktopKeys.ready());assertEquals(1,puts());
    }
    @Test public void cancelFollowingVoiceRetainsVerifiedEdits(){
        cursor("");speak("原有的字");p.selectMode(1);focus();step(250);
        p.radio.dial.performClick();step(510);text("不需要");p.wave.cancelTap();step(450);
        assertEquals("原有的字",shown());assertEquals(1,puts());assertTrue(p.desktopKeys.ready());
    }
    @Test public void sendTimeoutCannotResendContent(){
        cursor("");speak("只输一次");step(92000);confirmPage();
        assertEquals("只输一次",shown());assertEquals(1,puts());assertFalse(p.log.contains("enter"));
    }

    JSONObject observation(String body,int a,int b,boolean theirs) throws Exception{
        String stamp=String.format(Locale.ROOT,"%032x",++p.nonce);
        p.deskN=EditPreview.boundaries(body.substring(0,a)).length-1;
        return new JSONObject().put("code","field").put("stamp",stamp).put("kind","full")
            .put("body",body).put("start",a).put("end",b).put("target","note").put("external",theirs)
            .put("remaining",p.deskN).put("receipt",a==b&&a>0?stamp:"");
    }
    void observe(String text,int point)throws Exception{
        cursor("");p.live.mirror=true;p.observed=observation(text,point,point,true);
        p.field.apply(p.observed);
    }
    @Test public void activeFieldFollowLiveAndClear()throws Exception{
        cursor("");p.live.mirror=true;
        p.observed=observation("已有原文",4,4,true);p.field.start();step(180);
        assertEquals("已有原文",shown());assertTrue(p.desktopKeys.ready());
        p.observed=observation("电脑已改",2,2,true);step(440);
        assertEquals("电脑已改",shown());assertEquals(2,p.radio.transcript.caret);
        p.observed=observation("",0,0,true);step(450);
        assertEquals("",shown());assertFalse(p.desktopKeys.ready());assertEquals("",p.trail.current);
        assertEquals(0,p.draft.length());assertEquals(0,p.recent.size());assertEquals(0,puts());
        assertFalse(p.log.contains("erase"));assertFalse(p.log.contains("enter"));
    }
    @Test public void caretInMiddlePreservesRemainder()throws Exception{
        observe("前三字后三字",3);assertEquals("前三字后三字",shown());
        glide(0,p.dp(135),20);glide(2,p.dp(108),20);assertEquals("前后三字",shown());
        glide(1,p.dp(108),20);step(75);
        assertEquals("前后三字",shown());assertEquals(2,p.erasedCount);
        right();assertEquals("前三字后三字",shown());assertFalse(p.log.contains("enter"));
    }
    @Test public void noExternalHistoryOnSpeech()throws Exception{
        observe("甲乙",1);p.field.invalidate();down();step(220);text("新字");assertEquals("甲新字乙",shown());
        up();step(530);
        assertEquals(Arrays.asList("新字"),p.insertions);
        assertEquals(1,p.recent.size());assertEquals("新字",p.recent.all.get(0).text);
        assertFalse(p.log.contains("enter"));
    }
    @Test public void selectionKeepsOriginalAndBlocksErase()throws Exception{
        cursor("");p.live.mirror=true;p.field.apply(observation("一二三四",1,3,true));
        assertEquals("一二三四",shown());assertFalse(p.desktopKeys.ready());
        glide(0,130,10);glide(1,130,10);step(125);
        assertFalse(p.log.contains("erase"));assertFalse(p.log.contains("preview"));
    }
    @Test public void fieldLockSuspendsAndDropsBothSides()throws Exception{
        observe("电脑原有",2);p.field.start();step(185);
        c.pause().stop();step(120);int prior=Collections.frequency(p.log,"follow");
        assertEquals("",shown());assertEquals("",p.field.tail);assertEquals("",p.speech.mirror);
        step(4000);assertEquals(prior,Collections.frequency(p.log,"follow"));
        p.observed=observation("重新读取",4,4,true);c.restart().start().resume();step(740);focus();
        assertEquals("重新读取",shown());assertFalse(p.log.contains("put"));
    }
    @Test public void staleReplyNeverOverridesGesture()throws Exception{
        observe("甲乙丙丁",4);
        p.observed=observation("其他内容",4,4,true);p.field.poll();
        glide(0,p.dp(135),20);glide(2,p.dp(108),20);step(80);
        assertEquals("甲乙",shown());glide(3,p.dp(108),20);step(300);
        assertEquals("其他内容",shown());assertFalse(p.log.contains("erase"));
    }
    @Test public void rejectedSnapshotClearsAndDoesNotClearDraft()throws Exception{
        observe("来自电脑",2);p.speech.set("我的草稿");
        p.field.apply(new JSONObject().put("code","off"));
        assertEquals("我的草稿",shown());assertEquals("",p.speech.mirror);assertEquals("",p.field.tail);
        assertFalse(p.desktopKeys.ready());assertTrue(p.trail.current.isEmpty());
    }
    @Test public void emptyScreenPreservesScopedRestore()throws Exception{
        observe("本段",2);vertical(-61);assertEquals("",shown());assertTrue(p.desktopKeys.canRestore());
        JSONObject empty=observation("",0,0,true).put("receipt",p.desktopKeys.proof).put("restorable",2);
        p.field.apply(empty);assertTrue(p.desktopKeys.canRestore());right();assertEquals("本段",shown());
    }
    @Test public void displayNearAndDisableFollow()throws Exception{
        observe("前文",2);
        p.field.apply(observation("前文",2,2,true).put("kind","near"));assertTrue(p.field.near);
        assertTrue(p.radio.transcript.status.getText().toString().contains("光标"));
        p.pref.edit().putBoolean("fieldSync",false).apply();p.field.stop();p.field.start();step(500);
        assertFalse(p.log.contains("follow"));assertEquals("",shown());
    }
    @Test public void signalFollowsRecordingAndWork(){
        cursor("");down();step(230);assertEquals(SpeechSignal.LISTEN,p.radio.transcript.signal.state);
        text("测试");up();step(150);assertEquals(SpeechSignal.WAIT,p.radio.transcript.signal.state);
        step(800);assertEquals(SpeechSignal.OK,p.radio.transcript.signal.state);
        assertEquals("测试",shown());
    }

    @Test public void anchoredSuffixDoesNotEraseEarlierUnverifiedWords()throws Exception{
        cursor("");p.live.mirror=true;
        JSONObject r=observation("前文只删两字",6,6,true).put("remaining",2);p.deskN=2;
        p.field.apply(r);assertEquals(2,p.desktopKeys.available());assertTrue(p.desktopKeys.earlier);
        assertEquals("前文只删两字",shown());vertical(-60);assertEquals("前文只删",shown());
        assertEquals(0,p.deskN);assertFalse(p.log.contains("put"));
    }
    @Test public void desktopEditDuringDictationOnlyReplacesPrefix()throws Exception{
        observe("旧内容",3);down();step(440);text("正在说");
        p.field.apply(observation("换了",2,2,true));assertEquals("换了正在说",shown());
        assertEquals("正在说",p.draft.getText().toString());up();step(680);
        assertEquals(Arrays.asList("正在说"),p.insertions);
    }
    @Test public void missingPcCapabilityNeverPolls(){
        cursor("");p.field.start();step(1100);assertFalse(p.log.contains("follow"));
    }

    void measureRadio(int width,int height){
        p.radio.measure(View.MeasureSpec.makeMeasureSpec(width,View.MeasureSpec.EXACTLY),View.MeasureSpec.makeMeasureSpec(height,View.MeasureSpec.EXACTLY));
        p.radio.layout(0,0,width,height);
    }
    int dialY(){return p.radio.well.getTop()+p.radio.dial.getTop()+p.radio.dial.getHeight()/2;}
    @Test @Config(qualifiers="zh-rCN-w412dp-h914dp-490dpi")
    public void vivoReadingAndAnchor(){
        assertEquals(490,p.getResources().getDisplayMetrics().densityDpi);
        cursor("");p.scene("gpt");p.panel.mounted=true;
        try{
            measureRadio(1260,2361);
            RadioPanel r=p.radio;
            int first=dialY(),normal=r.transcript.getHeight();
            System.out.println("vivo 1260x2361 anchor="+first+" key="+r.dial.getWidth()+"x"+r.dial.getHeight()+" card="+normal+" text="+r.transcript.view.getHeight());
            assertEquals(1869,first,2);assertEquals(1150,r.dial.getWidth());
            assertTrue(r.dial.getHeight()>=610&&r.dial.getHeight()<=640);assertTrue(normal>=815);
            assertSame(r.well,r.context.getParent());assertEquals(View.VISIBLE,r.context.getVisibility());
            assertTrue(r.context.getTop()>=r.dial.getBottom()+p.dp(6));
            assertTrue(r.transcript.expand.performClick());measureRadio(1260,2361);measureRadio(1260,2361);
            assertEquals(first,dialY());assertTrue(r.transcript.getHeight()>=normal+p.dp(98));
            System.out.println("vivo expanded card="+r.transcript.getHeight()+" text="+r.transcript.view.getHeight()+" anchor="+dialY());
            assertEquals(View.GONE,r.head.getVisibility());assertEquals(View.GONE,r.modes.getVisibility());
            assertEquals(View.VISIBLE,r.route.getVisibility());assertEquals(View.VISIBLE,r.keys.getVisibility());
            r.transcript.expand.performClick();measureRadio(1260,2361);assertEquals(first,dialY());assertEquals(normal,r.transcript.getHeight());
            assertEquals(View.VISIBLE,r.modes.getVisibility());
            p.panel.mounted=false;measureRadio(1260,1623);
            assertSame(r.reading,r.context.getParent());assertEquals(1195,dialY(),5);
            System.out.println("vivo keyboard card="+r.transcript.getHeight()+" key="+r.dial.getHeight()+" anchor="+dialY());
            assertTrue(r.transcript.getHeight()>370);assertTrue(r.dial.getHeight()>=p.dp(104));
        }finally{p.panel.mounted=false;}
    }
    @Test public void readMoreWithoutMovingOrSending(){
        cursor("");speak("第一段");int pos=dialY();
        RadioPanel r=p.radio;int w=r.getWidth(),h=r.getHeight();
        measureRadio(w,h);pos=dialY();int normal=r.transcript.getHeight();
        r.transcript.expand.performClick();measureRadio(w,h);assertEquals(pos,dialY());
        assertEquals("第一段",shown());assertEquals(1,puts());assertTrue(r.transcript.getHeight()>normal);
        down();step(480);r.transcript.expand.performClick();assertTrue(r.expanded);
        text("继续");up();step(800);assertEquals("第一段继续",shown());assertEquals(2,puts());
        assertFalse(p.log.contains("enter"));assertFalse(p.log.contains("erase"));
        r.transcript.expand.performClick();measureRadio(w,h);assertEquals(pos,dialY());
    }
    @Test public void smallAndLandscapePreview(){
        for(int h:new int[]{316,440,516,720,850,1180,1460,1828}){
            measureRadio(824,h);int pos=dialY();
            int normal=p.radio.transcript.getHeight();
            assertTrue("positive preview "+h,normal>0);assertTrue("usable target "+h,p.radio.dial.getHeight()>0);
            p.radio.transcript.expand.performClick();measureRadio(824,h);assertEquals(pos,dialY());
            assertTrue(p.radio.transcript.getHeight()>normal);p.radio.transcript.expand.performClick();measureRadio(824,h);
            assertEquals(pos,dialY());assertEquals(normal,p.radio.transcript.getHeight());
        }
    }
}

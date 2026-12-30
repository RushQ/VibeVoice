// SPDX-License-Identifier: GPL-3.0-only
using System.Text;
using System.Text.Json;
using System.IO;
using RemoteBuddy.App.Services;
namespace RemoteBuddy.Phone;
internal static class SelfTest {
    sealed class Parts(string[] lines):MemoryStream(){
        int index;
        public override ValueTask<int> ReadAsync(Memory<byte> b,CancellationToken ct=default){
            if(index==lines.Length)return ValueTask.FromResult(0);
            var data=Encoding.UTF8.GetBytes(lines[index++]);
            data.CopyTo(b);return ValueTask.FromResult(data.Length);
        }
    }
    sealed class Mock : IEntry{
        public readonly List<string> Seen=[];
        public Task<string> Apply(string command,string value){
            Seen.Add(command+"|"+value);
            return Task.FromResult(command=="arm"?"ready":command=="both"?"held":"put");
        }
    }
    sealed class MemoryField(string text):IEditMark {
        internal string Value=text;
        internal bool Focus=true;
        internal int Enters,Deletes;
        public bool SameField(IEditMark next)=>ReferenceEquals(this,next);
        public bool Matches(string v)=>Focus&&Value.EndsWith(v,StringComparison.Ordinal);
        public string Apply(string v,string? suffix,Func<bool> active){
            if(!active()||!Matches(v))return "moved";
            if(suffix==null){Enters++;return "entered";}
            Value=Value[..^suffix.Length];Deletes++;return "erased";
        }
        public string Restore(string value,string removed,Func<bool> active){
            if(!active()||!Matches(value))return "moved";
            Value+=removed;return "restored";
        }
        public IEditMark? Reopen(string text)=>Matches(text)?this:null;
    }
    public static async Task Run(){
        var a=new List<string>();
        try{
            void Check(bool ok,string name){if(!ok)throw new Exception(name);a.Add("PASS "+name);}
            var sample="测试，DEMO1 V1.00，3.8 mm 👍";
            Check(Editor.Clean(sample)==sample,"CJK");
            Check(Editor.Clean("一\r\n二\t三")=="一 二 三","plain paragraphs");
            Check(Editor.Clean("\x1b").Length==0&&Editor.Clean("\b").Length==0&&Editor.Clean("\0").Length==0,"no controls");
            Check(Editor.Clean(new string('a',4096)).Length==4096&&Editor.Clean(new string('b',4097)).Length==0,"limits");
            var keys=Editor.Encode(sample);
            Check(keys.Length==2*sample.Length&&keys.All(k=>k.Type==1&&k.Flags is 4 or 6),"unicode-only");
            Check(new string(keys.Where(k=>k.Flags==4).Select(k=>(char)k.Scan).ToArray())==sample,"utf16 round trip");
            Check(System.Runtime.InteropServices.Marshal.SizeOf<Editor.Key>()==40&&Environment.Is64BitProcess,"x64");
            Check(Editor.CommandSurface("cmd.exe","")&&Editor.CommandSurface("pwsh.exe","")&&Editor.CommandSurface("WindowsTerminal.exe",""),"no automatic console");
            Check(Editor.Kind("AnyNewEditor.exe")=="other"&&Editor.Kind("AcmeApp.exe")=="other","new applications default to text only");
            Check(Editor.Classify(50004,false,false,false,false,false,false)==Editor.Input.Write,"any application edit");
            Check(Editor.Classify(50030,false,false,false,true,false,false)==Editor.Input.Write,"writable document");
            Check(Editor.Classify(50003,false,false,false,true,false,false)==Editor.Input.Write,"editable combo");
            Check(Editor.Classify(50025,false,false,true,false,false,false)==Editor.Input.Write,"custom text caret");
            Check(Editor.Classify(50025,false,false,false,false,true,false)==Editor.Input.Write,"web text role");
            Check(Editor.Classify(50030,false,false,false,false,false,false)==Editor.Input.Confirm,"unknown document needs confirmation");
            Check(Editor.Classify(50029,false,false,false,false,false,false)==Editor.Input.Confirm,"nonediting cell needs confirmation");
            Check(Editor.Classify(50004,true,false,true,true,true,false)==Editor.Input.Block,"password");
            Check(Editor.Classify(50004,false,true,true,true,true,false)==Editor.Input.Block,"read only");
            Check(Editor.Classify(50000,false,false,false,false,false,false)==Editor.Input.Block,"button");
            Check(Editor.Classify(50004,false,false,true,true,true,true)==Editor.Input.Confirm,"console cannot auto fill");
            Check(Editor.ImMode("other","12")==0&&Editor.ImMode("manual","21")==0,"no general send");
            Check(!ChatSendButton.IsSend("停止")&&ChatSendButton.IsSend("发送"),"real Buddy send");
            Check(Session.ValidPin("123456")&&!Session.ValidPin("123")&&!Session.ValidPin("12345A"),"approval format");
            Check(Session.Fingerprint("A","abc")!=Session.Fingerprint("B","abc"),"per-device binding");
            var m=new Mock();string trusted="";int prompts=0;
            var s=new Session{Approve=(mac,pin,id)=>{prompts++;if(pin!="123456")return Task.FromResult(false);trusted=id;return Task.FromResult(true);},Trusted=id=>id==trusted,CreateEntry=_=>m};
            var key=Guid.NewGuid().ToString();
            string H(string p)=>JsonSerializer.Serialize(new{op="hello",key,pin=p})+"\n";
            string Q(string x,string val="")=>JsonSerializer.Serialize(new{op=x,text=val})+"\n";
            async Task<string> Test(string mac,params string[] frames){
                using var src=new Parts(frames);using var dst=new MemoryStream();await s.Run(src,dst,mac);
                return Encoding.UTF8.GetString(dst.ToArray());
            }
            Check((await Test("A",Q("put",sample)))==""&&m.Seen.Count==0,"no anonymous input");
            Check((await Test("A",H(""),Q("put",sample))).Contains("unpaired")&&m.Seen.Count==0,"no silent pairing");
            Check((await Test("A",H("654321"),Q("put",sample)))==""&&m.Seen.Count==0,"reject pairing");
            var h=H("123456");
            string r=await Test("A",h[..10],h[10..],Q("ping"),Q("arm"), Q("put",sample));
            Check(r.Contains("ready")&&r.Contains("put")&&m.Seen.SequenceEqual(["arm|","put|"+sample]),"fragmented handshake & text");
            Check(r.Contains("\"app\":\"3.6\"")&&r.Contains("\"version\":3"),"desktop release and protocol");
            Check(!r.Contains("DEMO1")&&!r.Contains(key),"no payload reflected");
            Check((await Test("B",H(""),Q("send"))).Contains("unpaired")&&m.Seen.Count==2,"wrong phone");
            Check((await Test("A",H(""),Q("arm"),Q("both","2"))).Contains("held")&&prompts==2,"reconnect");
            Check((await Test("A",H(""),Q("cmd","no"))).Split('\n').Length==2&&m.Seen.Count==4,"unsupported request");
            Check((await Test("A",H(""),Q("put","\r"))).Contains("blocked")&&m.Seen.Count==4,"reject CR");
            var e=new Entry(()=>true);
            Check(await e.Apply("put","x")=="focus"&&await e.Apply("send","")=="blocked","no stale delivery");
            var frame=new Parts([new string('x',Session.MaxFrame)]);
            bool refused=false;
            try{await Session.Frame(frame,CancellationToken.None);}catch(InvalidDataException){refused=true;}
            Check(refused,"oversize frame");
            Check((await Test("A",H(""),"malformed\n")).Contains("ok")&&m.Seen.Count==4,"malformed packet");
            Check(Editor.ImMode("wx","12")==1&&Editor.ImMode("fs","12")==2&&Editor.ImMode("gpt","12")==0,"per-chat shortcuts");
            Check(Editor.ImMode("wx","1X")==0 && Editor.ImMode("fs","")==0,"reject unknown key modes");
            Check(!Editor.MessageField("search","输入消息","")&&!Editor.MessageField("passWord","","chatInput"),"reject search & secret");
            Check(!Editor.MessageField("","任意文字","")&&Editor.MessageField("","编辑消息",""),"strict chat recognition");
            Check(Editor.Kind("Weixin.exe")=="wx"&&Editor.Kind("Feishu.exe")=="fs"&&Editor.Kind("pwsh.exe")=="other","bound app classes");
            Check((await Test("A",H(""),Q("check"),Q("focus"),Q("copy","备忘"))).Contains("\"version\":3")&&m.Seen.Count==7,"mobile 1.1 actions");
            Check((await Test("A",H(""),Q("copy","\x1b"))).Contains("blocked")&&m.Seen.Count==7,"control chars blocked in copy");
            s.Available=()=>false;
            Check((await Test("A",H(""),Q("put",sample))).Contains("paused")&&m.Seen.Count==7&&prompts==2,"pause keeps binding");
            s.Available=()=>true;
            Check((await Test("A",H(""),Q("check"))).Contains("ok")&&m.Seen.Count==8&&prompts==2,"resume without re-pair");
            Check(await e.Apply("type","hi")=="focus","no manual typing without focused target");
            Check((await Test("A",H(""),Q("type","\x1b"))).Contains("blocked")&&m.Seen.Count==8,"manual still rejects controls");
            Check(ConnectionState.Describe(false,true,false,false,false,true).Contains("等待应用绑定"),"paired is not connected");
            Check(ConnectionState.Describe(false,true,false,false,true,true).Contains("重连"),"bound is not online");
            Check(ConnectionState.Describe(false,true,true,false,true,true)=="手机已连接","verified session online");
            Check(ConnectionState.Describe(true,true,true,false,true,true).Contains("暂停"),"paused overrides session");
            Check(ConnectionState.Describe(false,true,false,true,false,true).Contains("核对"),"visible confirmation");
            string talkKey=Guid.NewGuid().ToString(), standId="";
            int calls=0;string old=trusted;
            s.ApproveTalk=(mac,pin,id)=>{calls++;if(pin!="778899"||standId!="")return Task.FromResult(false);standId=id;return Task.FromResult(true);};
            s.TalkTrusted=id=>id==standId;
            string TH(string p,string client="talk")=>JsonSerializer.Serialize(new{op="hello",client,key=talkKey,pin=p})+"\n";
            Check((await Test("A",TH(""))).Contains("unpaired")&&calls==0,"test profile cannot silently bind");
            Check((await Test("A",TH("000000")))==""&&trusted==old&&standId.Length==0,"reject new profile");
            Check((await Test("A",TH("778899"))).Contains("ok")&&calls==2&&old==trusted&&standId!=trusted,"separate approval");
            Check((await Test("A",TH("","main"))).Contains("unpaired")&&calls==2,"profile isolation");
            Check(await Test("A",TH("","unknown"))=="","reject unknown clients");
            Check((await Test("B",TH(""))).Contains("unpaired"),"test device isolation");
            Check((await Test("A",H(""))).Contains("ok")&&prompts==2,"legacy binding retained");
            int before=m.Seen.Count;
            var park=await Test("A",TH(""),Q("park"),Q("ping"),Q("put",sample),Q("send"),Q("wake"),Q("arm"),Q("put",sample));
            Check(park.Split("blocked").Length==3&&m.Seen.Count==before+2,"no delivery while locked");
            Check(park.Contains("ready")&&park.Contains("put")&&calls==2,"wake and arm without second approval");
            Check((await Test("A",TH(""),Q("park","payload"))).Split('\n').Length==2,"no payload in lock request");
            standId="";
            Check((await Test("A",TH(""))).Contains("unpaired")&&(await Test("A",H(""))).Contains("ok"),"revoke only test app");
            int reads=0;
            Check(Editor.WaitUntil(()=>true,()=>++reads==1?throw new System.Runtime.InteropServices.COMException("fixture",unchecked((int)0x80131505)):true)&&reads==2,"retry stalled browser read without repeating input");
            int polls=0;
            Check(Editor.WaitUntil(()=>true,()=>++polls==3)&&polls==3,"asynchronous Chromium selection");
            polls=0;
            Check(!Editor.WaitUntil(()=>polls<2,()=>++polls==3)&&polls==2,"selection wait stops at focus change");
            polls=0;
            Check(!Editor.WaitUntil(()=>polls==0,()=>++polls==1)&&polls==1,"selection wait checks again before dispatch");
            long stamp=200;bool allowed=true;
            var keys2=new Shortcut(()=>allowed,()=>stamp);
            var field=new MemoryField("prefix");
            const string chunk="中文👨‍👩‍👧‍👦👍🏾e\u0301";
            field.Value+=chunk;keys2.Set(field,chunk,"");
            Check(keys2.Count==5&&keys2.Id.Length==32,"receipt counts Unicode clusters");
            Check(Shortcut.Cut(chunk,1)=="e\u0301"&&Shortcut.Cut(chunk,3)=="👨‍👩‍👧‍👦👍🏾e\u0301","never split emoji or combining characters");
            var oldId=keys2.Id;
            Check(keys2.Execute(Guid.NewGuid().ToString("N"),false,0)=="expired"&&field.Deletes==0,"wrong receipt");
            Check(keys2.Execute(oldId,false,10)=="blocked"&&keys2.Execute(oldId,false,-1)=="blocked"&&field.Deletes==0,"no over-delete");
            Check(keys2.Execute(oldId,false,3)=="erased"&&keys2.Count==2&&field.Value=="prefix中文","partial trim keeps prior text");
            Check(keys2.Execute(oldId,true,0)=="expired"&&field.Enters==0,"no replay across commands");
            string append=keys2.BeforeInsert();field.Value+="好";keys2.Set(field,"好",append);
            Check(keys2.Count==3,"consecutive dictated spans");
            Check(keys2.Restorable==0&&keys2.Execute(keys2.Id,false,0,true)=="blocked","new insertion retires prior undo");
            Check(keys2.Execute(keys2.Id,false,0)=="erased"&&field.Value=="prefix"&&keys2.Id.Length==32&&keys2.Count==0&&keys2.Restorable==3&&field.Deletes==2,"clear only verified session suffix");
            oldId=keys2.Id;
            Check(keys2.Execute(oldId,true,0)=="blocked"&&keys2.Execute(oldId,false,0)=="blocked"&&field.Enters==0,"empty span permits only restore");
            Check(keys2.Execute(oldId,false,0,true)=="restored"&&field.Value=="prefix中文好"&&keys2.Count==3&&keys2.Restorable==0,"restore full span into original field");
            Check(keys2.Execute(oldId,false,0,true)=="expired"&&field.Value=="prefix中文好","restore single use");
            Check(keys2.Execute(keys2.Id,false,0)=="erased"&&field.Value=="prefix","restored text remains editable");
            var sequence=new MemoryField("old "+chunk);var history=new Shortcut(()=>allowed,()=>stamp);
            history.Set(sequence,chunk,"");
            Check(history.Execute(history.Id,false,1)=="erased"&&sequence.Value=="old 中文👨‍👩‍👧‍👦👍🏾"&&history.Restorable==1,"single tap erases one grapheme");
            Check(history.Execute(history.Id,false,2)=="erased"&&sequence.Value=="old 中文"&&history.Restorable==2,"swipe removes selected graphemes");
            Check(history.Execute(history.Id,false,0)=="erased"&&sequence.Value=="old "&&history.Restorable==2,"swipe up respects existing text");
            Check(history.Execute(history.Id,false,0,true)=="restored"&&sequence.Value=="old 中文"&&history.Restorable==2,"undo clear step");
            Check(history.Execute(history.Id,false,0,true)=="restored"&&sequence.Value=="old 中文👨‍👩‍👧‍👦👍🏾"&&history.Restorable==1,"undo swipe step");
            Check(history.Execute(history.Id,false,0,true)=="restored"&&sequence.Value=="old "+chunk&&history.Count==5&&history.Restorable==0,"undo single step");
            history.Execute(history.Id,false,1);sequence.Focus=false;
            Check(history.Execute(history.Id,false,0,true)=="moved"&&history.Restorable==0,"restore rejects changed focus");
            sequence.Focus=true;history.Set(sequence,"👍🏾","");history.Execute(history.Id,false,0);stamp+=Shortcut.Lifetime;
            Check(history.Execute(history.Id,false,0,true)=="expired"&&history.Restorable==0,"restore expires");
            Check(Editor.SameCharacters("x\u00a0 y","x  y")&&!Editor.SameCharacters("x  y","x y")&&!Editor.SameCharacters("x\ty","x y")&&!Editor.SameCharacters("x y","x\u00a0y"),"editor NBSP only for inserted normal space");
            field.Value+="X";keys2.Set(field,"X","");field.Value+="K";
            Check(keys2.Execute(keys2.Id,false,0)=="moved"&&field.Value=="prefixXK","typing after dictation blocks delete");
            keys2.Set(field,"K","");field.Focus=false;
            Check(keys2.Execute(keys2.Id,true,0)=="moved"&&field.Enters==0,"focus loss blocks enter");
            field.Focus=true;keys2.Set(field,"K","");oldId=keys2.Id;
            Check(keys2.Execute(oldId,true,0)=="entered"&&keys2.Execute(oldId,true,0)=="expired"&&field.Enters==1,"one enter per deliberate action");
            keys2.Set(field,"K","");stamp+=Shortcut.Lifetime;
            Check(keys2.Execute(keys2.Id,true,0)=="expired"&&field.Enters==1,"receipt time limit");
            keys2.Set(field,"K","");allowed=false;
            Check(keys2.Execute(keys2.Id,false,0)=="expired"&&field.Value=="prefixXK","suspend blocks all edits");
            allowed=true;keys2.Set(field,"K","");append=keys2.BeforeInsert();var other=new MemoryField("Kx");
            keys2.Set(other,"x",append);Check(keys2.Count==1&&keys2.Execute(keys2.Id,false,0)=="erased"&&other.Value=="K","no crossing controls");
            bool ValidKey(object pkt){using var j=JsonDocument.Parse(JsonSerializer.Serialize(pkt));return Session.ReadKey(j.RootElement,out _,out _);}
            string receipt=Guid.NewGuid().ToString("N");
            Check(ValidKey(new{op="restore",receipt})&&!ValidKey(new{op="restore",receipt,count=0})&&!ValidKey(new{op="restore",receipt,text="x"}),"restore carries only scoped receipt");
            Check(ValidKey(new{op="enter",receipt})&&ValidKey(new{op="erase",receipt,count=0}),"typed shortcut requests");
            Check(!ValidKey(new{op="erase",receipt,count=4097})&&!ValidKey(new{op="erase",receipt,count=-1})&&!ValidKey(new{op="erase",receipt}),"bounded counts only");
            Check(!ValidKey(new{op="enter",receipt,count=1})&&!ValidKey(new{op="enter",receipt,text="x"})&&!ValidKey(new{op="erase",receipt,count=1,modes="11"}),"no shortcut payload");
            Check((await Test("A",H(""),Q("enter"),Q("erase"))).Split("blocked").Length==3,"old clients cannot request keyboard actions");
            s.CreateEntry=active=>new Entry(active);standId=Session.Fingerprint("A",talkKey);
            string next=JsonSerializer.Serialize(new{op="hello",client="talk",app="3.7",feature="edit1",key=talkKey})+"\n";
            string ret=JsonSerializer.Serialize(new{op="enter",receipt})+"\n";
            var exchange=await Test("A",next,ret,Q("park"),ret,Q("wake"),ret);
            Check(exchange.Contains("\"shortcuts\":1")&&exchange.Contains("\"app\":\"3.7\"")&&exchange.Split("expired").Length==3&&exchange.Contains("blocked"),"key negotiation and sleep barrier");
            Check(!exchange.Contains(receipt)&&!exchange.Contains(talkKey),"no client tokens echoed");
            var v38=JsonSerializer.Serialize(new{op="hello",client="talk",app="3.7",feature="edit1",build="3.7.2",suite="38",profile="1210",key=talkKey})+"\n";
            var ack=await Test("A",v38,Q("ping"),Q("park"),Q("ping"),Q("wake"),Q("ping"));
            Check(ack.Contains("\"suite\":38")&&ack.Contains("\"profile\":\"1210\""),"authenticated profile available on resume");
            Check(Session.Profile("2111")=="2111"&&Session.Profile("0099")=="0000"&&Session.Profile("00000000")=="0000","sync allows only bounded preferences");
            Check(Editor.SameCharacters("甲\r\n乙\r","甲\n乙\n")&&!Editor.SameCharacters("甲乙","甲\n乙"),"UIA line endings");
            var soft=Editor.SoftBreakKeys();
            Check(soft.Length==4&&soft[0].Virtual==16&&soft[1].Virtual==13&&soft[2].Virtual==13&&soft[3].Virtual==16&&soft[0].Flags==0&&soft[3].Flags==2,"one shift return chord");
            Check(Shortcut.Cut("甲\n乙\n",1)=="\n","break as one edit");
            Check((await Test("A",v38,"{\"op\":\"preview\"}\n")).Contains("blocked"),"no preview for earlier client");
            Check(VoiceStartup.Ticket(Guid.NewGuid().ToString("N"))&&!VoiceStartup.Ticket("")&&!VoiceStartup.Ticket(new string('x',32)),"startup requires per-session nonce");
            Check((await Test("A",v38,"{\"op\":\"resumeKey\"}\n")).Contains("blocked"),"no old-client startup");
            Check(Editor.FormatInsert("示例",true)=="示例\u2028"&&Editor.FormatInsert("示例",false)=="示例","optional break in text");
            Check(Editor.Encode(Editor.FormatInsert("a",true)).All(k=>k.Virtual==0&&k.Scan!=13&&k.Scan!=10),"line separator never presses enter");
            Check(Editor.FormatInsert("\r\n",true)==""&&Editor.FormatInsert("a\nb",false)=="a b","control filtering preserved");
            Check(Editor.PrivateField("One-Time Code")&&Editor.PrivateField("验证码")&&Editor.PrivateField("login_password")&&!Editor.PrivateField("message"),"sensitive field rejection");
            Check(FieldView.Make("甲乙丙",1,1,false)?.Prefix=="甲","mirror middle caret");
            Check(FieldView.Make("甲乙丙",1,2,false)?.Editable==false,"selection blocks remote delete");
            Check(FieldView.Make("",0,0,false)?.Body=="","cleared document");
            Check(FieldView.Make(new string('x',4097),0,0,false)==null,"large body excluded");
            Check(FieldView.Make("a🙂",2,2,false)==null&&FieldView.Make("x\\y",0,7,false)==null,"reject split and invalid offsets");
            Check(FieldView.Make("片段",2,2,true)?.Kind=="near","document excerpt");
            Check(!FieldView.Make("保密内容",4,4,false)!.ToString().Contains("保密内容"),"no payload in report");
            string latest=JsonSerializer.Serialize(new{op="hello",client="talk",app="3.7",feature="edit1",suite="38",edit="cursor1",mirror="field1",key=talkKey})+"\n";
            var parkedMirror=await Test("A",latest,Q("park"),Q("follow"));
            Check(parkedMirror.Contains("\"mirror\":1")&&parkedMirror.Contains("blocked"),"field sync refused in standby");
            var oldMirror=await Test("A",v38,Q("follow"));
            Check(!oldMirror.Contains("\"mirror\":1")&&oldMirror.Contains("blocked"),"legacy clients cannot read active input");
            var invalidMirror=await Test("A",latest,JsonSerializer.Serialize(new{op="follow",since="wrong"})+"\n");
            Check(invalidMirror.Contains("blocked")&&!invalidMirror.Contains("\"body\""),"reject malformed field updates");
            a.Add("PASS ALL "+a.Count);
        }catch(Exception ex){a.Add("FAIL "+ex);}
        File.WriteAllLines("phone-test.txt",a);
    }
}

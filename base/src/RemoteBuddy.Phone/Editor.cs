// SPDX-License-Identifier: GPL-3.0-only
using System.Diagnostics;
using System.Runtime.InteropServices;
using System.IO;
using RemoteBuddy.Core.Integrations;
using RemoteBuddy.App.Services;
namespace RemoteBuddy.Phone;

internal sealed partial class Editor
{
    [DllImport("user32.dll")] static extern short GetAsyncKeyState(int key);
    [DllImport("user32.dll")] static extern nint GetForegroundWindow();
    [DllImport("user32.dll",SetLastError=true)] static extern uint SendInput(uint count, [In] Key[] keys,int size);
    // x64 INPUT contains a 32-byte union after the type and padding.
    [StructLayout(LayoutKind.Explicit,Size=40)] internal struct Key{
        [FieldOffset(0)] public uint Type;
        [FieldOffset(8)] public ushort Virtual;
        [FieldOffset(10)] public ushort Scan;
        [FieldOffset(12)] public uint Flags;
    }
    internal static string Clean(string value){
        if(value.Length>4096||string.IsNullOrWhiteSpace(value)) return "";
        value=value.Replace("\r\n"," ").Replace('\r',' ').Replace('\n',' ').Replace('\t',' ').Replace('\u2028',' ').Replace('\u2029',' ');
        return value.Any(char.IsControl)?"":value;
    }
    internal static Key[] Encode(string txt){
        var keys=new Key[txt.Length*2];
        for(int i=0;i<txt.Length;i++){
            keys[2*i]=new Key{Type=1, Scan=txt[i], Flags=4};
            keys[2*i+1]=new Key{Type=1, Scan=txt[i], Flags=6};
        }
        return keys;
    }
    static bool Quiet()=>new[]{0x10,0x11,0x12,0x5b,0x5c,0x0d,0x01}.All(k=>GetAsyncKeyState(k)>=0);
    // The destination is the foreground control, independent of the executable.
    readonly IUIAutomation uia;
    readonly IUIAutomationElement item;
    readonly ForegroundApplication fg;
    readonly nint focusHandle;
    readonly long at=Stopwatch.GetTimestamp();
    internal bool Chat => Group=="gpt"&&ChatNavigation.IsChat(fg);
    internal static string Kind(string? name)=>name?.ToLowerInvariant() switch{
        "feishu.exe" or "lark.exe"=>"fs", "weixin.exe" or "wechat.exe"=>"wx",
        "chatgpt.exe"=>"gpt", "notepad.exe"=>"note","remotebuddy.phone.exe"=>"test",
        "winword.exe" or "wps.exe"=>"doc", "excel.exe" or "et.exe"=>"sheet",
        "chrome.exe" or "msedge.exe" or "firefox.exe"=>"web", _=>"other"
    };
    internal string Group{get;private set;}="other";
    internal bool Manual=>Group=="manual";
    internal bool MaySubmit(string modes)=>Chat||ImMode(Group,modes)>0;
    internal static int ImMode(string group,string modes){
        if(modes.Length!=2 || modes.Any(c=>c<'0'||c>'2'))return 0;
        return group switch{"wx"=>modes[0]-'0',"fs"=>modes[1]-'0',_=>0};
    }
    internal static bool MessageField(string id,string label,string cls){
        string meta=AppIntegrationCatalog.Normalize(id+" "+label+" "+cls);
        if(AppIntegrationCatalog.IsExcluded(meta)||meta.Contains("comment")||meta.Contains("评论"))return false;
        return new[]{"编辑消息","发送消息","输入消息","撰写消息","输入聊天","发送给","messageeditor","messageinput","messagetext","chatinput","chatfooter","chattextedit","editmessage","typemessage","sendamessage","sendto","messagetextarea"}.Any(t=>meta.Contains(t,StringComparison.Ordinal));
    }
    bool SubmitIm(Func<bool> active,string modes){
        int mode=ImMode(Group,modes);
        if(mode==0||!Valid()||!MessageField(item.CurrentAutomationId??"",item.CurrentName??"",item.CurrentClassName??""))return false;
        static Key K(ushort code,bool up)=>new Key{Type=1,Virtual=code,Flags=up?2u:0u};
        Key[] keys=mode==1?[K(13,false),K(13,true)]:[K(17,false),K(13,false),K(13,true),K(17,true)];
        if(!active()||!Valid()||!active())return false;
        return SendInput((uint)keys.Length,keys,Marshal.SizeOf<Key>())==keys.Length;
    }
    internal static string FormatInsert(string value,bool line){
        string clean=Clean(value);
        // Insert a Unicode line separator as text. No synthetic Enter or
        // Shift+Enter in a chat app, even when the app rebinds those keys.
        return line&&clean.Length is >0 and <4096?clean+"\u2028":clean;
    }
    internal static int IdleSeconds(){
        uint? then=InputTick();
        return then.HasValue?(int)Math.Min(86400u,unchecked((uint)Environment.TickCount-then.Value)/1000u):86400;
    }
    internal static string AppGroup(){
        try{
            if(ForegroundApplication.Capture() is not {} app)return "";
            return Kind(Path.GetFileName(app.ExecutablePath));
        }catch{return "";}
    }
    internal string Insert(string value,Func<bool> active,bool line=false){
        var text=FormatInsert(value,line);
        if(text.Length==0)return "focus";
        var keys=Encode(text);
        if(!active()||!Valid()||!active()||!SameFocus())return "focus";
        var n=SendInput((uint)keys.Length,keys,Marshal.SizeOf<Key>());
        return n==keys.Length?"put":n>0?"partial":"focus";
    }
    // One explicit phone tap only. Prefer the same composer's current primary
    // action. An ambiguous or failed Invoke must never be followed by Enter.
    internal string? SubmitComposer(Func<bool> safe){
        if(!Chat||!ModernActions)return null;
        long started=Stopwatch.GetTimestamp();
        bool Here()=>Stopwatch.GetElapsedTime(started).TotalMilliseconds<1500&&safe()&&
            ChatNavigation.CanUseWindow(fg,ForegroundApplication.Capture())&&Valid()&&SameFocus();
        try{
            string state="submitted";
            if(!Here())return "moved";
            string outcome=ChatSendButton.FindAndInvoke(fg,Here,label=>state=label.Trim() switch{
                "排队" or "排隊" or "加入队列" or "加入佇列" or "Queue"=>"queued",
                "引导" or "引導" or "Steer"=>"steered",_=>"submitted"
            });
            Program.Log("composer action="+outcome);
            if(outcome=="invoked")return state;
            if(outcome=="changed"||!Here())return "moved";
            // No button invoked. Retain the user's explicit single Enter.
            return null;
        }catch(Exception ex){Program.Log("composer exception="+ex.GetType().Name);return "uncertain";}
    }
    internal bool ModernActions;
    internal async Task<bool> Submit(Func<bool> active,string modes){
        if(!MaySubmit(modes))return false;
        if(!Chat)return SubmitIm(active,modes);
        if(!Chat||!Valid()||!active())return false;
        long started=Stopwatch.GetTimestamp();
        bool Safe()=>Stopwatch.GetElapsedTime(started).TotalMilliseconds<1000 && active() &&
            ChatNavigation.CanUseWindow(fg,ForegroundApplication.Capture()) && Valid() && active() && SameFocus();
        try{return await Task.Run(()=>ChatSendButton.FindAndInvoke(fg,Safe)=="invoked").WaitAsync(TimeSpan.FromMilliseconds(1300));}
        catch{return false;}
    }
}

internal interface IEntry {
    Task<string> Apply(string command,string value);
}
internal sealed partial class Entry(Func<bool> active):IEntry{
    Editor? armed,last,continuation;
    internal bool Modern,Line,RealLine,FromCaret,Earlier;
    internal string LineStatus="";
    internal string Pick(){
        FromCaret=true;Earlier=false;armed=last=continuation=null;Keys.Clear();Group="";
        try{
            if(!EnableKeys||!Modern||!active())return "";
            var field=Editor.Capture();
            if(field==null||field.Manual)return "";
            field.ModernActions=true;Group=field.Group;
            return field.InspectCaret(active,Keys,out Earlier);
        }catch{Keys.Clear();return "";}
    }
    internal string ExpectedGroup="";
    internal bool EnableKeys;
    internal readonly Shortcut Keys=new(active);
    internal bool ContinueVerified(string token){
        var editor=continuation;continuation=null;
        if(!Modern||!EnableKeys||!active()||armed!=null||editor==null||token.Length!=32||
            Keys.Id!=token||!editor.Valid()||Keys.BeforeInsert().Length==0)return false;
        armed=editor;return true;
    }
    internal string Key(string id,bool enter,int count,bool restore=false){
        if(!EnableKeys||!active()||FromCaret&&enter)return "blocked";
        armed=last=continuation=null;
        Program.Log("shortcut "+(enter?"enter":restore?"restore":"erase")+" target="+Group);
        if(!CurrentView(id)){Keys.Clear();DropView();return "moved";}
        DropView();
        return Keys.Execute(id,enter,count,restore);
    }
    internal string Modes="";
    internal string Group="";
    static readonly AppComposerFocus focus=new();
    static Task<bool> CopyToDesktop(string value,Func<bool> check){
        var result=new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        if(Editor.Clean(value).Length==0)return Task.FromResult(false);
        var thread=new Thread(()=>{
            try{
                if(!check()){result.TrySetResult(false);return;}
                var data=new DataObject();
                data.SetText(value,TextDataFormat.UnicodeText);
                using var cloud=new MemoryStream(new byte[4]);
                using var history=new MemoryStream(new byte[4]);
                data.SetData("CanUploadToCloudClipboard",false,cloud);
                data.SetData("CanIncludeInClipboardHistory",false,history);
                if(!check()){result.TrySetResult(false);return;}
                Clipboard.SetDataObject(data,true,3,40);result.TrySetResult(true);
            }catch{result.TrySetResult(false);}
        });
        thread.IsBackground=true;thread.SetApartmentState(ApartmentState.STA);thread.Start();
        return result.Task;
    }
    static async Task<bool> FocusCurrent(Func<bool> current){
        if(focus.CaptureForegroundForExplicitFocus() is not {} target)return false;
        var app=ForegroundApplication.Capture();
        if(app is not {} f||f.WindowHandle!=target.Window||!current())return false;
        var kind=Editor.Kind(Path.GetFileName(f.ExecutablePath));
        if(kind is not ("gpt" or "wx" or "fs"))return false;
        using var cancel=new CancellationTokenSource(600);
        var r=await focus.FocusAsync(target,current,cancel.Token).WaitAsync(cancel.Token);
        return r is AppFocusResult.ExistingInput or AppFocusResult.ComposerFocused;
    }
    long lastAt;
    public async Task<string> Apply(string command,string value){
        var status="focus";
        try{
            if(!active())return "blocked";
            if(command!="check")continuation=null;
            if(command is "copy" or "focus" or "send" or "both" or "type")Keys.Clear();
            if(command=="copy"){
                armed=null;last=null;
                return await CopyToDesktop(value,active)?"copied":"blocked";
            }
            if(command is "focus" or "check"){
                if(command=="focus"){armed=last=null;if(Editor.Capture() is null)await FocusCurrent(active);}
                var probe=Editor.Capture();Group=probe?.Group??"";
                return probe==null?"focus":probe.Manual?"manual":"ready";
            }
            if(command=="arm"){
                armed=null;last=null; armed=Editor.Capture();Group=armed?.Group??"";
                if(armed!=null)armed.ModernActions=Modern;
                return armed==null?"focus":armed.Manual?"manual":"ready";
            }
            if(command=="send"){
                var prev=last;last=null;
                if(prev==null||Stopwatch.GetElapsedTime(lastAt)>TimeSpan.FromSeconds(90))return "blocked";
                return await prev.Submit(active,Modes)?"sent":"blocked";
            }
            if(command is not ("put" or "both" or "type"))return "blocked";
            if(armed?.Manual==true&&command!="type")return "manual";
            var current=armed;armed=null;
            if(current==null||current.Manual!=(command=="type"))return "focus";
            Group=current.Group;
            if(ExpectedGroup.Length!=0&&Editor.AppGroup()!=ExpectedGroup)return "focus";
            bool newLine=Line&&Modern&&!current.Manual&&command=="put";
            LineStatus="";
            string prior=!FromCaret&&EnableKeys&&command=="put"?Keys.BeforeInsert():"";
            FromCaret=false;Earlier=false;
            bool actualBreak=newLine&&RealLine;
            if(actualBreak)newLine=false;
            status=current.Insert(value,active,newLine);
            if(status=="put"&&EnableKeys&&command=="put"&&!current.Manual){
                string cleaned=Editor.FormatInsert(value,newLine);
                if(actualBreak){
                    LineStatus=current.InsertBreak(cleaned,active);
                    Program.Log("paragraph "+LineStatus+" target="+Group);
                    if(LineStatus is "ok" or "issued")cleaned+="\n";
                }
                Keys.Set(current.NewMark(cleaned),cleaned,prior);
                if(Modern&&Keys.Id.Length==32)continuation=current;
                Program.Log("edit "+(Keys.Id.Length==32?"ready":"unavailable")+" target="+Group);
            }else Keys.Clear();
            if(status!="put")return status;
            // All normal fields are text-only. An unrecognized chat field never inherits a send action.
            if(!current.MaySubmit(Modes))return "put";
            last=current;lastAt=Stopwatch.GetTimestamp();
            if(command=="put")return status;
            status="held";
            await Task.Delay(180);
            last=null;
            return await current.Submit(active,Modes)?"sent":"held";
        }catch{return status;}
    }
}

// SPDX-License-Identifier: GPL-3.0-only
using System.IO;
using System.Text;
using System.Text.Json;
using System.Security.Cryptography;
using Windows.Networking.Sockets;
namespace RemoteBuddy.Phone;

internal sealed class Session
{
    internal const int MaxFrame=32768;
    internal static string Fingerprint(string device,string key)=>Convert.ToHexString(SHA256.HashData(Encoding.UTF8.GetBytes(device+"/"+key)));
    internal static bool ValidPin(string pin)=>pin.Length==6&&pin.All(char.IsAsciiDigit);
    public required Func<string,string,string,Task<bool>> Approve;
    public required Func<string,bool> Trusted;
    public Func<string,string,string,Task<bool>>? ApproveTalk;
    public Func<string,bool>? TalkTrusted;
    CancellationTokenSource? suspended;
    public Func<bool> Available=()=>true;
    public required Func<Func<bool>,IEntry> CreateEntry;
    public Action<string>? Status;
    public Action<string,string>? Result;
    public Action<string>? Trace {get;set;}
    readonly SemaphoreSlim gate=new(1);
    internal static async Task<string> Frame(Stream input,CancellationToken cancel){
        var buf=new byte[MaxFrame];int n=0;
        while(n<buf.Length){
            int k=await input.ReadAsync(buf.AsMemory(n,buf.Length-n),cancel);
            if(k==0)throw new EndOfStreamException();
            var end=Array.IndexOf(buf,(byte)10,n,k);
            if(end>=0){
                if(end!=n+k-1)throw new InvalidDataException();
                return new UTF8Encoding(false,true).GetString(buf,0,end);
            }
            n+=k;
        }
        throw new InvalidDataException();
    }
    internal static bool ReadKey(JsonElement message,out string ticket,out int count){
        ticket=Field(message,"receipt");count=0;
        var op=Field(message,"op");
        if(!Guid.TryParseExact(ticket,"N",out _)||ticket.Length!=32||op is not ("enter" or "erase" or "restore"))return false;
        if(message.TryGetProperty("text",out _)||message.TryGetProperty("modes",out _))return false;
        if(message.EnumerateObject().Any(x=>x.Name is not ("op" or "receipt" or "count")))return false;
        if(op is "enter" or "restore")return !message.TryGetProperty("count",out _);
        return message.TryGetProperty("count",out var num)&&num.ValueKind==JsonValueKind.Number&&
            num.TryGetInt32(out count)&&count is >=0 and <=4096;
    }
    internal static string Profile(string? requested){
        // Two IM send modes, line-break preference and context visibility.
        if(requested==null||requested.Length!=4||requested[0] is <'0' or >'2'||requested[1] is <'0' or >'2'||
            requested[2] is not ('0' or '1')||requested[3] is not ('0' or '1'))return "0000";
        return requested;
    }
    static async Task Reply(Stream output,string code,CancellationToken ct,string target="",bool keys=false,Shortcut? edit=null,string profile="",int idle=-1,string? preview=null,bool earlier=false,string wrap="",bool mirror=false){
        var data=Encoding.UTF8.GetBytes(JsonSerializer.Serialize(new{code,mirror=mirror?1:0,version=3,app=keys?"3.7":"3.6",target,shortcuts=keys?1:0,restore=keys?1:0,blocks=keys?1:0,restorable=edit?.Restorable??0,build=keys?"3.11.0":"",suite=keys?38:0,cursor=keys?1:0,startup=keys?1:0,profile,idle,preview,earlier,wrap,receipt=edit?.Id??"",remaining=edit?.Count??0})+"\n");
        await output.WriteAsync(data,ct);await output.FlushAsync(ct);
    }
    static string Field(JsonElement obj,string name)=>obj.TryGetProperty(name,out var v)&&v.ValueKind==JsonValueKind.String?v.GetString()??"":"";
    public async Task Serve(StreamSocket socket,string device){
        using var input=socket.InputStream.AsStreamForRead(0);
        using var output=socket.OutputStream.AsStreamForWrite(0);
        await Run(input,output,device);
    }
    public async Task Run(Stream input,Stream output,string device){
        bool joined=false;
        using var timeout=new CancellationTokenSource(TimeSpan.FromSeconds(7));
        try{
            using var hello=JsonDocument.Parse(await Frame(input,timeout.Token));
            var obj=hello.RootElement; var key=Field(obj,"key");var pin=Field(obj,"pin");
            if(Field(obj,"op")!="hello"||!Guid.TryParseExact(key,"D",out _))return;
            var client=Field(obj,"client");
            if(client is not ("" or "main" or "talk"))return;
            bool talk=client=="talk";
            var id=Fingerprint(device,key);
            bool Known()=>talk?TalkTrusted?.Invoke(id)==true:Trusted(id);
            Trace?.Invoke((talk?"talk ":"")+(Known()?"reconnect":"new link"));
            if(!Available()){await Reply(output,"paused",timeout.Token);return;}
            if(!Known()){
                if(!ValidPin(pin)){Trace?.Invoke("needs manual pairing");await Reply(output,"unpaired",timeout.Token);return;}
                Trace?.Invoke("awaiting confirmation"); timeout.CancelAfter(50000);
                var approve=talk?ApproveTalk:Approve;
                if(approve==null||!await approve(device,pin,id).WaitAsync(timeout.Token)||!Known())return;
            }
            // A suspended phone may have lost its socket in deep sleep. Only a freshly
            // authenticated, approved foreground session may replace that dormant link.
            var idle=Interlocked.Exchange(ref suspended,null);
            if(idle!=null)try{idle.Cancel();}catch(ObjectDisposedException){}
            if(!await gate.WaitAsync(TimeSpan.FromMilliseconds(1300),timeout.Token))return;
            joined=true;bool Active()=>!timeout.IsCancellationRequested&&Available()&&Known();
            if(!Active())return;
            var entry=CreateEntry(Active);
            bool keys=talk&&entry is Entry&&Field(obj,"app")=="3.7"&&Field(obj,"feature")=="edit1";
            bool suite=keys&&Field(obj,"suite")=="38";
            bool cursor=suite&&Field(obj,"edit")=="cursor1";
            bool mirror=cursor&&Field(obj,"mirror")=="field1";
            bool modern=keys&&(suite||Field(obj,"build")=="3.7.2");
            string profile=suite?Profile(Field(obj,"profile")):"";
            if(entry is Entry first){first.EnableKeys=keys;first.Modern=modern;}
            await Reply(output,"ok",timeout.Token,keys:keys,profile:profile,idle:suite?Editor.IdleSeconds():-1,mirror:mirror);Status?.Invoke("connected");
            if(Field(obj,"app") is "2.0" or "3.0" or "3.1" or "3.2" or "3.3" or "3.4" or "3.5" or "3.6" or "3.7")Trace?.Invoke("mobile v"+(mirror?"3.11.0":cursor?"3.9.0":suite?"3.8.0":modern?"3.7.2":Field(obj,"app")));
            bool parked=false;
            while(Active()){
                timeout.CancelAfter(parked?1800000:16000);
                using var doc=JsonDocument.Parse(await Frame(input,timeout.Token));
                var op=Field(doc.RootElement,"op");
                if(!Active())break;
                if(op is "park" or "wake"){
                    if(Field(doc.RootElement,"text").Length!=0)return;
                    parked=op=="park";
                    if(parked)Interlocked.Exchange(ref suspended,timeout);
                    else Interlocked.CompareExchange(ref suspended,null,timeout);
                    entry=CreateEntry(Active); // invalidate the field and receipt across lock/unlock
                    if(entry is Entry renewed){renewed.EnableKeys=keys;renewed.Modern=modern;}
                    Status?.Invoke(parked?"standby":"awake");
                    await Reply(output,"ok",timeout.Token);continue;
                }
                if(parked&&op!="ping"){await Reply(output,"blocked",timeout.Token);continue;}
                if(suite&&!parked&&doc.RootElement.TryGetProperty("profile",out _))
                    profile=Profile(Field(doc.RootElement,"profile"));
                if(op=="ping"){
                    bool contextual=suite&&!parked&&profile.EndsWith("1",StringComparison.Ordinal);
                    await Reply(output,"ok",timeout.Token,contextual?Editor.AppGroup():"",profile:parked?"":profile);
                    continue;
                }
                if(entry is Entry options){
                    options.RealLine=cursor;options.LineStatus="";
                    options.Line=suite&&profile[2]=='1'&&(op=="put"||op=="more")&&Field(doc.RootElement,"line")=="1";
                    options.ExpectedGroup=suite&&op=="put"?Field(doc.RootElement,"expected"):"";
                }
                if(op=="resumeKey"){
                    if(!cursor||entry is not Entry||doc.RootElement.EnumerateObject().Any(x=>x.Name is not ("op" or "ticket"))){
                        await Reply(output,"blocked",timeout.Token);continue;
                    }
                    var outcome=await VoiceStartup.Start(Field(doc.RootElement,"ticket"),Active,timeout.Token);
                    await Reply(output,outcome,timeout.Token);continue;
                }
                if(op=="follow"){
                    var since=Field(doc.RootElement,"since");
                    if(!mirror||entry is not Entry currentField||
                       (since.Length>0&&!Guid.TryParseExact(since,"N",out _))||
                       doc.RootElement.EnumerateObject().Any(x=>x.Name is not ("op" or "since"))){
                        await Reply(output,"blocked",timeout.Token);continue;
                    }
                    var frame=currentField.Follow(since);
                    if(!Active())return;
                    var bytes=Encoding.UTF8.GetBytes(JsonSerializer.Serialize(frame)+"\n");
                    if(bytes.Length>MaxFrame)return;
                    await output.WriteAsync(bytes,timeout.Token);
                    await output.FlushAsync(timeout.Token);
                    continue;
                }
                if(op=="preview"){
                    if(!cursor||entry is not Entry capture||doc.RootElement.EnumerateObject().Any(x=>x.Name!="op")){
                        await Reply(output,"blocked",timeout.Token);continue;
                    }
                    timeout.CancelAfter(2800);
                    string span=capture.Pick();
                    if(!Active())return;
                    if(span.Length==0)await Reply(output,"empty",timeout.Token);
                    else await Reply(output,"preview",timeout.Token,capture.Group,true,capture.Keys,preview:span,earlier:capture.Earlier);
                    continue;
                }
                if(op is "enter" or "erase" or "restore"){
                    if(!keys||op=="restore"&&!modern||entry is not Entry localEntry||!ReadKey(doc.RootElement,out string proof,out int count)){
                        await Reply(output,"blocked",timeout.Token);continue;
                    }
                    timeout.CancelAfter(5400);
                    string code=localEntry.Key(proof,op=="enter",count,op=="restore");
                    Result?.Invoke(op,code);
                    await Reply(output,code,timeout.Token,localEntry.Group,true,code is "erased" or "restored"?localEntry.Keys:null);
                    continue;
                }
                if(op=="more"){
                    timeout.CancelAfter(4800);
                    string part=Field(doc.RootElement,"text");
                    if(!modern||entry is not Entry ownerPart||Editor.Clean(part).Length==0||
                       !ownerPart.ContinueVerified(Field(doc.RootElement,"receipt"))){
                        await Reply(output,"blocked",timeout.Token);continue;
                    }
                    string partResult=await entry.Apply("put",part);
                    Result?.Invoke("put",partResult);
                    await Reply(output,partResult,timeout.Token,ownerPart.Group,true,partResult=="put"?ownerPart.Keys:null,wrap:ownerPart.LineStatus);
                    continue;
                }
                if(op is not ("arm" or "put" or "both" or "type" or "send" or "focus" or "copy" or "check"))return;
                string val=Field(doc.RootElement,"text");
                if((op is "arm" or "send" or "focus" or "check")&&val.Length!=0)return;
                if((op is "put" or "both" or "type" or "copy")&&Editor.Clean(val).Length==0){await Reply(output,"blocked",timeout.Token);continue;}
                timeout.CancelAfter(4300);
                if(entry is Entry handler)handler.Modes=suite?profile[..2]:Field(doc.RootElement,"modes");
                string answer=await entry.Apply(op,val);
                Result?.Invoke(op,answer);
                await Reply(output,answer,timeout.Token,entry is Entry local ? local.Group : "",keys,
                    keys&&op=="put"&&answer=="put"&&entry is Entry owner?owner.Keys:null,wrap:entry is Entry current?current.LineStatus:"");
            }
        } catch(EndOfStreamException){}catch(OperationCanceledException){Trace?.Invoke("timeout");}catch(IOException ex){Trace?.Invoke("closed "+ex.HResult.ToString("X8"));}catch(JsonException){Trace?.Invoke("invalid json");}
          catch(Exception ex){Status?.Invoke("error "+ex.GetType().Name+" "+ex.HResult.ToString("X8"));}
        finally{Interlocked.CompareExchange(ref suspended,null,timeout);timeout.Cancel();if(joined){try{Status?.Invoke("offline");}finally{gate.Release();}}}
    }
}

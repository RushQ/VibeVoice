// SPDX-License-Identifier: GPL-3.0-only
using System.Diagnostics;
using System.Globalization;
using System.Runtime.InteropServices;
using RemoteBuddy.App.Services;
namespace RemoteBuddy.Phone;

// A receipt is bound to a single connection, a particular editor and a verified
// insertion point. No general-purpose key sender. Nothing is persisted or logged.
internal interface IEditMark {
    bool Matches(string value);
    bool SameField(IEditMark next);
    string Apply(string value,string? suffix,Func<bool> stillAllowed);
    string Restore(string value,string removed,Func<bool> stillAllowed);
    IEditMark? Reopen(string remaining);
}
internal sealed class Shortcut {
    readonly Func<long> now;
    readonly Func<bool> active;
    long deadline;
    IEditMark? mark;
    // The sum of pending fragments and the current text never exceeds the
    // original, verified span. The phone receives counts and fresh IDs only.
    sealed record Fragment(string Text,Fragment? Previous);
    Fragment? history;
    internal int Restorable=>history==null?0:StringInfo.ParseCombiningCharacters(history.Text).Length;
    string inserted="";
    internal string Id {get;private set;}="";
    internal int Count {get;private set;}
    internal const int Lifetime=90000;
    internal Shortcut(Func<bool> active,Func<long>? clock=null){this.active=active;now=clock??(()=>Environment.TickCount64);}
    internal void Clear(){Id="";Count=0;inserted="";mark=null;history=null;deadline=0;}
    void Grant(IEditMark next,string text,Fragment? removed){
        inserted=text;history=removed;
        Count=StringInfo.ParseCombiningCharacters(text).Length;
        mark=next;deadline=now()+Lifetime;Id=Guid.NewGuid().ToString("N");
    }
    internal static string Cut(string text,int requested){
        int[] starts=StringInfo.ParseCombiningCharacters(text);
        if(requested<0||requested>starts.Length||starts.Length==0)throw new ArgumentOutOfRangeException();
        return requested==0?text:text[starts[^requested]..];
    }
    bool Valid()=>mark!=null&&now()<deadline&&active();
    internal bool Anchored(){
        try{return Valid()&&mark!.Matches(inserted);}catch{return false;}
    }
    internal bool Covers(string value)=>value==inserted&&Valid();
    internal bool WithinTime=>Valid();
    internal string BeforeInsert(){
        try{return Valid()&&mark!.Matches(inserted)?inserted:"";}catch{return "";}
    }
    internal void Set(IEditMark? next,string value,string before){
        try{
            bool extend=before.Length>0&&before==inserted&&before.Length+value.Length<=4096&&Valid()
                &&next!=null&&mark!.SameField(next)&&next.Matches(before+value);
            Clear();
            if(value.Length==0||next==null||!active()||!next.Matches(value))return;
            Grant(next,extend?before+value:value,null);
        }catch{Clear();}
    }
    internal string Execute(string ticket,bool enter,int count,bool restore=false){
        if(ticket.Length!=32||Id!=ticket)return "expired";
        if(!Valid()){Clear();return "expired";}
        if(count<0||count>Count||enter&&count!=0)return "blocked";
        if(restore?(enter||count!=0||history==null):Count==0)return "blocked";
        string body=inserted;
        var target=mark!;
        var prior=history;
        long until=deadline;
        Clear(); // Spend before dispatch. A lost reply must never cause a second key press.
        bool Allowed()=>active()&&now()<until;
        try{
            if(!Allowed()||!target.Matches(body)){Program.Log("shortcut check=anchor");return "moved";}
            if(enter)return target.Apply(body,null,Allowed);
            string fragment=restore?prior!.Text:Cut(body,count);
            string result=restore?target.Restore(body,fragment,Allowed):target.Apply(body,fragment,Allowed);
            if(result!=(restore?"restored":"erased")||!Allowed())return result;
            // Never turn a confirmed edit into a retry if the control becomes
            // unreadable before a subsequent receipt can be issued.
            try{
                string next=restore?body+fragment:body[..^fragment.Length];
                var reopened=target.Reopen(next);
                if(reopened!=null&&target.SameField(reopened)&&reopened.Matches(next)&&Allowed())
                    Grant(reopened,next,restore?prior!.Previous:new Fragment(fragment,prior));
            }catch{Clear();}
            return result;
        }catch{return "uncertain";}
    }
}

internal sealed partial class Editor {
    // Native Windows UI Automation, same rate-limited client as the focus check.
    // Only the collapsed selection and an exact suffix of the expected length
    // are requested. Never read the document, its clipboard or its full Value.
    [ComImport,Guid("32eba289-3583-42c9-9c59-3b6d9a1e9b6a"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IText {
        void RangeFromPoint(); void RangeFromChild(); IRanges GetSelection(); IRanges GetVisibleRanges(); IRange DocumentRange{get;}
    }
    [ComImport,Guid("ce4ae76a-e717-4c98-81ea-47371d028eb6"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IRanges {int Length{get;} IRange GetElement(int index);}
    [ComImport,Guid("a543cc6a-f4ae-494b-8239-c814481187a8"),InterfaceType(ComInterfaceType.InterfaceIsIUnknown)]
    interface IRange {
        IRange Clone();int Compare(IRange r);int CompareEndpoints(int mine,IRange other,int theirs);
        void ExpandToEnclosingUnit(int unit);void FindAttribute();void FindText();void GetAttributeValue();
        void GetBoundingRectangles();void GetEnclosingElement();
        [return: MarshalAs(UnmanagedType.BStr)] string GetText(int limit);
        void Move();int MoveEndpointByUnit(int endpoint,int unit,int count);void MoveEndpointByRange(int endpoint,IRange other,int otherEndpoint);
        void Select();
    }
    static IRange? Selection(IUIAutomationElement element){
        if(element.CurrentIsPassword!=0||element.CurrentIsEnabled==0)return null;
        if(element.GetCurrentPattern(10014) is not IText text)return null;
        var ranges=text.GetSelection();
        if(ranges==null||ranges.Length!=1)return null;
        var r=ranges.GetElement(0);
        if(r==null)return null;
        var doc=text.DocumentRange;
        if(r.CompareEndpoints(1,doc,1)>0){
            // Chromium may return the trailing edge of its text node as the
            // beginning of an adjacent empty node. Accept the document end
            // only when *one step back* is exactly the same in-field point.
            // No text is read outside the focused field.
            var end=doc.Clone();end.MoveEndpointByRange(0,doc,1);
            var edge=r.Clone();edge.MoveEndpointByRange(0,r,1);
            if(end.MoveEndpointByUnit(0,0,-1)!=-1||edge.MoveEndpointByUnit(0,0,-1)!=-1||
                end.CompareEndpoints(0,edge,0)!=0||end.CompareEndpoints(0,doc,0)<0)return null;
            bool empty=Point(r);
            r=r.Clone();r.MoveEndpointByRange(1,doc,1);
            if(empty)r.MoveEndpointByRange(0,doc,1);
        }
        return Inside(r,doc)?r:null;
    }
    static bool Point(IRange? r)=>r!=null&&r.CompareEndpoints(0,r,1)==0;
    // HTML contenteditable converts some normal spaces to nonbreaking spaces.
    // Do not trim or fold other whitespace, punctuation, case or Unicode.
    internal static bool SameCharacters(string? actual,string value){
        if(actual==value)return true;
        if(actual!=null&&value.Contains('\n'))actual=NormalLines(actual);
        if(actual==null||actual.Length!=value.Length)return false;
        for(int i=0;i<value.Length;i++)
            if(actual[i]!=value[i]&&!(actual[i]=='\u00a0'&&value[i]==' '))return false;
        return true;
    }
    // Chromium sometimes lets MoveEndpointByUnit escape the focused editor.
    // Check boundaries before reading any text, including on selection retries.
    static IRange? Bounds(IUIAutomationElement element){
        if(element.CurrentIsPassword!=0||element.CurrentIsEnabled==0)return null;
        return (element.GetCurrentPattern(10014) as IText)?.DocumentRange;
    }
    static bool Inside(IRange r,IRange? doc)=>doc!=null&&r.CompareEndpoints(0,doc,0)>=0&&r.CompareEndpoints(1,doc,1)<=0;
    static bool EmptyBreak(IRange caret,IRange? doc){
        if(!Point(caret)||!Inside(caret,doc))return false;
        var line=caret.Clone();line.ExpandToEnclosingUnit(3);
        if(line.CompareEndpoints(0,caret,0)!=0)return false;
        if(line.CompareEndpoints(1,doc!,1)>0)line.MoveEndpointByRange(1,doc!,1);
        return Inside(line,doc)&&NormalLines(line.GetText(3)??"")=="\n";
    }
    static IRange? RawSuffix(IRange caret,string value,IRange doc){
        if(value.Length==0)return caret.Clone();
        foreach(int n in new[]{StringInfo.ParseCombiningCharacters(value).Length,value.EnumerateRunes().Count(),value.Length,value.Length+value.Count(c=>c=='\n')}.Distinct()){
            var region=caret.Clone();
            if(region.MoveEndpointByUnit(0,0,-n)==-n&&Inside(region,doc)&&SameCharacters(region.GetText(2*value.Length+1),value))return region;
        }
        return null;
    }
    static IRange? InField(IUIAutomationElement field,IRange? caret,string value){
        if(caret==null||!Point(caret)||value.Length is 0 or >4096)return null;
        var doc=Bounds(field);if(!Inside(caret,doc))return null;
        // ProseMirror exposes a final empty line as a placeholder after the
        // caret. Confirm that it is the whole line, not a following paragraph.
        if(value.EndsWith('\n')&&EmptyBreak(caret,doc)){
            var shortened=RawSuffix(caret,value[..^1],doc!);
            if(shortened!=null)return shortened;
        }
        return RawSuffix(caret,value,doc!);
    }
    static bool SelectedText(IUIAutomationElement field,IRange current,string value){
        var doc=Bounds(field);if(!Inside(current,doc))return false;
        var actual=current.GetText(2*value.Length+1);
        if(SameCharacters(actual,value))return true;
        if(!value.EndsWith('\n')||!SameCharacters(actual,value[..^1]))return false;
        var end=current.Clone();end.MoveEndpointByRange(0,current,1);
        return EmptyBreak(end,doc);
    }
    // UIA Select can return before the renderer has published its new selection.
    // Observe fresh ranges until BOTH boundaries and text agree. Retries only read
    // the selection. A different selection is never accepted or edited.
    internal static bool WaitUntil(Func<bool> allowed,Func<bool> verified,int budget=660){
        long start=Stopwatch.GetTimestamp();
        int wait=0;
        while(allowed()&&Stopwatch.GetElapsedTime(start).TotalMilliseconds<budget){
            if(wait>0)Thread.Sleep(wait);
            if(!allowed())return false;
            // Chromium can time out once while replacing a text node. Retry
            // observation only. No Select, Backspace, Enter or insert is replayed.
            try{if(verified())return allowed();}
            catch(COMException ex) when(ex.HResult==unchecked((int)0x80131505)){}
            catch(TimeoutException){}
            wait=wait==0?10:Math.Min(wait*2,80);
        }
        return false;
    }
    static bool ExactSelection(IUIAutomationElement element,IRange expected,string value){
        var current=Selection(element);
        return current!=null&&!Point(current)&&
               current.CompareEndpoints(0,expected,0)==0&&current.CompareEndpoints(1,expected,1)==0&&
               SelectedText(element,current,value);
    }
    static bool SelectExact(IUIAutomationElement element,IRange region,string value,Func<bool> allowed){
        if(!allowed()||!Inside(region,Bounds(element)))return false;
        region.Select(); // at most once
        // The very first query after a browser starts can lag the DOM by >1.5s.
        return WaitUntil(allowed,()=>ExactSelection(element,region,value),3200);
    }
    // Verify an observed collapse after Backspace. Never resubmit a key after an
    // unknown outcome. A now-empty rich editor can replace the original text node.
    static bool AfterErase(IUIAutomationElement element,IRange start,string rest){
        var current=Selection(element);
        if(current!=null&&!Point(current))return false;
        if(rest.Length!=0)return InField(element,current,rest)!=null;
        if(element.GetCurrentPattern(10014) is IText t&&Point(t.DocumentRange))return true;
        return current!=null&&start.CompareEndpoints(0,current,1)==0;
    }
    // Also used by the isolated control test. No keyboard dispatch here.
    internal static bool OwnSuffix(IUIAutomationElement element,string value,bool select){
        var region=InField(element,Selection(element),value);
        if(region==null)return false;
        if(!select)return true;
        return SelectExact(element,region,value,()=>true);
    }
    internal IEditMark? NewMark(string expected){
        if(Manual||expected.Length==0||!SameFocus())return null;
        try{
            Mark? pending=null;
            Thread.Sleep(12);
            return WaitUntil(SameFocus,()=>{
                var caret=Selection(item);
                if(caret==null||InField(item,caret,expected)==null)return false;
                pending=new Mark(this,caret);
                return true;
            },1880)?pending:null;
        }catch{return null;}
    }
    [StructLayout(LayoutKind.Sequential)]
    struct LastInput { public uint Size,Tick; }
    [DllImport("user32.dll")] static extern bool GetLastInputInfo(ref LastInput info);
    static uint? InputTick(){
        var last=new LastInput{Size=(uint)Marshal.SizeOf<LastInput>()};
        return GetLastInputInfo(ref last)?last.Tick:null;
    }
    // After the whole verified span is gone, require either an empty document
    // or an untouched caret and no subsequent input. Never read adjacent text.
    static bool EmptyDocument(IUIAutomationElement item,out IRange? empty){
        empty=null;
        if(item.GetCurrentPattern(10014) is not IText t)return false;
        var doc=t.DocumentRange;
        if(!Point(doc))return false;
        empty=doc;
        return true;
    }
    sealed class Mark(Editor target,IRange end,bool empty=false,uint? stamp=null):IEditMark {
        IEditMark? following;
        Editor Field=>target;
        public bool SameField(IEditMark next)=>next is Mark m&&m.Field.focusHandle==target.focusHandle&&
            target.fg.WindowHandle==m.Field.fg.WindowHandle&&target.fg.ProcessId==m.Field.fg.ProcessId&&
            target.uia.CompareElements(m.Field.item,target.item)!=0;
        public IEditMark? Reopen(string remaining)=>following;
        IRange? Read(string text){
            if(!target.SameFocus())return null;
            var current=Selection(target.item);
            if(text.Length==0){
                if(empty){
                    if(!EmptyDocument(target.item,out var doc))return null;
                    current??=doc;
                }else if(stamp==null||InputTick()!=stamp)return null;
            }
            if(!Point(current)||end.CompareEndpoints(1,current!,1)!=0)return null;
            if(text.Length!=0&&InField(target.item,current,text)==null)return null;
            return current;
        }
        public bool Matches(string value)=>Read(value)!=null;
        // Capture the post-edit position, not a caret found by a future request.
        bool CaptureNext(string rest,IRange? origin){
            if(origin!=null&&!AfterErase(target.item,origin,rest))return false;
            var caret=Selection(target.item);
            bool blank=false;
            uint? tick=null;
            if(rest.Length==0){
                blank=EmptyDocument(target.item,out var doc);
                if(blank)caret??=doc;
                else{
                    if(origin==null||!Point(caret)||origin.CompareEndpoints(0,caret!,1)!=0)return false;
                    tick=InputTick();
                }
            }else if(InField(target.item,caret,rest)==null)return false;
            if(!Point(caret))return false;
            following=new Mark(target,caret!,blank,tick);
            return true;
        }
        public string Restore(string value,string removed,Func<bool> active){
            bool Here()=>active()&&target.SameFocus();
            if(removed.Length==0||removed.Any(c=>char.IsControl(c)&&c!='\n')||value.Length+removed.Length>4096)return "blocked";
            // The fragment is taken only from our local undo stack, including
            // isolated spaces. No caller-supplied payload or editor-wide Ctrl+Z.
            if(!Here()||!target.Valid()||Read(value)==null||!Here()||!Quiet())return "moved";
            string outcome=target.RestoreRange(removed,Here);
            if(outcome!="ok")return outcome;
            string next=value+removed;
            return WaitUntil(Here,()=>CaptureNext(next,null),1880)?"restored":"uncertain";
        }
        public string Apply(string value,string? suffix,Func<bool> active){
            bool Here()=>active()&&target.SameFocus();
            string Stop(string why){Program.Log("shortcut check="+why);return "moved";}
            if(!active()||!target.Valid()||!active())return Stop("focus");
            var caret=Read(value);
            if(caret==null)return Stop("caret");
            bool enter=suffix==null;
            IRange? range=null,begin=null;
            bool sent=false;
            bool lastBreak=suffix=="\n"&&EmptyBreak(caret,Bounds(target.item))&&
                RawSuffix(caret,"\n",Bounds(target.item)!)==null;
            try{
                if(!enter){
                    range=InField(target.item,caret,suffix!);
                    if(range==null||!Here())return Stop("suffix");
                    begin=range.Clone();begin.MoveEndpointByRange(1,range,0);
                    if(!lastBreak&&!SelectExact(target.item,range,suffix!,Here))return Stop("selection-timeout");
                }
                if(!active()||!target.Valid())return Stop("field");
                if(enter){if(Read(value)==null)return Stop("anchor-change");}
                else if(lastBreak){if(Read(value)==null||!EmptyBreak(caret,Bounds(target.item)))return Stop("break");}
                else if(!ExactSelection(target.item,range!,suffix!))return Stop("changed-selection");
                if(enter&&target.Chat){
                    bool Safe()=>Here()&&target.Valid()&&Read(value)!=null&&Here()&&Quiet();
                    string? outcome;
                    try{outcome=target.SubmitComposer(Safe);}
                    catch{return "uncertain";} // Never also hit Enter after a possible Invoke.
                    if(outcome!=null)return outcome;
                    if(!Safe())return Stop("composer-changed");
                }
                if(!Here()||!Quiet())return Stop("before-key");
                ushort code=enter?(ushort)13:(ushort)8;
                Key[] keys=[new Key{Type=1,Virtual=code},new Key{Type=1,Virtual=code,Flags=2}];
                uint n=SendInput(2,keys,Marshal.SizeOf<Key>());
                sent=n>0;
                if(n!=2)return n==0?"blocked":"uncertain";
                if(enter)return "entered";
                string rest=value[..^suffix!.Length];
                if(WaitUntil(Here,()=>{
                    if(lastBreak&&Selection(target.item) is {} pos&&EmptyBreak(pos,Bounds(target.item)))return false;
                    return CaptureNext(rest,begin!);
                },1390))return "erased";
                Program.Log("shortcut check=unconfirmed-erase");return "uncertain";
            }catch(Exception ex){
                Program.Log("shortcut "+(sent?"after":"before")+" exception="+ex.GetType().Name+" code="+ex.HResult.ToString("X8"));
                return sent?"uncertain":"blocked";
            }finally{
                if(!sent&&range!=null&&Here()){
                    try{
                        if(ExactSelection(target.item,range,suffix!)&&target.Valid()&&Here())caret.Select();
                    }catch{}
                }
            }
        }
    }
}

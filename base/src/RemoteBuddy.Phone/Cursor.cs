// SPDX-License-Identifier: GPL-3.0-only
using System.Globalization;
using System.Runtime.InteropServices;
using System.Text;
using RemoteBuddy.App.Services;
namespace RemoteBuddy.Phone;

internal sealed partial class Editor {
    internal const int PreviewLimit=256;
    internal static string NormalLines(string s)=>s.Replace("\r\n","\n").Replace('\r','\n');
    // Read only on an explicit delete gesture from the authenticated phone.
    // A selection, password, unverified field or non-text content has no fallback.
    internal static string PreviewAt(IUIAutomationElement field,out bool earlier){
        earlier=false;
        var point=Selection(field);
        if(!Point(point))return "";
        var doc=Bounds(field);
        if(!Inside(point!,doc))return "";
        var tail=point!.Clone();
        int moved=tail.MoveEndpointByUnit(0,0,-(PreviewLimit+1));
        if(moved>=0)return "";
        earlier=moved< -PreviewLimit;
        if(earlier){
            tail=point.Clone();
            if(tail.MoveEndpointByUnit(0,0,-PreviewLimit)!=-PreviewLimit)return "";
        }
        if(tail.CompareEndpoints(0,doc!,0)<0){tail.MoveEndpointByRange(0,doc!,0);earlier=false;}
        if(!Inside(tail,doc)||tail.CompareEndpoints(1,point,1)!=0)return "";
        string raw=tail.GetText(769)??"";
        if(raw.Length is 0 or >768||raw.Contains('\ufffc')||raw.Any(c=>char.IsControl(c)&&c!='\n'&&c!='\r'))return "";
        if(char.IsLowSurrogate(raw[0])||char.IsHighSurrogate(raw[^1]))return "";
        string s=NormalLines(raw);
        if(!s.EndsWith('\n')&&EmptyBreak(point,doc)&&StringInfo.ParseCombiningCharacters(s).Length<PreviewLimit)s+="\n";
        if(StringInfo.ParseCombiningCharacters(s).Length>PreviewLimit||InField(field,point,s)==null)return "";
        return s;
    }
    internal string InspectCaret(Func<bool> active,Shortcut keys,out bool earlier){
        earlier=false;
        if(Manual||!active()||!Valid())return "";
        // For web content require a focused editing host, never a document viewer.
        var role=(item.CurrentAriaRole??"").ToLowerInvariant();
        var aria=(item.CurrentAriaProperties??"").Replace(" ","").ToLowerInvariant();
        if(aria.Contains("readonly=true")||aria.Contains("disabled=true"))return "";
        if(item.CurrentControlType!=UiaIds.ControlTypeEdit&&role is not ("textbox" or "searchbox")&&
           !aria.Contains("contenteditable=true")&&Group is not ("note" or "test" or "gpt" or "wx" or "fs" or "doc"))return "";
        var s=PreviewAt(item,out earlier);
        var point=Selection(item);
        if(s.Length==0||!Point(point)||InField(item,point,s)==null||!active()||!Valid())return "";
        keys.Set(new Mark(this,point!),s,"");
        if(keys.Id.Length==0||!active()||!Valid()){keys.Clear();return "";}
        return s;
    }
    [DllImport("user32.dll",CharSet=CharSet.Unicode,EntryPoint="SendMessageTimeoutW",SetLastError=true)]
    static extern nint ReplaceSelection(nint hwnd,uint msg,nuint undo,string text,uint flags,uint ms,out nuint result);
    static bool MultiEdit(nint hwnd){
        var name=new StringBuilder(256);
        if(GetClassName(hwnd,name,name.Capacity)==0)return false;
        var cls=name.ToString().ToLowerInvariant();
        return (cls=="edit"||cls.StartsWith("richedit")||cls.StartsWith("windowsforms10.edit.")||cls.StartsWith("windowsforms10.richedit"))
            &&((long)GetStyle(hwnd,-16)&(0x4|0x20|0x800))==0x4;
    }
    internal static Key[] SoftBreakKeys(){
        static Key K(ushort vk,bool up=false)=>new Key{Type=1,Virtual=vk,Flags=up?2u:0u};
        return [K(0x10),K(13),K(13,true),K(0x10,true)];
    }
    // A real line break only for identified multiline targets. Never try
    // a second key if a provider cannot confirm the first one.
    bool CanBreak()=>MultiEdit(focusHandle)||Chat||Group is "doc" or "note";
    bool AddBreak(Func<bool> active){
        if(!active()||!Valid()||!active()||!Quiet())return false;
        if(MultiEdit(focusHandle)){
            return ReplaceSelection(focusHandle,0x00C2,1,"\r\n",2,600,out _)!=0;
        }
        if(!(Chat||Group is "doc" or "note")||!SameFocus()||!active())return false;
        var keys=SoftBreakKeys();
        return SendInput((uint)keys.Length,keys,Marshal.SizeOf<Key>())==keys.Length;
    }
    internal string InsertBreak(string existing,Func<bool> active){
        try{
            if(!CanBreak())return "unsupported";
            bool Here()=>active()&&SameFocus();
            if(!WaitUntil(Here,()=>InField(item,Selection(item),existing)!=null,630))return "unverified";
            if(!Valid()||InField(item,Selection(item),existing)==null||!Here())return "unverified";
            if(!AddBreak(active))return "unverified";
            return WaitUntil(Here,()=>InField(item,Selection(item),existing+"\n")!=null,475)?"ok":"issued";
        }catch{return "unverified";}
    }
    string RestoreRange(string fragment,Func<bool> active){
        if(fragment.Contains('\n')&&!CanBreak())return "blocked";
        string[] parts=fragment.Split('\n');
        bool started=false;
        for(int i=0;i<parts.Length;i++){
            if(i>0){
                if(!AddBreak(active))return "uncertain";
                started=true;
            }
            if(parts[i].Length==0)continue;
            if(!active()||!Valid()||!Quiet()||!active())return started?"uncertain":"blocked";
            var keys=Encode(parts[i]);
            uint n=SendInput((uint)keys.Length,keys,Marshal.SizeOf<Key>());
            if(n!=keys.Length)return !started&&n==0?"blocked":"uncertain";
            started=true;
        }
        return started?"ok":"blocked";
    }
}

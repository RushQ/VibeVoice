// SPDX-License-Identifier: GPL-3.0-only
using System.IO;
using RemoteBuddy.App.Services;
namespace RemoteBuddy.Phone;

// One authenticated foreground session. No text is written to diagnostics or storage.
internal sealed record FieldView(string Kind,string Body,int Start,int End) {
    internal string Prefix=>Body[..Start];
    internal bool Editable=>Start==End && Start>0;
    internal static FieldView? Make(string raw,int from,int to,bool near){
        if(raw.Length>4096||from<0||from>to||to>raw.Length||raw.Contains('\ufffc')||
           raw.Any(c=>char.IsControl(c)&&c!='\n'&&c!='\t'))return null;
        if(raw.Length>0&&(char.IsLowSurrogate(raw[0])||char.IsHighSurrogate(raw[^1])))return null;
        if(from<raw.Length&&char.IsLowSurrogate(raw[from])||to<raw.Length&&char.IsLowSurrogate(raw[to]))return null;
        return new(near?"near":"full",raw,from,to);
    }
    public override string ToString()=>Kind; // Never format a field's value.
}
internal sealed partial class Editor {
    internal static bool PrivateField(string name){
        string s=name.Replace("-","").Replace("_","").Replace(" ","").ToLowerInvariant();
        return new[]{"password","passcode","passwd","onetimecode","verificationcode","securitycode",
            "creditcard","ccnumber","ccsc","cardnumber","cccvv","pinentry","secret","token","otpcode",
            "验证码","口令","密码","密钥","银行卡号","动态码","安全码","omnibox","addressandsearchbar","地址和搜索栏"}
            .Any(s.Contains)||s is "pin" or "otp" or "cvv" or "cvc";
    }
    bool MayMirror(){
        if(Manual||Group=="sheet"||!Valid())return false;
        string role=(item.CurrentAriaRole??"").ToLowerInvariant(),aria=(item.CurrentAriaProperties??"").Replace(" ","").ToLowerInvariant();
        if(aria.Contains("readonly=true")||aria.Contains("disabled=true")||aria.Contains("protected=true")||
           PrivateField(aria)||PrivateField(item.CurrentAutomationId??"")||PrivateField(item.CurrentClassName??"")||
           PrivateField(item.CurrentName??""))return false;
        string exe=(Path.GetFileName(fg.ExecutablePath)??"").ToLowerInvariant();
        if(exe is "1password.exe" or "keepass.exe" or "keepassxc.exe" or "bitwarden.exe" or "credentialuibroker.exe")return false;
        if(Group=="web"&&(item.CurrentClassName??"").Contains("Omnibox",StringComparison.OrdinalIgnoreCase))return false;
        return item.CurrentControlType==UiaIds.ControlTypeEdit||role is "textbox" or "searchbox"||
            aria.Contains("contenteditable=true")||Group is "gpt" or "wx" or "fs" or "test" or "note" or "doc";
    }
    internal static FieldView? ReadField(IUIAutomationElement field,bool document){
        if(field.CurrentIsPassword!=0||field.CurrentIsEnabled==0||
           field.GetCurrentPropertyValue(UiaIds.PropertyValueIsReadOnly) is true)return null;
        var doc=Bounds(field);
        if(doc==null)return null;
        var cursor=Selection(field);
        if(cursor==null||!Inside(cursor,doc)){
            return !document&&Point(doc)&&string.IsNullOrEmpty(doc.GetText(1))?new("full","",0,0):null;
        }
        // Long documents never leave the computer. Word/WPS skip the full range read entirely.
        string raw=document?"":doc.GetText(4097)??"";
        if(document||raw.Length>4096){
            if(!Point(cursor))return null;
            var tail=cursor.Clone();
            tail.MoveEndpointByUnit(0,0,-96);
            if(tail.CompareEndpoints(0,doc,0)<0)tail.MoveEndpointByRange(0,doc,0);
            if(!Inside(tail,doc)||tail.CompareEndpoints(1,cursor,1)!=0)return null;
            string piece=NormalLines(tail.GetText(385)??"");
            if(piece.Length>384)return null;
            return FieldView.Make(piece,piece.Length,piece.Length,true);
        }
        string body=NormalLines(raw);
        var left=doc.Clone();left.MoveEndpointByRange(1,cursor,0);
        if(!Inside(left,doc))return null;
        string prefix=NormalLines(left.GetText(4097)??"");
        if(!body.StartsWith(prefix,StringComparison.Ordinal))return null;
        string selected=Point(cursor)?"":NormalLines(cursor.GetText(4097)??"");
        if(!body.AsSpan(prefix.Length).StartsWith(selected.AsSpan(),StringComparison.Ordinal))return null;
        if(body=="\n"&&prefix.Length==0&&selected.Length==0&&EmptyBreak(cursor,doc))body="";
        // A trailing placeholder paragraph in Chromium can sit just beyond the caret.
        if(Point(cursor)&&body==prefix+"\n"&&EmptyBreak(cursor,doc))prefix=body;
        return FieldView.Make(body,prefix.Length,prefix.Length+selected.Length,false);
    }
    internal bool SameFieldAs(Editor next)=>fg.WindowHandle==next.fg.WindowHandle&&fg.ProcessId==next.fg.ProcessId&&
        focusHandle==next.focusHandle&&uia.CompareElements(item,next.item)!=0;
    internal FieldView? Observe(){
        if(!MayMirror())return null;
        var view=ReadField(item,Group=="doc");
        return view!=null&&Valid()?view:null;
    }
    internal IEditMark? Bind(FieldView view,out string piece){
        piece="";
        if(!view.Editable)return null;
        var point=Selection(item);
        if(!Point(point))return null;
        string prefix=view.Prefix;
        int[] stops=System.Globalization.StringInfo.ParseCombiningCharacters(prefix);
        // Some rich editors expose paragraphs as separate UIA runs. Keep the entire
        // display, but permit edits only on the independently verified suffix.
        foreach(int cap in new[]{stops.Length,256,48,1}.Where(n=>n<=stops.Length).Distinct()){
            var part=prefix[stops[^cap]..];
            if(InField(item,point,part)==null)continue;
            piece=part;return new Mark(this,point!);
        }
        return null;
    }
    internal static bool InputQuiet()=>Quiet();
}
internal sealed partial class Entry {
    Editor? observed;
    FieldView? previousView;
    string seen="",bound="";
    internal void DropView(){
        observed=null;previousView=null;bound=seen="";
    }
    bool CurrentView(string proof){
        if(bound.Length==0||bound!=proof)return true;
        try{return observed!=null&&previousView!=null&&observed.Observe()==previousView;}
        catch{return false;}
    }
    object Absent(string kind){
        if(bound.Length>0&&bound==Keys.Id)Keys.Clear();
        DropView();return new{code=kind};
    }
    internal object Follow(string since){
        try{
            if(!active())return Absent("off");
            if(!Editor.InputQuiet())return new{code="wait"};
            var editor=Editor.Capture();
            if(editor==null)return Absent("off");
            editor.ModernActions=true;
            var view=editor.Observe();
            if(view==null||!active())return Absent("off");
            bool same=observed!=null&&observed.SameFieldAs(editor)&&previousView==view;
            if(same&&since==seen&&seen.Length==32&&bound==Keys.Id&&(bound==""||Keys.WithinTime))
                return new{code="same",stamp=seen};
            // Preserve the original deletion stack on a refresh, including the blank after a clear.
            bool valid=Keys.Id.Length==32&&Keys.Anchored();
            bool oldFrameChanged=bound.Length>0&&bound==Keys.Id&&!same;
            bool retain=valid&&!oldFrameChanged&&view.Start==view.End&&Keys.Covers(view.Prefix);
            string owned=valid&&!FromCaret&&!oldFrameChanged?Keys.BeforeInsert():"";
            bool own=owned.Length>0&&view.Editable&&view.Prefix.EndsWith(owned,StringComparison.Ordinal);
            if(!retain){
                var mark=editor.Bind(view,out var portion);
                Keys.Set(mark,portion,"");
                FromCaret=!own;
            }
            if(!active()||!editor.Valid())return Absent("off");
            observed=editor;previousView=view;Group=editor.Group;
            seen=Guid.NewGuid().ToString("N");bound=Keys.Id;
            return new{code="field",stamp=seen,kind=view.Kind,body=view.Body,start=view.Start,end=view.End,
                target=editor.Group,receipt=bound,remaining=Keys.Count,restorable=Keys.Restorable,external=FromCaret};
        }catch{return Absent("off");}
    }
}

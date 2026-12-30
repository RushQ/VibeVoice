// SPDX-License-Identifier: GPL-3.0-only
using System.Diagnostics;
using System.IO;
using System.Runtime.InteropServices;
using System.Text;
using RemoteBuddy.App.Services;
namespace RemoteBuddy.Phone;

internal sealed partial class Editor {
    internal enum Input { Block, Confirm, Write }
    [StructLayout(LayoutKind.Sequential)]
    struct Gui {
        public uint Size,Flags;
        public nint Active,Focus,Capture,Menu,SizeMove,Caret;
        public NativeRect CaretRect;
    }
    [DllImport("user32.dll")] static extern bool GetGUIThreadInfo(uint thread, ref Gui info);
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(nint window,out uint pid);
    [DllImport("user32.dll")] static extern nint GetAncestor(nint window,uint flag);
    [DllImport("user32.dll",CharSet=CharSet.Unicode)] static extern int GetClassName(nint window,StringBuilder text,int max);
    [DllImport("user32.dll",EntryPoint="GetWindowLongPtrW")] static extern nint GetStyle(nint handle,int index);
    static bool Snapshot(ForegroundApplication f,out Gui g){
        g=new Gui{Size=(uint)Marshal.SizeOf<Gui>()};
        return Quiet() && f.WindowHandle!=0 && GetForegroundWindow()==f.WindowHandle &&
            GetWindowThreadProcessId(f.WindowHandle,out var pid)!=0 && pid==f.ProcessId &&
            GetGUIThreadInfo(0,ref g) && g.Active==f.WindowHandle && g.Focus!=0 &&
            g.Menu==0 && g.SizeMove==0 && GetAncestor(g.Focus,2)==f.WindowHandle;
    }
    bool SameFocus()=>Snapshot(fg,out var g)&&g.Focus==focusHandle;
    internal static bool CommandSurface(string? exe,string cls)=>exe?.ToLowerInvariant() is
        "cmd.exe" or "powershell.exe" or "pwsh.exe" or "windowsterminal.exe" or "conhost.exe" or "openconsole.exe" or "mintty.exe" or "putty.exe"
        ||cls.Contains("Terminal",StringComparison.OrdinalIgnoreCase)||cls.Contains("ConsoleWindow",StringComparison.OrdinalIgnoreCase);
    internal static Input Classify(int type,bool secret,bool readOnly,bool caret,bool writable,bool textRole,bool console){
        if(secret||readOnly)return Input.Block;
        const int cell=50029,pane=50033,spinner=50016;
        if(type is not (UiaIds.ControlTypeEdit or UiaIds.ControlTypeDocument or UiaIds.ControlTypeComboBox
            or UiaIds.ControlTypeCustom or UiaIds.ControlTypeWindow or UiaIds.ControlTypeText or cell or pane or spinner))
            return Input.Block;
        if(console)return Input.Confirm;
        if(type==UiaIds.ControlTypeEdit || caret || textRole ||
            (writable && type is UiaIds.ControlTypeDocument or UiaIds.ControlTypeCustom or UiaIds.ControlTypeComboBox or spinner))
            return Input.Write;
        return type is UiaIds.ControlTypeText or spinner? Input.Block:Input.Confirm;
    }
    Editor(IUIAutomation a,IUIAutomationElement field,ForegroundApplication f,nint h){
        uia=a;item=field;fg=f;focusHandle=h;
    }
    internal static Editor? Capture(){
        try{
            if(ForegroundApplication.Capture() is not {} f || !Snapshot(f,out var g) || string.IsNullOrEmpty(f.ExecutablePath))return null;
            var api=NativeUiAutomation.Create(180,240);
            var cur=api.GetFocusedElement();
            if(cur==null)return null;
            var target=new Editor(api,cur,f,g.Focus);
            var access=target.Mode(cur,g);
            if(access==Input.Block||!target.SameFocus())return null;
            target.Group=access==Input.Confirm?"manual":target.GroupFor(cur);
            return target.SameFocus()?target:null;
        }catch{return null;}
    }
    string GroupFor(IUIAutomationElement cur){
        var key=Kind(Path.GetFileName(fg.ExecutablePath));
        if(key is "wx" or "fs")
            return MessageField(cur.CurrentAutomationId??"",cur.CurrentName??"",cur.CurrentClassName??"")?key:"other";
        if(key=="gpt")return ChatNavigation.IsChat(fg)&&
            (cur.CurrentClassName??"").Split(' ').Contains("ProseMirror")?"gpt":"other";
        return key;
    }
    Input Mode(IUIAutomationElement cur,Gui g){
        if(cur.CurrentHasKeyboardFocus==0||cur.CurrentIsOffscreen!=0)return Input.Block;
        if(cur.CurrentProcessId!=fg.ProcessId){
            GetWindowThreadProcessId(g.Focus,out var focusedPid);
            if(cur.CurrentProcessId!=focusedPid && (cur.CurrentNativeWindowHandle==0 ||
                GetAncestor(cur.CurrentNativeWindowHandle,2)!=fg.WindowHandle))return Input.Block;
        }
        if(fg.IsRemoteBuddyProcess&&(BuddyWindow.TestHandle==0||cur.CurrentNativeWindowHandle!=BuddyWindow.TestHandle))return Input.Block;
        return InspectControl(cur,g.Focus,g.Caret==g.Focus&&g.CaretRect.Height>0,Path.GetFileName(fg.ExecutablePath));
    }
    internal static Input InspectControl(IUIAutomationElement cur,nint focus,bool caret,string? exe){
        if(cur.CurrentIsPassword!=0||cur.CurrentIsEnabled==0)return Input.Block;
        var winClass=new StringBuilder(256);
        if(GetClassName(focus,winClass,winClass.Capacity)==0)return Input.Block;
        var cls=winClass.ToString();
        bool classic=cls.Equals("Edit",StringComparison.OrdinalIgnoreCase)||cls.StartsWith("RichEdit",StringComparison.OrdinalIgnoreCase)||
            cls.StartsWith("WindowsForms10.EDIT.",StringComparison.OrdinalIgnoreCase)||cls.StartsWith("WindowsForms10.RichEdit",StringComparison.OrdinalIgnoreCase);
        if(classic&&((long)GetStyle(focus,-16)&(0x20|0x800))!=0)return Input.Block; // ES_PASSWORD or ES_READONLY
        bool value=cur.GetCurrentPropertyValue(UiaIds.PropertyIsValuePatternAvailable) is true;
        bool readOnly=value&&cur.GetCurrentPropertyValue(UiaIds.PropertyValueIsReadOnly) is true;
        int type=cur.CurrentControlType;
        bool role=false;
        if(type!=UiaIds.ControlTypeEdit){
            var aria=(cur.CurrentAriaProperties??"").Replace(" ","").ToLowerInvariant();
            if(aria.Contains("readonly=true")||aria.Contains("disabled=true"))return Input.Block;
            role=cur.CurrentAriaRole?.ToLowerInvariant() is "textbox" or "searchbox" ||aria.Contains("contenteditable=true");
        }
        // Word/WPS document canvases may expose neither a ValuePattern nor a system caret.
        bool rich=type==UiaIds.ControlTypeDocument&&(classic||Kind(exe)=="doc"||
            (cur.CurrentClassName??"").Contains("RichEdit",StringComparison.OrdinalIgnoreCase));
        return Classify(type,false,readOnly,caret,value,role||rich,
            CommandSurface(exe,cls)||CommandSurface(null,cur.CurrentClassName??""));
    }
    internal bool Valid(){
        try{
            if(((Manual||!ModernActions)&&Stopwatch.GetElapsedTime(at)>TimeSpan.FromSeconds(Manual?90:16*60))||!Snapshot(fg,out var g)||g.Focus!=focusHandle)return false;
            var cur=uia.GetFocusedElement();
            if(cur==null||uia.CompareElements(cur,item)==0)return false;
            var access=Mode(cur,g);
            if(access!=(Manual?Input.Confirm:Input.Write))return false;
            if(!Manual&&GroupFor(cur)!=Group)return false;
            return SameFocus();
        }catch{return false;}
    }
}

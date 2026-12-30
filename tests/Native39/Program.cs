// SPDX-License-Identifier: GPL-3.0-only
using System.Reflection;
using System.Runtime.InteropServices;
using System.IO;
using System.Diagnostics;
using System.Drawing;
using System.Windows.Forms;

static class Probe {
    [DllImport("user32.dll")] static extern uint GetWindowThreadProcessId(nint h,out uint pid);
    static readonly List<string> records=new();
    static void Verify(bool ok,string desc){if(!ok)throw new Exception(desc);records.Add("PASS "+desc);}
    [STAThread] static void Main(){
        ApplicationConfiguration.Initialize();
        try {
            // Exercise the library using only windows created by this process. No foreground activation or keystrokes.
            using var form=new Form{ShowInTaskbar=false,StartPosition=FormStartPosition.Manual,Location=new Point(-24000,-24000),Size=new Size(380,400)};
            Control[] fields=[new TextBox{Multiline=true},new RichTextBox(),new TextBox{ReadOnly=true},new TextBox{UseSystemPasswordChar=true},new Button(),new ComboBox{DropDownStyle=ComboBoxStyle.DropDown},new TextBox{Enabled=false}];
            string[] names=["edit","rich","readonly","password","button","combo","disabled"];
            string[] expected=["Write","Write","Block","Block","Block","Write","Block"];
            var window=form.Handle;
            int i=0;
            foreach(var f in fields){form.Controls.Add(f);f.SetBounds(12,15+i++*50,240,35);_=f.Handle;}
            nint[] handles=fields.Select(x=>x.Handle).ToArray();
            const string sample="原有内容中文ABC";
            foreach(var f in fields.Take(2).Cast<TextBoxBase>()){f.Text=sample;f.Select(sample.Length,0);}
            var watchdog=new System.Windows.Forms.Timer{Interval=12000};
            watchdog.Tick+=(_,_)=>{records.Add("FAIL timeout");Application.ExitThread();};
            watchdog.Start();
            var worker=Task.Run(()=>{
                try{
                    var app=Assembly.Load("RemoteBuddy.Phone");
                    var phone=Assembly.Load("RemoteBuddy.Phone");
                    var inspect=phone.GetType("RemoteBuddy.Phone.Editor")!.GetMethod("InspectControl",BindingFlags.Static|BindingFlags.NonPublic)!;
                    var native=app.GetType("RemoteBuddy.App.Services.NativeUiAutomation")!;
                    var api=native.GetMethod("Create")!.Invoke(null,[350u,500u])!;
                    var fromHandle=app.GetType("RemoteBuddy.App.Services.IUIAutomation")!.GetMethod("ElementFromHandle")!;
                    for(int n=0;n<handles.Length;n++){
                        nint h=handles[n];
                        Verify(GetWindowThreadProcessId(h,out uint pid)!=0&&pid==Environment.ProcessId,"own "+names[n]);
                        var el=fromHandle.Invoke(api,[h])!;
                        string result=inspect.Invoke(null,[el,h,false,"Probe.exe"])!.ToString()!;
                        Verify(result==expected[n],names[n]+" "+result+" expected "+expected[n]);
                    }
                    var suffix=phone.GetType("RemoteBuddy.Phone.Editor")!.GetMethod("OwnSuffix",BindingFlags.Static|BindingFlags.NonPublic)!;
                    for(int j=0;j<2;j++){
                        var el=fromHandle.Invoke(api,[handles[j]])!;
                        bool Can(string v,bool select)=>(bool)suffix.Invoke(null,[el,v,select])!;
                        var editor=phone.GetType("RemoteBuddy.Phone.Editor")!;
                        object? Method(string id,params object?[] args)=>editor.GetMethod(id,BindingFlags.Static|BindingFlags.NonPublic)!.Invoke(null,args);
                        Verify((bool)Method("MultiEdit",handles[j])!,"multiline "+names[j]);
                        var peek=(string)Method("PreviewAt",el,false)!;
                        bool Mirror(string want,int from,int to,bool near=false){
                            var v=Method("ReadField",el,near);
                            if(v==null)return false;
                            object? Value(string s)=>v.GetType().GetProperty(s)!.GetValue(v);
                            bool ok=(string)Value("Body")! ==want&&(int)Value("Start")! ==from&&(int)Value("End")! ==to;
                            if(!ok)records.Add("SIZE "+((string)Value("Body")!).Length+" RANGE "+Value("Start")+"/"+Value("End"));
                            return ok;
                        }
                        Verify(Mirror(sample,sample.Length,sample.Length),"mirror initial "+names[j]);
                        Verify(peek==sample,"existing text preview "+names[j]);
                        object?[] args={handles[j],(uint)0x00c2,(nuint)1,"\r\n",(uint)2,(uint)600,(nuint)0};
                        Verify((nint)Method("ReplaceSelection",args)!!=0,"native break "+names[j]);
                        int which=j;
                        form.Invoke(()=>{var f=(TextBoxBase)fields[which];
                            Verify(f.Text.Replace("\r\n","\n")==sample+"\n","actual line "+names[which]);});
                        Verify(Can("中文ABC\n",false),"cross-line suffix "+names[j]);
                        form.Invoke(()=>{var f=(TextBoxBase)fields[which];f.Text=sample;f.Select(sample.Length,0);});
                        Verify(!Can("bad",false),"reject unverified suffix "+names[j]);
                        Verify(Can("中文ABC",false),"UIA verify at caret "+names[j]);
                        Verify(Can("ABC",true),"UIA select exact suffix "+names[j]);
                        int n=j;
                        form.Invoke(()=>{var f=(TextBoxBase)fields[n];Verify(f.SelectedText=="ABC","native selection "+names[n]);f.SelectedText="";
                            Verify(f.Text=="原有内容中文","keep original native text "+names[n]);f.Select(2,0);});
                        Verify(!Can("中文",false),"moved caret "+names[j]);
                        Verify(Mirror("原有内容中文",2,2),"desktop delete and caret "+names[j]);
                        form.Invoke(()=>{var f=(TextBoxBase)fields[n];f.Select(1,3);});
                        Verify(Mirror("原有内容中文",1,4),"selected range "+names[j]);
                        form.Invoke(()=>{var f=(TextBoxBase)fields[n];f.Text=new string('x',6000);f.Select(5500,0);});
                        Verify(Mirror(new string('x',96),96,96),"bounded long field "+names[j]);
                        form.Invoke(()=>{var f=(TextBoxBase)fields[n];f.Text="";f.Select(0,0);});
                        Verify(Mirror("",0,0),"empty after clear "+names[j]);
                    }
                    records.Add("PASS NATIVE CONTROLS "+handles.Length);
                }catch(Exception e){records.Add("FAIL "+e);}
                finally{form.BeginInvoke(Application.ExitThread);}
            });
            Application.Run();
            watchdog.Stop();watchdog.Dispose();
        }catch(Exception e){records.Add("FAIL "+e);}
        File.WriteAllLines("controls-test.txt",records);
    }
}

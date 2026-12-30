// SPDX-License-Identifier: GPL-3.0-only
using System.Diagnostics;
using System.IO;
using System.Threading;
using System.Drawing;
using RemoteBuddy.Core.Diagnostics;
namespace RemoteBuddy.Phone;
static class Program {
    internal static readonly string Dir=Path.Combine(Environment.GetFolderPath(Environment.SpecialFolder.LocalApplicationData),"RemoteBuddy","Phone");
    internal static readonly string LogPath=Path.Combine(Dir,"status.log");
    static readonly object Sync=new();
    static bool testing;
    internal static void Log(string status){
        if(testing)return;
        try {lock(Sync){
            if(File.Exists(LogPath)&&new FileInfo(LogPath).Length>160000) File.Move(LogPath,LogPath+".1",true);
            File.AppendAllText(LogPath,DateTime.Now.ToString("yyyy-MM-dd HH:mm:ss.fff")+" "+status+Environment.NewLine);
        }}catch{}
    }
    [STAThread] static void Main(string[] args){
        Directory.CreateDirectory(Dir); AppLogger.DefaultLogDirectoryOverride=Dir;
        ApplicationConfiguration.Initialize();
        if(args.Contains("--preview")){
            try{BuddyWindow.Preview();}catch(Exception e){File.WriteAllText("desktop-render-error.txt",e.ToString());}
            return;
        }
        if(args.Contains("--check")){testing=true;SelfTest.Run().GetAwaiter().GetResult();return;}
        if(args.Contains("--verify-radio")){
            try{using var b=new BluetoothHost();File.WriteAllText("radio-result.txt","LISTEN "+Task.Run(b.Start).GetAwaiter().GetResult());}
            catch(Exception ex){File.WriteAllText("radio-result.txt",ex.ToString());}return;
        }
        using var quit=new EventWaitHandle(false,EventResetMode.AutoReset,@"Local\NeoBuddyInput.Exit");
        if(args.Contains("--exit")){quit.Set();return;}
        using var show=new EventWaitHandle(false,EventResetMode.AutoReset,@"Local\NeoBuddyInput.Show");
        using var m=new Mutex(true,@"Local\NeoBuddyInput.Main",out bool first);
        if(!first){if(!args.Contains("--tray"))show.Set();return;}
        try{
            Application.SetUnhandledExceptionMode(UnhandledExceptionMode.CatchException);
            Application.ThreadException+=(_,e)=>Log("ui-error "+e.Exception.GetType().Name);
            using var f=new BuddyWindow(quit,show);
            f.Start(args.Contains("--tray")); Application.Run();
        }catch(Exception ex){Log("error "+ex.GetType().Name+" "+ex.HResult.ToString("X8"));}
    }
}
sealed partial class BuddyWindow:Form{
    readonly Label status=new(), description=new(), result=new();
    readonly NotifyIcon tray=new();
    readonly System.Windows.Forms.Timer poll=new(){Interval=500};
    readonly string trustFile=Path.Combine(Program.Dir,"approved-hash");
    BluetoothHost? radio;
    readonly string talkFile=Path.Combine(Program.Dir,"approved-talk-hash");
    volatile string trusted="",talkTrusted="";
    bool HasTrusted=>trusted.Length!=0||talkTrusted.Length!=0;
    bool standby;
    volatile bool paused,closing;
    bool starting,dialog,connected;
    string suffix="";
    int tick;
    readonly Session session;
    internal static IntPtr TestHandle;
    readonly TextBox box=new();
    public BuddyWindow(EventWaitHandle quit,EventWaitHandle show){
        Text="语音上屏  ·  电脑接收端  3.11.0"; MaximizeBox=false;FormBorderStyle=FormBorderStyle.FixedSingle;
        StartPosition=FormStartPosition.CenterScreen;Icon=Icon.ExtractAssociatedIcon(Environment.ProcessPath!);
        if(File.Exists(trustFile))trusted=File.ReadAllText(trustFile).Trim();
        if(File.Exists(talkFile))talkTrusted=File.ReadAllText(talkFile).Trim();
        session=new(){Trace=Program.Log,Approve=(addr,pin,id)=>ApproveFor(false,addr,pin,id),
            ApproveTalk=(addr,pin,id)=>ApproveFor(true,addr,pin,id),TalkTrusted=key=>talkTrusted==key,Available=()=>!paused&&!closing,Trusted=key=>trusted==key,CreateEntry=check=>new Entry(check),
            Status=s=>Post(()=>{if(s is "connected" or "offline")connected=s=="connected";standby=s=="standby";Program.Log(s);RefreshStatus();}),
            Result=(op,s)=>Post(()=>{if((op is "put" or "both" or "type") && (s is "put" or "sent" or "held")){count++;Invalidate();}if(op=="check")return;result.Text=s switch{"restored"=>"已核对并恢复刚才删除的文字","submitted"=>"已触发发送","queued"=>"已触发排队","steered"=>"已触发引导","entered"=>"已按一次回车，发送或换行由当前应用决定","erased"=>"已删除指定的上屏文字","moved"=>"未能核对光标或选区，已取消","expired"=>"请重新输入后再使用快捷键","uncertain"=>"结果未知，请先核对电脑内容","copied"=>"已复制到本机剪贴板","put"=>"已提交文字到当前输入框","sent"=>"已调用发送按钮","held"=>"文字已填入，请核对电脑发送状态","ready"=>"已定位电脑光标","manual"=>"该编辑器需在手机上确认兼容填入","partial"=>"请核对电脑内容，避免重复输入",_=>"请将光标放到可编辑的输入框中"};Program.Log("operation "+(op is "enter" or "erase" or "restore"?op+" ":"")+s);})};
        BuildUI();status.Text="正在启动蓝牙";
        tray.Icon=Icon;tray.Text="语音上屏 · 电脑接收端";tray.DoubleClick+=(_,_)=>Panel();
        var menu=new ContextMenuStrip();menu.Items.Add("语音上屏 · 接收与试打",null,(_,_)=>Panel());
        var pause=menu.Items.Add("暂停接收");
        PauseClick=()=>{paused=!paused;pause.Text=paused?"继续接收":"暂停接收";if(pauseToggle!=null)pauseToggle.Text=pause.Text;RefreshStatus();};
        pause.Click+=(_,_)=>PauseClick?.Invoke();
        menu.Items.Add("重新启动蓝牙服务",null,async(_,_)=>{if(!starting){radio?.Dispose();radio=null;await Listen();}});
        menu.Items.Add("退出语音上屏",null,(_,_)=>Quit());
        tray.ContextMenuStrip=menu;
        poll.Tick+=async(_,_)=>{
            if(quit.WaitOne(0)){Quit();return;} if(show.WaitOne(0))Panel();
            if(++tick%20==0&&radio==null)await Listen();
            if(Visible&&!connected&&!dialog&&tick%6==0&&radio!=null)await UpdateDevices();
        };
        FormClosing+=(_,e)=>{if(!closing&&e.CloseReason==CloseReason.UserClosing){e.Cancel=true;HidePanel();}};
    }
    [System.Runtime.InteropServices.DllImport("user32.dll")] static extern bool ShowWindow(IntPtr window,int cmd);
    void Open(string target){Process.Start(new ProcessStartInfo(target){UseShellExecute=true});}
    void Panel(){Show();_=UpdateDevices();WindowState=FormWindowState.Normal;Activate();box.Focus();TestHandle=box.Handle;}
    void HidePanel(){box.Clear();Hide();}
    public void Start(bool quiet){
        _=Handle;tray.Visible=true;poll.Start();Program.Log("start v3.11.0");
        if(!quiet)Panel();else ShowWindow(Handle,0);
        BeginInvoke(async ()=>await Listen());
    }
    void Post(Action a){if(!closing&&IsHandleCreated)try{BeginInvoke(a);}catch(InvalidOperationException){}}
    async Task Listen(){
        if(starting||closing)return;
        starting=true;
        var bt=new BluetoothHost{Incoming=session.Serve,TraceStatus=Program.Log};
        try{
            suffix=await bt.Start();
            if(closing){bt.Dispose();return;}
            radio=bt;Program.Log("listening "+suffix);await UpdateDevices();
        }catch(Exception ex){bt.Dispose();radio=null;Program.Log("radio-error "+ex.GetType().Name+" "+ex.HResult.ToString("X8"));}
        finally{starting=false;RefreshStatus();}
    }
    void RefreshStatus(bool preview=false){
        string s=ConnectionState.Describe(paused,radio!=null||preview,connected,dialog,HasTrusted,hasPhone);
        if(standby&&connected&&!paused)s="手机待机 · 已连接";
        if(unbind!=null)unbind.Enabled=HasTrusted;
        if(!connected||paused)result.Text=paused?"点击「继续接收」后，回到手机 App 即可重连。":
            dialog?"首次授权请核对两端数字，只需确认一次。":
            HasTrusted?"回到手机「VibeVoice」或「语音上屏」后自动重连。":
            hasPhone?"手机「VibeVoice」→ 电脑图标 → 选择 "+Environment.MachineName:"先打开「蓝牙设置」，在手机系统蓝牙中选择 "+Environment.MachineName;
        else if(standby)result.Text="手机待机，已暂停输入。回到应用后自动恢复。";
        else if(!wasOnline)result.Text="已连接。点击上方试打区，用手机说一句，这里不会发送消息。";
        wasOnline=connected&&!paused&&!standby;
        status.Text=s;tray.Text="语音上屏 · "+s;
        description.Text="蓝牙末四位  "+suffix+"    ·    "+(connected?(standby?"已暂停输入":"可以接收文字"):HasTrusted?"手机已授权":"新手机首次连接需授权");
        AccessibleDescription=s+" "+Environment.MachineName+" "+description.Text;
        Invalidate();
    }
    Task<bool> ApproveFor(bool talk,string address,string pin,string id){
        var done=new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        Post(()=>{
            if(dialog||closing||paused||(talk?talkTrusted:trusted).Length!=0){done.TrySetResult(false);return;}
            dialog=true;RefreshStatus();
            try{
                string label=talk?"对讲机":"语音上屏";
                using var prompt=new Form{Text="语音上屏 · 绑定"+label,StartPosition=FormStartPosition.CenterScreen,TopMost=true,FormBorderStyle=FormBorderStyle.FixedDialog,
                    MaximizeBox=false,MinimizeBox=false,BackColor=Paper,ForeColor=ink,Font=Font,AutoScaleDimensions=new SizeF(96,96),AutoScaleMode=AutoScaleMode.Dpi,ClientSize=new Size(420,214),Icon=Icon};
                var msg=new Label{Text="请核对手机「"+label+"」中显示的六位数字。\n绑定后，此手机可向支持的输入框填入文字。",Location=new Point(20,18),Size=new Size(386,60)};
                var code=new Label{Text=pin,Font=new Font("Consolas",25,FontStyle.Bold),ForeColor=Primary,TextAlign=ContentAlignment.MiddleCenter,Location=new Point(20,77),Size=new Size(380,53)};
                var deny=new Pill{Fill=Card,Over=line,BackColor=Paper,ForeColor=ink,DialogResult=DialogResult.Cancel,Text="拒绝",Location=new Point(18,150),Size=new Size(180,42)};
                var ok=new Pill{Fill=Primary,Over=Palette(0x4537c9,0xbbb4ff),BackColor=Paper,ForeColor=night?Paper:Color.White,DialogResult=DialogResult.OK,Text="数字一致，允许",Location=new Point(219,150),Size=new Size(180,42)};
                prompt.Shown+=(_,_)=>prompt.BeginInvoke(()=>{if(!prompt.IsDisposed){ShowWindow(prompt.Handle,5);prompt.Activate();}});
                prompt.Controls.AddRange([msg,code,deny,ok]);prompt.CancelButton=deny;prompt.ActiveControl=deny;
                using var timer=new System.Windows.Forms.Timer{Interval=40000};
                timer.Tick+=(_,_)=>prompt.Close();timer.Start();
                if(prompt.ShowDialog()==DialogResult.OK&&!closing&&!paused){
                    var path=talk?talkFile:trustFile;
                    File.WriteAllText(path+".tmp",id);File.Move(path+".tmp",path,true);
                    if(talk)talkTrusted=id;else trusted=id;
                    Program.Log(talk?"talk paired":"paired");RefreshStatus();done.TrySetResult(true);
                }
            }finally{dialog=false;RefreshStatus();done.TrySetResult(false);}
        });
        return done.Task;
    }
    void Forget(){
        bool talk=talkTrusted.Length!=0;
        if(talk&&trusted.Length!=0){
            var menu=new ContextMenuStrip();
            menu.Items.Add("解除「对讲机」",null,(_,_)=>RemoveBinding(true));
            menu.Items.Add("解除「语音上屏」",null,(_,_)=>RemoveBinding(false));
            var pos=unbind!.PointToScreen(new Point(0,unbind.Height));
            menu.Closed+=(_,_)=>menu.Dispose();menu.Show(pos);return;
        }
        RemoveBinding(talk);
    }
    void RemoveBinding(bool talk){
        string label=talk?"对讲机":"语音上屏";
        if(MessageBox.Show(this,"解除「"+label+"」的输入授权？再次添加需要核对六位数字。","解除绑定",MessageBoxButtons.OKCancel,MessageBoxIcon.Question,MessageBoxDefaultButton.Button2)!=DialogResult.OK)return;
        if(talk){File.Delete(talkFile);talkTrusted="";}else{File.Delete(trustFile);trusted="";}
        RefreshStatus();
    }
    void Quit(){closing=true;poll.Stop();tray.Visible=false;radio?.Dispose();tray.Dispose();Close();Application.ExitThread();}
}

// SPDX-License-Identifier: GPL-3.0-only
using System.Runtime.InteropServices;
namespace RemoteBuddy.Phone;
internal static class ConnectionState {
    [StructLayout(LayoutKind.Sequential)]
    struct Query { public uint Size; public int Auth, Remembered, Unknown, Connected, Inquiry; public byte Timeout; public IntPtr Radio; }
    [StructLayout(LayoutKind.Explicit,Size=560)]
    struct Device {
        [FieldOffset(0)] public uint Size;
        [FieldOffset(16)] public uint Class;
        [FieldOffset(24)] public int Saved;
        [FieldOffset(28)] public int Auth;
    }
    [DllImport("bthprops.cpl",ExactSpelling=true)] static extern IntPtr BluetoothFindFirstDevice(ref Query query,ref Device device);
    [DllImport("bthprops.cpl",ExactSpelling=true)] static extern bool BluetoothFindNextDevice(IntPtr find,ref Device device);
    [DllImport("bthprops.cpl",ExactSpelling=true)] static extern bool BluetoothFindDeviceClose(IntPtr find);
    internal static bool PairedPhone(){
        var q=new Query{ Size=(uint)Marshal.SizeOf<Query>(), Auth=1, Remembered=1 };
        var d=new Device{Size=(uint)Marshal.SizeOf<Device>()};
        var h=BluetoothFindFirstDevice(ref q,ref d);
        if(h==0)return false;
        try{
            do{if(d.Saved!=0&&d.Auth!=0&&((d.Class>>8)&31)==2)return true;}while(BluetoothFindNextDevice(h,ref d));
            return false;
        }finally{BluetoothFindDeviceClose(h);}
    }
    internal static string Describe(bool paused,bool radio,bool online,bool dialog,bool bound,bool paired) =>
        paused?"已暂停接收":!radio?"蓝牙未就绪，正在重试":online?"手机已连接":dialog?"等待核对配对码":
        bound?"已绑定 · 等待手机重连":paired?"蓝牙已配对 · 等待应用绑定":"等待手机配对";
}
sealed partial class BuddyWindow {
    bool hasPhone,wasOnline,readingPhones;
    Button? unbind;
    async Task UpdateDevices(){
        if(readingPhones||closing)return;
        readingPhones=true;
        try{
            bool paired=await Task.Run(ConnectionState.PairedPhone);
            if(!closing&&paired!=hasPhone){hasPhone=paired;Program.Log(paired?"paired phone available":"no paired phone");RefreshStatus();}
        }catch(Exception e){Program.Log("device list "+e.GetType().Name);}
        finally{readingPhones=false;}
    }
    void ConnectionGuide(){
        MessageBox.Show(this,"1   在手机蓝牙里配对 "+Environment.MachineName+"（末四位 "+suffix+"）。已配过可跳过。\n\n2   在手机「VibeVoice」或「语音上屏」点电脑图标，选择对应的电脑位置和 "+Environment.MachineName+"。\n\n3   确认两端六位数字相同，在电脑点「数字一致，允许」。看到「手机已连接」后，点击试打区说一句。\n\n同一台手机只需首次授权。切换应用、锁屏或断线后，回到 VibeVoice 即可重连。","连接这台电脑",MessageBoxButtons.OK,MessageBoxIcon.Information);
    }
}

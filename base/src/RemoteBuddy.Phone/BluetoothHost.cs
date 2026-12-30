using System.Runtime.InteropServices;
// SPDX-License-Identifier: GPL-3.0-only
using Windows.Devices.Bluetooth;
using Windows.Devices.Bluetooth.Rfcomm;
using Windows.Networking.Sockets;
using System.IO;
namespace RemoteBuddy.Phone;
internal sealed class BluetoothHost : IDisposable
{
    internal static readonly Guid Service = new("922b0afd-29e4-4558-835b-bdd0764d8b76");
    StreamSocketListener? listener;
    RfcommServiceProvider? provider;
    public Func<StreamSocket,string,Task>? Incoming {get;set;}
    public async Task<string> Start()
    {
        var radio = await BluetoothAdapter.GetDefaultAsync();
        if(radio == null || !radio.IsClassicSupported) throw new IOException("NoRadio");
        provider=await RfcommServiceProvider.CreateAsync(RfcommServiceId.FromUuid(Service));
        listener=new StreamSocketListener();
        listener.ConnectionReceived += OnAccept;
        await listener.BindServiceNameAsync(provider.ServiceId.AsString(),SocketProtectionLevel.BluetoothEncryptionWithAuthentication);
        provider.StartAdvertising(listener,false);
        return radio.BluetoothAddress.ToString("X12")[^4..];
    }
    private async void OnAccept(StreamSocketListener sender,StreamSocketListenerConnectionReceivedEventArgs e)
    {
        using var s=e.Socket;
        try {
            TraceStatus?.Invoke("incoming "+s.Information.ProtectionLevel);
            // The listener enforces authenticated encryption at bind time. On incoming RFCOMM
            // Windows can report PlainSocket on the accepted endpoint. Verify the actual
            // paired device, the active link and its authenticated status with the radio.
            string host=s.Information.RemoteHostName.RawName;
            string raw=new string(host.Where(char.IsAsciiHexDigit).ToArray());
            if(raw.Length!=12||!ulong.TryParse(raw,System.Globalization.NumberStyles.HexNumber,null,out var addr)){
                using var dev=await BluetoothDevice.FromHostNameAsync(s.Information.RemoteHostName);
                if(dev==null||!dev.DeviceInformation.Pairing.IsPaired){TraceStatus?.Invoke("device unresolved");return;}
                addr=dev.BluetoothAddress;
            }
            if(!Auth.Confirmed(addr)||Incoming==null){TraceStatus?.Invoke("unverified device");return;}
            TraceStatus?.Invoke("authenticated paired link");
            await Incoming(s,addr.ToString("X12"));
        } catch(Exception ex){ TraceStatus?.Invoke(ex.GetType().Name+" "+ex.HResult.ToString("X8")); }
    }
    public Action<string>? TraceStatus {get;set;}
    public void Dispose(){
        try{provider?.StopAdvertising();}catch{}
        if(listener!=null){listener.ConnectionReceived-=OnAccept; listener.Dispose();}
        listener=null;provider=null;
    }
}

static class Auth {
    [StructLayout(LayoutKind.Explicit,Size=560)]
    struct Info {
        [FieldOffset(0)] public int Size;
        [FieldOffset(8)] public ulong Address;
        [FieldOffset(20)] public int Connected;
        [FieldOffset(24)] public int Remembered;
        [FieldOffset(28)] public int Authenticated;
    }
    [DllImport("bthprops.cpl", ExactSpelling=true)]
    static extern uint BluetoothGetDeviceInfo(IntPtr radio,ref Info device);
    public static bool Confirmed(ulong addr){
        var info=new Info{Size=Marshal.SizeOf<Info>(), Address=addr};
        return BluetoothGetDeviceInfo(IntPtr.Zero,ref info)==0&&info.Address==addr&&info.Authenticated!=0&&info.Connected!=0&&info.Remembered!=0;
    }
}

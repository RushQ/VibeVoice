// SPDX-License-Identifier: GPL-3.0-only
using System.Diagnostics;
using System.Text.RegularExpressions;
namespace RemoteBuddy.Phone;

// The already trusted app asks for its own key session when visible after reboot.
// No network debugging setup, new authorization, command channel or device pairing.
internal static class VoiceStartup {
    internal static bool Ticket(string token)=>token.Length==32&&Guid.TryParseExact(token,"N",out _);
    static readonly SemaphoreSlim one=new(1,1);
    static long prior;
    internal static async Task<string> Start(string nonce,Func<bool> active,CancellationToken stop){
        if(!active()||!Ticket(nonce)||!one.Wait(0))return "blocked";
        try{
            var now=Environment.TickCount64;
            if(prior>0&&now-prior<8500)return "wait";
            prior=now;
            string dir=Path.Combine(Program.Dir,"Talk");
            string exe=Path.Combine(dir,"platform-tools","adb.exe");
            string list=Path.Combine(dir,"allowed-apks.txt");
            if(!File.Exists(exe)||!File.Exists(list))return "helper";
            var allowed=File.ReadAllLines(list);
            using var timer=CancellationTokenSource.CreateLinkedTokenSource(stop);
            timer.CancelAfter(4500);
            async Task<string> Run(params string[] args){
                if(!active())throw new OperationCanceledException();
                timer.Token.ThrowIfCancellationRequested();
                var info=new ProcessStartInfo(exe){UseShellExecute=false,CreateNoWindow=true,WorkingDirectory=dir,
                    RedirectStandardOutput=true,RedirectStandardError=true,WindowStyle=ProcessWindowStyle.Hidden};
                foreach(string arg in args)info.ArgumentList.Add(arg);
                using var proc=Process.Start(info)??throw new IOException();
                var output=proc.StandardOutput.ReadToEndAsync(timer.Token);
                var errors=proc.StandardError.ReadToEndAsync(timer.Token);
                try{await proc.WaitForExitAsync(timer.Token);}
                catch{try{proc.Kill();}catch{}throw;}
                await errors;
                return proc.ExitCode==0?(await output).Trim():"";
            }
            string devices=await Run("devices","-l");
            var matches=Regex.Matches(devices,@"(?m)^([A-Za-z0-9._-]{3,96})[ \t]+device[ \t]+[^\r\n]*\bmodel:V2405A\b");
            if(matches.Count!=1)return "cable";
            string serial=matches[0].Groups[1].Value;
            Task<string> Shell(string cmd)=>Run("-s",serial,"shell",cmd);
            if(await Shell("am get-current-user")!="0"||!active())return "blocked";
            const string read="cat /sdcard/Android/data/cn.neobuddy.talk/files/resume.once 2>/dev/null";
            if(await Shell(read)!=nonce)return "waiting";
            var pkg=await Shell("pm path --user 0 cn.neobuddy.talk");
            var path=Regex.Match(pkg,@"^package:(/data/app/[a-zA-Z0-9_.+=/~-]+/base\.apk)$");
            if(!path.Success)return "blocked";
            var digest=(await Shell("sha256sum "+path.Groups[1].Value)).Split(' ')[0];
            if(!Regex.IsMatch(digest,"^[a-fA-F0-9]{64}$")||!allowed.Contains(digest,StringComparer.OrdinalIgnoreCase))return "update";
            if(!active())return "blocked";
            // Recheck foreground, screen, current instance and expiry directly before launch.
            string launched=await Shell(
                "dumpsys window | grep 'mCurrentFocus=' | grep -q 'u0 cn.neobuddy.talk/cn.neobuddy.talk.Main' || exit 1; "+
                "dumpsys power | grep -q 'mWakefulness=Awake' || exit 1; "+
                "if dumpsys window policy | grep -qE 'inputRestricted=true|showing=true'; then exit 1; fi; "+
                "if dumpsys activity | grep -q 'ActiveInstrumentation.*cn.neobuddy.talk/cn.neobuddy.talk.TalkTest'; then exit 1; fi; "+
                "test \"$(" + read + ")\" = '"+nonce+"' || exit 1; "+
                "nohup am instrument -w -e session local-ptt cn.neobuddy.talk/.TalkTest </dev/null >/dev/null 2>&1 & echo starting");
            if(launched=="starting"){Program.Log("voice session start requested");return "starting";}
            return "waiting";
        }catch{return "cable";}
        finally{one.Release();}
    }
}

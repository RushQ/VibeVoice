#requires -Version 5.1
[CmdletBinding()]
param([switch]$CheckOnly,[switch]$AfterInstall)
$ErrorActionPreference='Stop'
$adb=Join-Path $PSScriptRoot 'platform-tools\adb.exe'
function Show-TalkInfo([string]$Note){
    if($CheckOnly -or $AfterInstall){Write-Output $Note;return}
    Add-Type -AssemblyName System.Windows.Forms
    [void][Windows.Forms.MessageBox]::Show($Note,'VibeVoice · 大按键','OK','Information')
}
function Invoke-VerifiedPhone {
    param([string]$Command)
    $answer=& $adb -s $script:chosen shell $Command
    if($LASTEXITCODE -ne 0){throw '与手机的调试连接已经断开。请重新接线，再试一次。'}
    return (($answer|Out-String).Trim())
}
function Get-LocalStatus {
    $s=Invoke-VerifiedPhone 'dumpsys window |grep mCurrentFocus= |head -1'
    $lock=Invoke-VerifiedPhone "dumpsys window policy |grep -E 'inputRestricted=true|showing=true' |head -1"
    $awake=Invoke-VerifiedPhone 'dumpsys power |grep mWakefulness=Awake |head -1'
    if($lock -or !$awake){return 'locked'}
    if($s -match 'u0 cn.neobuddy.talk/'){return 'talk'}
    if($s -match 'u0 com.bbk.launcher2/'){return 'home'}
    return 'other'
}
function Test-TalkRunning {
    $state=Invoke-VerifiedPhone 'dumpsys activity |grep ActiveInstrumentation.*cn.neobuddy.talk/cn.neobuddy.talk.TalkTest |head -1'
    return $state -match 'ActiveInstrumentation.+TalkTest.+procs'
}
try{
    if(!(Test-Path -LiteralPath $adb)){throw '本机缺少 Android 调试工具，请修复大键启动器。'}
    $allowed=@(Get-Content -LiteralPath (Join-Path $PSScriptRoot 'allowed-apks.txt') -Encoding ASCII)
    if(!$allowed.Count){throw '缺少本机验证记录。'}
    $rows=@(& $adb devices -l)
    if($LASTEXITCODE -ne 0){throw '无法启动本机的 Android 调试工具。'}
    $ids=@(foreach($row in $rows){
        if($row -match '^([A-Za-z0-9.:-][A-Za-z0-9._:-]*)\s+device\s+.*\bmodel:V2405A\b'){
            $Matches[1]
        }
    })
    if($ids.Count -gt 1){
        $usb=@($ids|Where-Object {$_ -notmatch ':|_adb-tls-connect'})
        if($usb.Count -eq 1){$ids=$usb}
    }
    if($ids.Count -ne 1){throw '请用数据线接入这一台 vivo X200 Pro，解锁并只授权你信任的电脑进行 USB 调试。已连接多个同型号设备时，请保留一台。'}
    $script:chosen=$ids[0]
    if((Invoke-VerifiedPhone 'getprop ro.product.manufacturer') -ine 'vivo' -or
       (Invoke-VerifiedPhone 'getprop ro.product.model') -ine 'V2405A' -or
       (Invoke-VerifiedPhone 'am get-current-user') -ne '0'){throw '当前手机型号或用户不匹配，未启动测试。'}
    $package=Invoke-VerifiedPhone 'pm path --user 0 cn.neobuddy.talk'
    if($package -notmatch '^package:(/data/app/[a-zA-Z0-9_+=/.~-]+/base\.apk)$'){throw '请先在手机主用户中安装「VibeVoice」。'}
    $apk=$Matches[1]
    $hash=((Invoke-VerifiedPhone "sha256sum $apk") -split '\s+')[0]
    if($hash -notmatch '^[a-f0-9]{64}$' -or $allowed -notcontains $hash){throw '手机上的版本还没有通过本机核对，未启动调试。'}
    $on=Test-TalkRunning
    $context=Get-LocalStatus
    if($CheckOnly){Write-Output "apk=verified active=$on context=$context";return}
    if($context -notin @('home','talk')){throw '请解锁手机，回到手机桌面或「VibeVoice」后再启动。'}
    if($on){
        if($context -eq 'home'){[void](Invoke-VerifiedPhone 'am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER -n cn.neobuddy.talk/.Main')}
        Show-TalkInfo '大键已在运行，无需重启。请在手机上使用VibeVoice。'
        return
    }
    if(!$AfterInstall -and (Invoke-VerifiedPhone 'pidof cn.neobuddy.talk 2>/dev/null |head -1')){
        Add-Type -AssemblyName System.Windows.Forms
        $question='启动按键测试会重新打开VibeVoice。请先结束正在进行的听写，未保存的内容可能丢失，已保存的历史与电脑绑定会保留。确认已处理草稿并启动吗？'
        if([Windows.Forms.MessageBox]::Show($question,'VibeVoice · 大按键','OKCancel','Question') -ne 'OK'){return}
    }
    if((Get-LocalStatus) -notin @('home','talk') -or (Test-TalkRunning)){throw '手机状态有变化，未重启应用。'}
    [void](Invoke-VerifiedPhone 'nohup am instrument -w -e session local-ptt cn.neobuddy.talk/.TalkTest </dev/null >/dev/null 2>&1 &')
    for($i=0;$i -lt 8;$i++){
        Start-Sleep -Milliseconds 620
        if((Test-TalkRunning) -and (Get-LocalStatus) -eq 'talk'){
            Show-TalkInfo '已启动大按键。请在手机上点大按键，确认本次使用的语音键。正常输入只需蓝牙。'
            return
        }
    }
    throw '没有确认大按键已就绪。请保持手机解锁，检查VibeVoice是否在前台。'
}catch{
    Show-TalkInfo $_.Exception.Message
    exit 1
}

param([switch]$CheckOnly)
$ErrorActionPreference='Stop'
$dest=Join-Path $env:LOCALAPPDATA 'RemoteBuddy\Phone\Talk'
$folders=@((Join-Path $PSScriptRoot 'platform-tools'),(Join-Path $env:LOCALAPPDATA 'Android\Sdk\platform-tools'))
if($env:ANDROID_HOME){$folders+=Join-Path $env:ANDROID_HOME 'platform-tools'}
if($env:ANDROID_SDK_ROOT){$folders+=Join-Path $env:ANDROID_SDK_ROOT 'platform-tools'}
$to=Join-Path $dest 'platform-tools'
$folders+=$to
$src=$folders|Where-Object {(Test-Path -LiteralPath "$_\adb.exe") -and (Test-Path -LiteralPath "$_\AdbWinApi.dll") -and (Test-Path -LiteralPath "$_\AdbWinUsbApi.dll")}|Select-Object -First 1
if(!$src){throw '请先安装官方 Android SDK Platform-Tools，或把 platform-tools 文件夹放在本目录中。'}
$valid=(Get-Content -LiteralPath "$PSScriptRoot\allowed-apks.txt" -Encoding ASCII|Select-Object -First 1)
if($valid -notmatch '^[0-9A-F]{64}$'){throw '安装包校验清单无效'}
if(!(Test-Path -LiteralPath "$PSScriptRoot\Start-Talk.ps1")){throw '缺少大键启动脚本。'}
if($CheckOnly){'Verified local SDK and APK allowlist';return}
if(!(Test-Path $to)){New-Item -Path $to -ItemType Directory -Force|Out-Null}
foreach($f in @('adb.exe','AdbWinApi.dll','AdbWinUsbApi.dll','NOTICE.txt','source.properties')){
    if(!(Test-Path -LiteralPath "$src\$f")){continue}
    if(Test-Path -LiteralPath "$to\$f"){
        if($f -match '\.(dll|exe)$' -and (Get-FileHash -LiteralPath "$to\$f").Hash -ne (Get-FileHash -LiteralPath "$src\$f").Hash){throw '本机有另一版本的 SDK，请先统一版本再执行。'}
    }
}
foreach($f in @('adb.exe','AdbWinApi.dll','AdbWinUsbApi.dll','NOTICE.txt','source.properties')){
    if((Test-Path -LiteralPath "$src\$f") -and !(Test-Path -LiteralPath "$to\$f")){Copy-Item -LiteralPath "$src\$f" -Destination "$to\$f"}
}
$file=Join-Path $dest 'allowed-apks.txt'
$old=@()
if(Test-Path -LiteralPath $file){$old=@(Get-Content -LiteralPath $file -Encoding ASCII)}
if($old -notcontains $valid){@($old)+@($valid)|Set-Content -LiteralPath $file -Encoding ASCII}
Copy-Item -LiteralPath "$PSScriptRoot\Start-Talk.ps1" -Destination $dest -Force
'已配置本机接线恢复。请在手机解锁后打开 VibeVoice。'

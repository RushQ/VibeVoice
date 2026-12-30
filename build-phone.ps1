param([switch]$Emulator,[switch]$CheckOnly)
. "$PSScriptRoot\android-env.ps1"
Set-Location $PSScriptRoot
$ErrorActionPreference='Stop'
function Invoke-VoiceBuildTool {
 param([string]$Tool,[string[]]$Options)
 & $Tool @Options
 if($LASTEXITCODE -ne 0){throw "Build failed at $([IO.Path]::GetFileName($Tool))"}
}
$w=Join-Path $apkroot ("v36-"+[guid]::NewGuid().ToString('N').Substring(0,8))
New-Item -ItemType Directory -Path "$w\classes","$w\dex","$w\src","$rel" -Force|Out-Null
$namespace=if($Emulator){'cn.neobuddy.lab'}else{'cn.neobuddy.talk'}
$label=if($Emulator){'对讲机实验室'}else{'VibeVoice'}
$dest=if($Emulator){"$PSScriptRoot\lab\ptt-lab.apk"}else{"$rel\VibeVoice-3.11.1.apk"}
$out="$w\Talk.apk"
foreach($f in (Get-ChildItem -LiteralPath .\mobile -File -Filter '*.java')){
 $body=[IO.File]::ReadAllText($f.FullName).Replace('package cn.neobuddy.input;',"package $namespace;")
 if($Emulator -and $f.Name -eq 'Main.java' -and (Test-Path "$PSScriptRoot\lab\Harness.java")){
    $body=$body.Replace('String release="";int version=1;final int slot, gen;', 'Link(int i){slot=i;gen=epoch;s=null;reader=null;writer=null;} String release="";int version=1;final int slot, gen;')
 }
 [IO.File]::WriteAllText("$w\src\$($f.Name)",$body)
}
$file=[IO.File]::ReadAllText("$PSScriptRoot\mobile\AndroidManifest.xml").Replace('cn.neobuddy.input',$namespace).Replace('android:label="语音上屏"',"android:label=""$label""")
if($Emulator -and (Test-Path -LiteralPath "$PSScriptRoot\lab\Harness.java")){
 [IO.File]::WriteAllText("$w\src\Harness.java",[IO.File]::ReadAllText("$PSScriptRoot\lab\Harness.java").Replace('package cn.neobuddy.input;',"package $namespace;"))
 $file=$file.Replace('android:name=".Main"','android:name=".Harness"')
}
[IO.File]::WriteAllText("$w\AndroidManifest.xml",$file)
Invoke-VoiceBuildTool "$bt\aapt.exe" @('package','-f','-M',"$w\AndroidManifest.xml",'-S',"$PSScriptRoot\mobile\res",'-I',$jar,'-F',"$w\unsigned.apk")
$files=@(Get-ChildItem -LiteralPath "$w\src" -Filter '*.java' |ForEach-Object FullName)
Invoke-VoiceBuildTool 'javac.exe' (@('-J-Duser.language=en','-encoding','UTF-8','-g:none','--release','8','-classpath',$jar,'-d',"$w\classes")+$files)
Invoke-VoiceBuildTool 'jar.exe' @('cf',"$w\classes.jar",'-C',"$w\classes",'.')
Invoke-VoiceBuildTool 'java.exe' @('-Duser.language=en','-cp',"$bt\lib\d8.jar",'com.android.tools.r8.D8','--release','--min-api','28','--lib',$jar,'--output',"$w\dex","$w\classes.jar")
Invoke-VoiceBuildTool 'jar.exe' @('uf',"$w\unsigned.apk",'-C',"$w\dex",'classes.dex')
Invoke-VoiceBuildTool "$bt\zipalign.exe" @('-f','4',"$w\unsigned.apk","$w\aligned.apk")
if($CheckOnly){return}
$secrets=Join-Path $env:LOCALAPPDATA 'VibeVoice\LocalSigning'
New-Item -ItemType Directory -Path $secrets -Force|Out-Null
$key=Join-Path $secrets 'talk.p12'
$secure=Join-Path $secrets 'key-current-user.xml'
if((Test-Path $key) -and !(Test-Path $secure)){throw 'Signing key exists without this user profile'}
if(!(Test-Path $secure)){
 $seed=[Convert]::ToBase64String([Security.Cryptography.RandomNumberGenerator]::GetBytes(36))
 $ss=ConvertTo-SecureString $seed -AsPlainText -Force
 $ss|Export-Clixml -LiteralPath $secure
 $seed=$null
}
$ss=Import-Clixml -LiteralPath $secure
$env:PTT_TEMP_SIGNING=([System.Net.NetworkCredential]::new('', $ss)).Password
try{
 if(!(Test-Path -LiteralPath $key)){
  Invoke-VoiceBuildTool 'keytool.exe' @('-genkeypair','-alias','talk','-keyalg','RSA','-keysize','3072','-validity','10000','-storetype','PKCS12','-keystore',$key,'-storepass:env','PTT_TEMP_SIGNING','-keypass:env','PTT_TEMP_SIGNING','-dname','CN=VibeVoice Local Build')
 }
 Invoke-VoiceBuildTool 'java.exe' @('-jar',"$bt\lib\apksigner.jar",'sign','--ks',$key,'--ks-key-alias','talk','--ks-pass','env:PTT_TEMP_SIGNING','--key-pass','env:PTT_TEMP_SIGNING','--v4-signing-enabled','false','--out',$out,"$w\aligned.apk")
}finally{$env:PTT_TEMP_SIGNING=$null}
Invoke-VoiceBuildTool 'java.exe' @('-jar',"$bt\lib\apksigner.jar",'verify','--verbose',$out)
$badging=& "$bt\aapt.exe" dump badging $out
if(!($badging -match "package: name='$namespace'") -or ($badging -match 'android.permission.(RECORD_AUDIO|INTERNET|READ_EXTERNAL_STORAGE|SYSTEM_ALERT_WINDOW)')){throw "Invalid package or permissions"}
Copy-Item -LiteralPath $out -Destination $dest -Force
Get-Item -LiteralPath $dest|Select-Object FullName,Length


if(!$Emulator){
 foreach($scriptFile in @('packaging\大键启动器\Setup.ps1','tools\Start-Talk.ps1')){
  $issues=$null
  $scriptPath=Join-Path $PSScriptRoot $scriptFile
  [void][System.Management.Automation.Language.Parser]::ParseFile($scriptPath,[ref]$null,[ref]$issues)
  if($issues.Count){throw "Invalid launcher script $scriptFile - $($issues[0].Message)"}
 }
 $helper=Join-Path $rel 'PC\大键启动器'
 New-Item -ItemType Directory -Path $helper -Force | Out-Null
 Copy-Item -Path "$PSScriptRoot\packaging\大键启动器\*" -Destination $helper -Force
 Copy-Item -LiteralPath "$PSScriptRoot\tools\Start-Talk.ps1" -Destination $helper -Force
 (Get-FileHash -Algorithm SHA256 -LiteralPath $dest).Hash | Set-Content -LiteralPath "$helper\allowed-apks.txt" -Encoding ASCII
}

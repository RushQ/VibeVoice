param([switch]$Tray)
$ErrorActionPreference='Stop'
$root=Join-Path $env:LOCALAPPDATA 'RemoteBuddy\Phone'
$version=(Get-FileHash -LiteralPath "$PSScriptRoot\RemoteBuddy.Phone.exe").Hash
$dest=Join-Path $root ('bin-'+$version.Substring(0,10))
$exe=Join-Path $dest 'RemoteBuddy.Phone.exe'
$active=@(Get-Process -Name RemoteBuddy.Phone -ErrorAction SilentlyContinue)
if($active.Count -gt 0 -and $active[0].Path -ne $exe){
 if($active.Count -ne 1 -or !$active[0].Path.StartsWith($root+'\bin-',[StringComparison]::OrdinalIgnoreCase)){throw 'Unexpected receiver process'}
 $stopper=Start-Process -FilePath $active[0].Path -ArgumentList '--exit' -WindowStyle Hidden -PassThru -Wait
 if(!$active[0].WaitForExit(7000)){throw 'Receiver busy'}
 $active=@()
}
New-Item -Path $dest -ItemType Directory -Force|Out-Null
foreach($name in @('RemoteBuddy.Phone.exe','licenses','LICENSE','THIRD_PARTY_NOTICES.md','README.md')){
 $src=Join-Path $PSScriptRoot $name
 if(Test-Path -LiteralPath $src){
   if($name -eq 'RemoteBuddy.Phone.exe' -and $active.Count -gt 0){continue}
   Copy-Item -LiteralPath $src -Destination $dest -Recurse -Force
 }
}
if((Get-FileHash -LiteralPath $exe).Hash -ne $version){throw 'Copy mismatch'}
$shell=New-Object -ComObject WScript.Shell
foreach($dir in @('Startup','DesktopDirectory','Programs')){
  $folder=[Environment]::GetFolderPath($dir)
  if(!$folder){continue}
  $path=Join-Path $folder '语音上屏.lnk'
  $s=$shell.CreateShortCut($path)
  if((Test-Path -LiteralPath $path) -and !$s.TargetPath.StartsWith($root+'\bin-',[StringComparison]::OrdinalIgnoreCase)){throw 'Another shortcut has this name'}
  $s.TargetPath=$exe;$s.WorkingDirectory=$dest;$s.IconLocation=$exe+',0'
  $s.Description='语音上屏 · 电脑接收端'
  if($dir -eq 'Startup'){$s.Arguments='--tray'}else{$s.Arguments=''}
  $s.Save()
  if($shell.CreateShortcut($path).TargetPath -ne $exe){throw 'Shortcut verification failed'}
}
if(!$active.Count -or !$Tray){
 if($Tray){Start-Process -FilePath $exe -ArgumentList '--tray' -WindowStyle Hidden -WorkingDirectory $dest}
 else{Start-Process -FilePath $exe -WorkingDirectory $dest}
}
Write-Output $exe
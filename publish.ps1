#requires -Version 7.0
. "$PSScriptRoot\env.ps1"
Set-Location -LiteralPath "$PSScriptRoot\base"
New-Item -ItemType Directory -Force -Path "$PSScriptRoot\build","$rel\PC" | Out-Null
dotnet restore $proj -r win-x64 -p:PublishSingleFile=true -p:NuGetAudit=false
if($LASTEXITCODE){throw 'restore failed'}
dotnet publish $proj --no-restore -c Release -r win-x64 --self-contained true -o "$rel\PC" -p:PublishSingleFile=true -p:EnableCompressionInSingleFile=true -p:IncludeNativeLibrariesForSelfExtract=true -p:DebugType=None -p:DebugSymbols=false -p:NuGetAudit=false *> "$PSScriptRoot\build\publish.log"
Set-Location -LiteralPath $PSScriptRoot
if($LASTEXITCODE){Get-Content .\build\publish.log -Tail 12;throw 'publish error'}
Get-Content .\build\publish.log -Tail 4
$exe="$rel\PC\RemoteBuddy.Phone.exe"
$testdir=Join-Path $PSScriptRoot ('build\qa-'+(Get-Date -Format yyyyMMddHHmmss))
New-Item -ItemType Directory -Path $testdir -Force|Out-Null
foreach($test in @('--check','--preview')){
 $proc=Start-Process -FilePath $exe -ArgumentList $test -WorkingDirectory $testdir -PassThru -WindowStyle Hidden
 if(!$proc.WaitForExit(12000) -or $proc.ExitCode){throw "failed $test"}
}
Copy-Item -LiteralPath "$testdir\phone-test.txt" -Destination "$rel\phone-test.txt" -Force
Get-Content -LiteralPath "$rel\phone-test.txt" -Tail 8
if(!(Get-Content -LiteralPath "$rel\phone-test.txt" -Tail 1).StartsWith('PASS ALL')){throw 'test'}
if(Test-Path "$testdir\desktop-render-error.txt"){Get-Content "$testdir\desktop-render-error.txt"; throw 'preview'}
Copy-Item -LiteralPath "$testdir\Desktop-preview.png" -Destination "$rel\Desktop-preview.png" -Force
Get-Item $exe |Select-Object Name,Length,LastWriteTime

Copy-Item -LiteralPath '.\packaging\Install.cmd','.\packaging\Install.ps1','.\LICENSE','.\THIRD_PARTY_NOTICES.md','.\README.md' -Destination "$rel\PC" -Force
Copy-Item -LiteralPath '.\base\licenses' -Destination "$rel\PC" -Recurse -Force

$assets=Get-Content -LiteralPath "$pc\obj\project.assets.json" -Raw | ConvertFrom-Json -AsHashtable
foreach($runtime in @('Microsoft.NETCore.App.Runtime.win-x64','Microsoft.WindowsDesktop.App.Runtime.win-x64')){
 $version=$assets.project.frameworks.Values.downloadDependencies | Where-Object name -eq $runtime | Select-Object -First 1
 if(!$version){throw "Missing runtime dependency: $runtime"}
 $ver=([string]$version.version).Trim('[',']').Split(',')[0].Trim()
 $pack=foreach($folder in $assets.packageFolders.Keys){
   $path=Join-Path $folder "$runtime\$ver"
   if(Test-Path $path){$path;break}
 }
 if(!$pack){throw "Missing runtime pack: $runtime"}
 $target=New-Item -Path "$rel\PC\licenses\dotnet\$runtime\$ver" -ItemType Directory -Force
 Get-ChildItem -LiteralPath $pack -File | Where-Object Name -Match '^(LICENSE|THIRD-PARTY-NOTICES)' | Copy-Item -Destination $target.FullName -Force
}

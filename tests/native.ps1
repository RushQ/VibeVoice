#requires -Version 7.0
$root=Split-Path $PSScriptRoot
. "$root\env.ps1"
$test=Join-Path $root 'tests\Native39'
$out=Join-Path $root ('build\controls-'+[guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Force -Path $out | Out-Null
Push-Location "$root\base"
try {
 dotnet build "$test\Native.csproj" -c Release -o "$out" -p:NuGetAudit=false
 if($LASTEXITCODE){throw 'Build the receiver first using publish.ps1'}
 $process=Start-Process "$out\Native39.exe" -WorkingDirectory $out -WindowStyle Hidden -PassThru
 if(!$process.WaitForExit(18000) -or $process.ExitCode){throw 'Control test failed'}
 $result=Get-Content -LiteralPath "$out\controls-test.txt"
 $result
 if($result[-1] -notmatch '^PASS NATIVE CONTROLS 7$'){throw 'Native checks failed'}
} finally {Pop-Location}

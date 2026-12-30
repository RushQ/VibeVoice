$ErrorActionPreference='Stop'
$root=Resolve-Path "$PSScriptRoot\..\.."
. "$root\android-env.ps1"
Set-Location -LiteralPath $PSScriptRoot
python.exe -X utf8 .\deps.py > $null
if($LASTEXITCODE){throw 'Robolectric dependencies'}
$workDir=Join-Path $root ('build\test-'+[guid]::NewGuid().ToString('N').Substring(0,7))
New-Item -ItemType Directory -Path "$workDir\classes" -Force|Out-Null
$files=@()
foreach($f in (Get-ChildItem -LiteralPath "$root\mobile" -Filter '*.java')){
  $body=[IO.File]::ReadAllText($f.FullName)
  if($f.Name -eq 'Main.java'){
    $body=$body.Replace('String release="";int version=1;final int slot, gen;', 'Link(int i){slot=i;gen=epoch;s=null;reader=null;writer=null;} String release="";int version=1;final int slot, gen;')
  }
  $file=Join-Path $workDir $f.Name
  [IO.File]::WriteAllText($file,$body)
  $files+=$file
}
javac.exe "-J-Duser.language=en" -encoding UTF-8 -cp "$jar;deps\*" -d "$workDir\classes" @files .\Smoke.java
if($LASTEXITCODE){throw "test sources"}
java.exe -Xmx1550m "-Dfile.encoding=UTF-8" "-Drobolectric.offline=true" "-Drobolectric.dependency.dir=$PSScriptRoot\deps" -cp "$workDir\classes;deps\*" org.junit.runner.JUnitCore cn.neobuddy.input.Smoke
if($LASTEXITCODE){throw "Android tests"}

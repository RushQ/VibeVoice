$ErrorActionPreference='Stop'
$dev=if($env:VOICE_DOTNET_TOOLS){$env:VOICE_DOTNET_TOOLS}else{Join-Path $PSScriptRoot 'toolchains\windows'}
if(Test-Path "$dev\sdk\dotnet.exe"){
 $env:DOTNET_ROOT="$dev\sdk"
 $env:NUGET_PACKAGES="$dev\packages"
}
$env:DOTNET_CLI_HOME="$PSScriptRoot\build\cli"
$env:DOTNET_CLI_TELEMETRY_OPTOUT='1'
$env:DOTNET_NOLOGO='1'
if($env:DOTNET_ROOT){$env:PATH="$env:DOTNET_ROOT;$env:PATH"}
$env:PYTHONUTF8='1'
$pc="$PSScriptRoot\base\src\RemoteBuddy.Phone"
$proj="$pc\RemoteBuddy.Phone.csproj"
$rel="$PSScriptRoot\dist"

param(
    [string]$OutExe = (Join-Path $PSScriptRoot "SmartDroneHubBridge.exe"),
    [string]$FrontendOut = (Join-Path $PSScriptRoot "..\..\SmartDroneInspection-frontend\public\downloads\SmartDroneHubBridge.exe"),
    [switch]$SyncFrontend
)

$ErrorActionPreference = "Stop"
$csc = "C:\Windows\Microsoft.NET\Framework64\v4.0.30319\csc.exe"
if (-not (Test-Path $csc)) {
    throw "Missing .NET Framework 4.x compiler at $csc"
}

$src = Join-Path $PSScriptRoot "SmartDroneHubBridge.cs"
$outDir = Split-Path -Parent $OutExe
if ($outDir -and -not (Test-Path $outDir)) {
    New-Item -ItemType Directory -Path $outDir -Force | Out-Null
}

& $csc /nologo /optimize+ /target:winexe /platform:anycpu `
    /r:System.dll `
    /r:System.Drawing.dll `
    /r:System.Windows.Forms.dll `
    /r:System.Net.Http.dll `
    /out:"$OutExe" "$src"

if ($LASTEXITCODE -ne 0) {
    throw "Compilation failed with exit code $LASTEXITCODE"
}

$selfTest = Start-Process -FilePath $OutExe -ArgumentList "--self-test" -Wait -PassThru -NoNewWindow
if ($selfTest.ExitCode -ne 0) {
    throw "Self-test failed with exit code $($selfTest.ExitCode)"
}

if ($SyncFrontend) {
    $feDir = Split-Path -Parent $FrontendOut
    if (-not (Test-Path $feDir)) {
        New-Item -ItemType Directory -Path $feDir -Force | Out-Null
    }
    Copy-Item -Path $OutExe -Destination $FrontendOut -Force
    Write-Output "Synced $FrontendOut"
}

Get-Item $OutExe | Select-Object FullName, Length

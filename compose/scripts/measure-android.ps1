# Run against the local synthetic fixture on a disposable Android emulator only.
param([Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial)
$ErrorActionPreference='Stop'
$adb=Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
$package='ru.dndshare.preview.smoke'
function Invoke-FixtureDevice {
    & $adb -s $Serial @args
    if ($LASTEXITCODE) {throw "adb failed ($LASTEXITCODE)"}
}
function Read-FixtureFrameStats {
    Invoke-FixtureDevice shell dumpsys gfxinfo $package |
        Select-String 'Total frames rendered|^Janky frames:|^50th percentile|^90th percentile|^95th percentile|^99th percentile' |
        ForEach-Object { $_.Line }
}
if ((Invoke-FixtureDevice shell getprop ro.kernel.qemu).Trim() -ne '1') {throw 'Expected emulator'}
if (!(Invoke-FixtureDevice reverse --list | Select-String 'tcp:18645 tcp:18645')) {throw 'Missing fixture reverse'}
$size=(Invoke-FixtureDevice shell wm size | Select-Object -Last 1)
$density=(Invoke-FixtureDevice shell wm density | Select-Object -Last 1)
if ($size -notmatch '390x915$' -or $density -notmatch '160$') {throw 'Expected 390x915 mdpi'}
$output=Join-Path $PSScriptRoot '../build'
New-Item $output -ItemType Directory -Force | Out-Null
$launches=1..4 | ForEach-Object {
    $launch=Invoke-FixtureDevice shell am start -S -W -n "$package/ru.dndshare.preview.MainActivity"
    if (!($launch -match 'Status: ok')) {throw 'Launch failed'}
    Start-Sleep -Seconds 4
    $launch | Where-Object { $_ -match 'TotalTime|LaunchState' }
    Invoke-FixtureDevice shell dumpsys meminfo $package | Where-Object { $_ -match 'TOTAL PSS' }
}
function Save-FixtureScreen([string]$Name) {
    Invoke-FixtureDevice shell screencap -p /data/local/tmp/dnd-measure.png
    Invoke-FixtureDevice pull /data/local/tmp/dnd-measure.png "$output/$Name.png" | Out-Null
}
Save-FixtureScreen 'launch'
Invoke-FixtureDevice shell input tap 193 385
Start-Sleep -Seconds 4
Save-FixtureScreen 'sheet-start'
function Measure-FixtureSwipe([string]$Label,[string]$Swipe) {
    Invoke-FixtureDevice shell dumpsys gfxinfo $package reset | Out-Null
    Invoke-FixtureDevice shell $Swipe
    Start-Sleep -Milliseconds 850
    $Label
    Read-FixtureFrameStats
    Save-FixtureScreen $Label
}
$forward='input swipe 345 512 46 512 350'
$back='input swipe 46 512 345 512 350'
$tabs=@(
    Measure-FixtureSwipe 'first' $forward
    Measure-FixtureSwipe 'back' $back
    Measure-FixtureSwipe 'repeat' $forward
    Measure-FixtureSwipe 'return' $back
)
Invoke-FixtureDevice shell dumpsys gfxinfo $package reset | Out-Null
Invoke-FixtureDevice shell 'input swipe 185 756 185 280 380; sleep 1'
$scroll=Read-FixtureFrameStats
Save-FixtureScreen 'sheet-scrolled'
if ((Get-FileHash "$output/sheet-start.png").Hash -eq (Get-FileHash "$output/sheet-scrolled.png").Hash) {
    throw 'Screen unchanged. Verify viewport and fixture.'
}
@($launches;'Tabs';$tabs;'Scroll';$scroll) | Tee-Object -FilePath "$output/android-measurements.txt"

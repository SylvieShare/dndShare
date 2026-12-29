# Only an isolated smoke installation on a disposable Android emulator.
param([Parameter(Mandatory)][ValidatePattern('^emulator-[0-9]+$')][string]$Serial,
      [ValidateSet('Sheet','Snapshot','Creation')][string]$Scenario='Sheet')
$ErrorActionPreference = 'Stop'
$adb = Join-Path $env:ANDROID_HOME 'platform-tools/adb.exe'
$package = 'ru.dndshare.preview.smoke'
$runner = "$package.test/androidx.test.runner.AndroidJUnitRunner"
$test = "ru.dndshare.preview.${Scenario}RestartTest"
$packet = "files/$($Scenario.ToLowerInvariant())-restart.packet"
function Invoke-RestartFixture {
    & $adb -s $Serial @args
    if ($LASTEXITCODE) { throw 'Android fixture command failed' }
}
if ((Invoke-RestartFixture shell getprop ro.kernel.qemu).Trim() -ne '1') { throw 'Expected an emulator' }
if (!(Invoke-RestartFixture shell pm list instrumentation | Select-String -SimpleMatch "$runner (target=$package)")) {
    throw 'Install both smoke APKs before running the process-stop check'
}
function Test-InterruptedPacket {
    & $adb -s $Serial shell run-as $package test -s $packet 2>$null
    return $LASTEXITCODE -eq 0
}
if (Test-InterruptedPacket) { throw 'A prior interrupted packet is still present. Use a fresh fixture.' }
Invoke-RestartFixture shell am instrument -e class $test -e phase hold $runner
$deadline = (Get-Date).AddSeconds(60)
while (!(Test-InterruptedPacket)) {
    if ((Get-Date) -gt $deadline) { throw 'The simulated server did not receive a packet' }
    Start-Sleep -Milliseconds 400
}
$process = Invoke-RestartFixture shell pidof $package
if (!$process) { throw 'The fixture stopped before the test could interrupt it' }
Write-Output "Interrupting smoke process $process while the simulated reply is pending"
Invoke-RestartFixture shell am force-stop $package
& $adb -s $Serial shell pidof $package
if ($LASTEXITCODE -eq 0) { throw 'Smoke process did not stop' }
$result = Invoke-RestartFixture shell am instrument -w -e class $test -e phase resume $runner
$result
if (!($result -match 'OK \(1 test\)')) { throw 'Replay or receipt verification failed' }
if (Test-InterruptedPacket) { throw 'The fixture did not finish replay' }

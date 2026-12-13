$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'queue.ps1')
. (Join-Path $PSScriptRoot 'android.ps1')

function Invoke-PublisherFixture {
    if($args.Count -ne 6 -or $args[0] -ne '-I' -or $args[2] -ne 'dndshare' -or
       $args[4] -ne '--sha256' -or $args[5] -ne (Get-FileHash -LiteralPath $args[3]).Hash){
        throw 'Unexpected publisher arguments'
    }
    $script:count++
    $global:LASTEXITCODE=0
}
$count=0
$root = Join-Path ([IO.Path]::GetTempPath()) ('dndshare-publish-' + [guid]::NewGuid().ToString('N'))
$directory = Join-Path $root 'android'
$oldPublisher = $env:ADMINSHARE_PUBLISHER
$oldPython = $env:ADMINSHARE_PYTHON
try {
    New-Item -ItemType Directory -Path $directory -Force | Out-Null
    $env:ADMINSHARE_PUBLISHER = $PSCommandPath
    $env:ADMINSHARE_PYTHON = 'Invoke-PublisherFixture'
    $apk = Join-Path $directory 'dndshare.apk'
    [IO.File]::WriteAllText($apk,'fixture')
    $commit = 'f' * 40
    $receipt = @{commitSha=$commit; android=@{file='dndshare.apk'; sha256=(Get-FileHash $apk).Hash.ToLowerInvariant()}}
    Write-ReleaseJson (Join-Path $directory 'release.json') $receipt
    Publish-ReleaseAndroid $root $commit
    foreach($case in @('wrong-commit','changed-file')){
        $expected = 'e' * 40
        if($case -eq 'changed-file'){
            [IO.File]::WriteAllText($apk,'changed')
            $expected = $commit
        }
        try {
            Publish-ReleaseAndroid $root $expected
            throw "Unexpected acceptance: $case"
        } catch {
            if($_.Exception.Message -notlike 'Prepared Android receipt*'){throw}
        }
    }
    if($count -ne 1){throw 'Expected one successful upload'}
    Write-Host 'Android publisher verified immutable release input.'
} finally {
    $env:ADMINSHARE_PUBLISHER = $oldPublisher
    $env:ADMINSHARE_PYTHON = $oldPython
    if([IO.Path]::GetDirectoryName([IO.Path]::GetFullPath($root)) -eq [IO.Path]::GetTempPath().TrimEnd('\','/') -and
       [IO.Path]::GetFileName($root) -match '^dndshare-publish-[0-9a-f]{32}$'){
        Remove-Item -LiteralPath $root -Recurse -Force
    }
}

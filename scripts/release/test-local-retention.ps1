$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'queue.ps1')
. (Join-Path $PSScriptRoot 'artifacts.ps1')
. (Join-Path $PSScriptRoot 'local-retention.ps1')
function Assert-Refused([scriptblock]$Action, [string]$Reason) {
    try { & $Action } catch { if ($_.Exception.Message -like "*$Reason*") { return }; throw }
    throw "Expected refusal: $Reason"
}
$parent = [IO.Path]::GetFullPath([IO.Path]::GetTempPath())
$root = Join-Path $parent ('dnd-retention-test-'+[guid]::NewGuid().ToString('N'))
$repo = Join-Path $root 'dndshare'
$releases = Join-Path $repo 'build\releases'
New-Item -ItemType Directory -Path $releases -Force | Out-Null
$done = $false
try {
    git init -q $repo
    'example' | Set-Content (Join-Path $repo 'example.txt')
    git -C $repo add -- example.txt
    git -C $repo -c user.email=test@example.invalid -c user.name=Fixture -c commit.gpgSign=false commit -qm fixture
    $sha = git -C $repo rev-parse HEAD
    git -C $repo update-ref refs/remotes/origin/main $sha
    $dir = Join-Path $releases $sha
    $source = Join-Path $dir 'source'
    git -C $repo worktree add --quiet --detach $source $sha
    git -C $repo worktree lock --reason 'Immutable release source' $source
    New-Item -ItemType Directory -Path "$dir\web","$dir\frontend" | Out-Null
    'test' | Set-Content "$dir\web\release.tar.gz"
    'html' | Set-Content "$dir\frontend\index.html"
    Write-ReleaseJson "$dir\artifact.json" @{schema=1;commitSha=$sha;sourceCheckout=$source;
        archiveSha256=(Get-FileHash "$dir\web\release.tar.gz").Hash;frontendFiles=(Get-ReleaseFileHashes "$dir\frontend")}
    $ids=@($sha)
    for ($i=1;$i -le 8;$i++) {
        $id=$i.ToString('x40')
        $ids+=$id
        New-Item -ItemType Directory -Path "$releases\$id"|Out-Null
        Write-ReleaseJson "$releases\$id\artifact.json" @{commitSha=$id}
    }
    $finished = [DateTime]::new(2026,12,31,9,0,0,[DateTimeKind]::Utc)
    for($i=0;$i -lt 8;$i++) {
        $id=$ids[$i]
        Write-ReleaseJson "$releases\$id\publication-test.json" @{action='publish';commit=$id;actualCommit=$id;
            status='published';finishedUtc=$finished.AddMinutes($i).ToString('O')}
    }
    $slots=@{activeCommit=$ids[1];previousCommit=$ids[2]}
    $culture=[Globalization.CultureInfo]::CurrentCulture
    try {
        [Globalization.CultureInfo]::CurrentCulture=[Globalization.CultureInfo]::GetCultureInfo('ru-RU')
        $plan=@(Get-LocalReleaseCandidates $releases $slots)
    } finally { [Globalization.CultureInfo]::CurrentCulture=$culture }
    if($plan.Count -ne 1 -or $plan[0].Commit -ne $sha){throw 'Slot, latest five or pending build lost'}
    if($plan[0].Published -ne $finished){throw 'Receipt timestamp changed'}
    Assert-Refused {Get-LocalReleaseCandidates $releases @{}} 'Both server slots'
    Assert-Refused {Remove-LocalReleaseCopy $repo '..\outside' -Apply} 'Invalid release ID'
    'extra' | Set-Content "$source\extra.txt"
    Assert-Refused {Remove-LocalReleaseCopy $repo $sha -Apply} 'Dirty checkout'
    Remove-Item -LiteralPath "$source\extra.txt"
    'hold' | Set-Content "$dir\web\extra.txt"
    Assert-Refused {Remove-LocalReleaseCopy $repo $sha -Apply} 'Unknown output'
    Remove-Item -LiteralPath "$dir\web\extra.txt"
    $external = Join-Path $root 'outside'
    New-Item -ItemType Directory -Path $external | Out-Null
    'retain' | Set-Content "$external\keep"
    $link=New-Item -ItemType Junction -Path "$dir\web\site" -Target $external
    Assert-Refused {Remove-LocalReleaseCopy $repo $sha -Apply} 'Unexpected link'
    [IO.Directory]::Delete($link.FullName)
    if((Get-Content "$external\keep") -ne 'retain'){throw 'Followed a link'}
    if((Remove-LocalReleaseCopy $repo $sha) -ne 'eligible' -or !(Test-Path $source)){throw 'Invalid dry run'}
    if((Remove-LocalReleaseCopy $repo $sha -Apply) -ne 'retired'){throw 'Removal failed'}
    if((Test-Path $source) -or (Test-Path "$dir\web") -or (Test-Path "$dir\frontend") -or
       !(Test-Path "$dir\publication-test.json") -or !(Test-Path "$repo\example.txt")){throw 'Wrong retention scope'}
    $done=$true
    Write-Host 'Local retention safety checks passed'
} finally {
    if($done -and [IO.Path]::GetDirectoryName($root) -eq $parent.TrimEnd('\') -and
        (Split-Path -Leaf $root) -match '^dnd-retention-test-[0-9a-f]{32}$') {
        Remove-Item -LiteralPath $root -Force -Recurse
    } else {Write-Host "Fixture path: $root"}
}

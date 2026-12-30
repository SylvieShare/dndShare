param([Parameter(Mandatory)][string]$PublishedApk,[switch]$Apply)
$ErrorActionPreference='Stop'
. (Join-Path $PSScriptRoot 'local-retention.ps1')
$repo = (Resolve-Path (Join-Path $PSScriptRoot '..\..')).Path
$common = git -C $repo rev-parse --path-format=absolute --git-common-dir
if ($LASTEXITCODE -or !$common) { throw 'No Git repository' }
$primary = Split-Path -Parent ([IO.Path]::GetFullPath($common))
if ((Split-Path -Leaf $primary) -ne 'dndshare') { throw 'Unexpected repository' }
$build = Join-Path $primary 'build'
Assert-LocalReleasePath $build
$tools = Join-Path $env:ANDROID_HOME 'build-tools\37.0.0'
function Read-PreviewPackage([string]$File) {
    $package = & "$tools\aapt.exe" dump badging $File | Select-String '^package: '
    if ($LASTEXITCODE -or !$package -or $package.Line -notmatch "^package: name='ru\.dndshare\.preview' versionCode='([0-9]+)' versionName='([0-9]+\.[0-9]+\.[0-9]+)'") {
        throw 'Not a signed Preview candidate'
    }
    $code = [int]$Matches[1]
    $version = $Matches[2]
    # Java writes runtime notices to stderr even for valid signatures.
    $ErrorActionPreference='Continue'
    $signature = & "$tools\apksigner.bat" verify --print-certs $File 2>&1 | Select-String '^(Signer #1|V[1-4] Signer:) certificate SHA-256 digest: '
    $ErrorActionPreference='Stop'
    if ($LASTEXITCODE -or !$signature -or $signature.Line -notmatch 'digest: ([0-9a-f]{64})$') { throw 'Unverified APK' }
    return @{code=$code;version=$version;signer=$Matches[1]}
}
$published = Read-PreviewPackage (Resolve-Path -LiteralPath $PublishedApk).Path
$candidates = foreach ($dir in Get-ChildItem -LiteralPath $build -Directory -Filter 'android*') {
    if ($dir.Name -cnotmatch '^android[0-9]+$' -or ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint)) { continue }
    foreach ($apk in Get-ChildItem -LiteralPath $dir.FullName -File -Filter 'DnDShare-Preview-*.apk') {
        if ($apk.Name -cnotmatch '^DnDShare-Preview-([0-9]+\.[0-9]+\.[0-9]+)\.apk$' -or ($apk.Attributes -band [IO.FileAttributes]::ReparsePoint)) { continue }
        $version = [version]$Matches[1]
        if ($version -le [version]$published.version) { [pscustomobject]@{Version=$version;File=$apk.FullName} }
    }
}
$keep = @($candidates.Version | Sort-Object -Descending -Unique | Select-Object -First 5)
foreach ($candidate in $candidates) {
    if ($candidate.Version -in $keep -or $candidate.Version -ge [version]$published.version) { continue }
    $file = $candidate.File
    try {
        $folder = Split-Path -Parent $file
        Assert-LocalReleasePath $folder
        if ((Split-Path -Parent $folder) -ne $build -or (Split-Path -Leaf $folder) -notmatch '^android[0-9]+$') { throw 'Outside Preview cache' }
        $digest = (Get-FileHash -LiteralPath $file).Hash
        $meta = Read-PreviewPackage $file
        if ($meta.signer -ne $published.signer -or $meta.code -ge $published.code -or $meta.version -ne $candidate.Version.ToString()) { throw 'Unrelated package' }
        if ($Apply) {
            Assert-LocalReleasePath $folder
            if ((Get-Item -LiteralPath $file).Attributes -band [IO.FileAttributes]::ReparsePoint -or (Get-FileHash -LiteralPath $file).Hash -ne $digest) { throw 'Changed package' }
            Remove-Item -LiteralPath $file -ErrorAction Stop
        }
        Write-Host "Preview retention apply=$Apply $file $digest"
    } catch { Write-Warning "Keeping $file - $($_.Exception.Message)" }
}

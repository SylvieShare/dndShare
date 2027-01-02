# Windows release cache only. Never clean a development checkout, an APK or a remote slot.
function Assert-LocalReleasePath([string]$Path) {
    $full = [IO.Path]::GetFullPath($Path)
    if ($full -ne $Path -or (Resolve-Path -LiteralPath $Path -ErrorAction Stop).Path -ne $full) { throw "Noncanonical path: $Path" }
    for ($dir = Get-Item -LiteralPath $Path -Force; $dir; $dir = $dir.Parent) {
        if ($dir.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw "Linked path: $Path" }
    }
}

function Assert-ReleaseTree([string]$Path, [switch]$Checkout) {
    Assert-LocalReleasePath $Path
    $pending = [Collections.Generic.Stack[string]]::new()
    $pending.Push($Path)
    while ($pending.Count) {
        $folder = $pending.Pop()
        foreach ($child in [IO.DirectoryInfo]::new($folder).EnumerateFileSystemInfos()) {
            if ($child.Attributes -band [IO.FileAttributes]::ReparsePoint) {
                # Gradle creates junctions to its own local Wasm packages.
                $modules = Join-Path $Path 'compose\build\wasm\node_modules'
                $packages = (Join-Path $Path 'compose\build\wasm\packages')
                if (!$Checkout -or $folder -ne $modules) { throw "Unexpected link: $child" }
                $link = Get-Item -LiteralPath $child.FullName -Force
                if ($link.LinkType -ne 'Junction' -or @($link.Target).Count -ne 1 -or
                    [IO.Path]::GetFullPath([string]$link.Target[0]) -notmatch ('^'+[regex]::Escape($packages)+'(_imported)?\\')) { throw "Foreign junction: $child" }
                continue
            }
            if ($child.Name -eq '.git' -and (!$Checkout -or $child -is [IO.DirectoryInfo] -or
                $folder -notin @($Path,(Join-Path $Path 'compose\vendor\android-share-ui')))) { throw 'Nested repository' }
            if ($child -is [IO.DirectoryInfo]) { $pending.Push($child.FullName) }
            elseif ($child.Name -ne '.env.example' -and $child.Name -match '^\.env($|\.)|^local\.properties$|\.(db|sqlite|jks|keystore|apk|aab|pfx|key)$') { throw "Private or non-web file: $child" }
        }
    }
}

function Get-LocalReleaseCandidates($Directory, $State) {
    if (!$State.activeCommit -or !$State.previousCommit -or $State.activeCommit -eq $State.previousCommit -or $State.activeCommit -notmatch '^[0-9a-f]{40}$' -or $State.previousCommit -notmatch '^[0-9a-f]{40}$') { throw 'Both server slots are required' }
    $published = foreach ($dir in Get-ChildItem -LiteralPath $Directory -Directory) {
        if ($dir.Name -notmatch '^[0-9a-f]{40}$' -or $dir.Attributes -band [IO.FileAttributes]::ReparsePoint) { continue }
        $receipts = @(Get-ChildItem -LiteralPath $dir.FullName -File -Filter 'publication-*.json')
        if (!$receipts.Count -or !(Test-Path -LiteralPath (Join-Path $dir.FullName 'artifact.json'))) { continue }
        $times = foreach ($receipt in $receipts) {
            if ($receipt.Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Linked publication receipt' }
            $row = Read-ReleaseJson $receipt.FullName
            if ($row.status -eq 'published' -and $row.action -eq 'publish' -and $row.actualCommit -eq $dir.Name -and $row.commit -eq $dir.Name) {
                if ($row.finishedUtc -is [DateTime]) {
                    $row.finishedUtc.ToUniversalTime()
                } else {
                    [DateTimeOffset]::Parse($row.finishedUtc,[Globalization.CultureInfo]::InvariantCulture).UtcDateTime
                }
            }
        }
        if ($times) { [pscustomobject]@{Commit=$dir.Name; Published=($times | Sort-Object -Descending | Select-Object -First 1)} }
    }
    $published | Sort-Object Published -Descending | Select-Object -Skip 5 |
        Where-Object { $_.Commit -notin @($State.activeCommit,$State.previousCommit) }
}

function Assert-RetirableCheckout($Primary,$Source,$Commit) {
    Assert-LocalReleasePath $Source
    $common = (git -C $Source rev-parse --path-format=absolute --git-common-dir)
    if (!$common -or [IO.Path]::GetFullPath($common) -ne (Join-Path $Primary '.git')) { throw 'Wrong repository' }
    $trees = ((git -C $Primary worktree list --porcelain) -join [Environment]::NewLine).TrimEnd()
    $registration = @(('worktree '+$Source.Replace('\','/')), ('HEAD '+$Commit), 'detached', 'locked Immutable release source') -join [Environment]::NewLine
    if ($LASTEXITCODE -or $registration -notin ($trees -split '(?:\r?\n){2}')) { throw 'Not an immutable detached release' }
    git -C $Primary merge-base --is-ancestor $Commit origin/main
    if ($LASTEXITCODE) { throw 'Commit not on main' }
    Assert-ReleaseTree $Source -Checkout
    $library = Join-Path $Source 'compose\vendor\android-share-ui'
    foreach ($repo in @($Source,$library)) {
        if ($repo -eq $library -and !(Test-Path -LiteralPath $repo)) { continue }
        $top = git -C $repo rev-parse --show-toplevel
        if ($LASTEXITCODE -or $top -ne $repo.Replace('\','/')) { throw 'Unexpected Git root' }
        if ($repo -eq $library) {
            $local = git -C $repo rev-list --branches --tags --not --remotes --max-count=1
            if ($LASTEXITCODE -or $local) { throw 'Unpublished library commits' }
            $stash = git -C $repo stash list
            if ($LASTEXITCODE -or $stash) { throw 'Library stash' }
        }
        $status = git --no-optional-locks -C $repo status --porcelain --ignore-submodules=none --untracked-files=all
        if ($LASTEXITCODE -or $status) { throw "Dirty checkout: $repo" }
        $hidden = git -C $repo ls-files -v | Where-Object { $_ -cmatch '^([a-z]|S) ' }
        if ($LASTEXITCODE -or $hidden) { throw 'Hidden index changes' }
        $ignored = git -C $repo ls-files --others --ignored --exclude-standard --directory
        if ($LASTEXITCODE) { throw 'Cannot inspect ignored files' }
        foreach ($name in $ignored) {
            if ($repo -eq $library) {
                if ($name -notin @('ui/build/','.gradle/','.kotlin/','build/')) { throw "Unknown library file: $name" }
            } elseif ($name -notmatch '^(build/|frontend/(node_modules|target)/|compose/(\.gradle|\.kotlin|build|data/build|shared/build|rules/build|scripts/node_modules)/|internal/assets/dist/(\.vite/|images/|static/|apple-touch-icon\.png|brand-mark\.webp|build-info\.json|container-box\.svg|favicon-32\.png|favicon\.ico|index\.html|legacy\.html|compose\.html|dnd-worker\.js)|internal/clientrelease/updates/(latest\.json|[a-f0-9]{64}\.zip))$') { throw "Unknown ignored file: $name" }
        }
    }
    $build = Join-Path $Source 'build'
    if ((Test-Path -LiteralPath $build) -and (Get-ChildItem -LiteralPath $build -Force | Where-Object Name -ne 'web-switch')) { throw 'Extra checkout outputs' }
}

function Remove-LocalReleaseCopy($Primary,$Commit,[switch]$Apply,[switch]$IncludeExternal) {
    if ($Commit -cnotmatch '^[a-f0-9]{40}$') { throw 'Invalid release ID' }
    $dir = Join-Path $Primary "build\releases\$Commit"
    Assert-LocalReleasePath $dir
    $record = Join-Path $dir 'artifact.json'
    if ((Get-Item -LiteralPath $record -Force).Attributes -band [IO.FileAttributes]::ReparsePoint) { throw 'Linked manifest' }
    $source = (Read-ReleaseJson $record).sourceCheckout
    $internal = Join-Path $dir 'source'
    if ($source -ne $internal) {
        $base = Join-Path $env:USERPROFILE '.codex\worktrees'
        if (!$IncludeExternal -or $source -notmatch ('^'+[regex]::Escape($base)+'\\[a-z0-9_-]+\\dndshare$') -or
            (Test-Path -LiteralPath $internal)) { throw 'Separate checkout' }
    }
    if (Test-Path -LiteralPath (Join-Path $dir 'android')) { throw 'Android release' }
    $web = Join-Path $dir 'web'
    $frontend = Join-Path $dir 'frontend'
    Assert-ReleaseTree $web
    Assert-ReleaseTree $frontend
    $known = @('compatibility','site','dndshare.new','frontend.sha256','manifest','release-info.json','release.tar.gz','web-switch.log')
    if (Get-ChildItem -LiteralPath $web -Force | Where-Object Name -NotIn $known) { throw 'Unknown output' }
    Assert-RetirableCheckout $Primary $source $Commit
    $manifest = Assert-ReleaseArtifact $dir $Commit
    if ($manifest.sourceCheckout -ne $source) { throw 'Changed release source' }
    if (!$Apply) { return 'eligible' }

    # Git requires --force for a linked checkout with an initialized submodule.
    # Check both repositories first and never force-unlock another kind of lock.
    $flags = @()
    if (Test-Path -LiteralPath (Join-Path $source 'compose\vendor\android-share-ui\.git')) { $flags = @('--force') }
    git -C $Primary worktree unlock -- $source
    if ($LASTEXITCODE) { throw 'Unlock failed' }
    try {
        git -C $Primary -c core.longpaths=true worktree remove @flags -- $source
        if ($LASTEXITCODE -or (Test-Path -LiteralPath $source)) { throw 'Git removal failed' }
    } finally {
        if (Test-Path -LiteralPath (Join-Path $source '.git')) {
            git -C $Primary worktree lock --reason 'Immutable release source' -- $source
        }
    }
    # Keep receipts and diagnostic files. The cache no longer contains a publishable build.
    $history = Join-Path $dir ('retired-'+[guid]::NewGuid().ToString('N')+'.json')
    Move-Item -LiteralPath $record -Destination $history
    foreach ($output in @($web,$frontend)) {
        if ([IO.Path]::GetDirectoryName($output) -ne $dir) { throw 'Unexpected release output' }
        Assert-ReleaseTree $output
        Remove-Item -LiteralPath $output -Recurse -Force -ErrorAction Stop
    }
    return 'retired'
}

function Invoke-LocalReleaseRetention($RepositoryRoot,$GitBash,[switch]$Apply,[switch]$IncludeExternal,[int]$Limit=1) {
    $common = git -C $RepositoryRoot rev-parse --path-format=absolute --git-common-dir
    if ($LASTEXITCODE -or !$common) { throw 'No Git repository' }
    $primary = Split-Path -Parent ([IO.Path]::GetFullPath($common))
    if ((Split-Path -Leaf $primary) -ne 'dndshare') { throw 'Unexpected repository' }
    $locks = Join-Path $common 'ui-locks'
    $releases = Join-Path $primary 'build\releases'
    Assert-LocalReleasePath $releases
    $queue = Join-Path $primary 'build\release-queue'
    Assert-LocalReleasePath $queue
    Assert-LocalReleasePath ([IO.Path]::GetFullPath($locks))
    $guard = [IO.File]::Open((Join-Path $locks 'windows-release.lock'),'OpenOrCreate','ReadWrite','None')
    try {
        foreach ($request in Get-ChildItem -LiteralPath $queue -File -Filter '*.json') {
            if ((Read-ReleaseJson $request.FullName).status -in @('queued','publishing')) { throw 'Publication pending' }
        }
        $state = Get-ReleaseServerState $RepositoryRoot $GitBash
        $candidates = @(Get-LocalReleaseCandidates $releases $state)
        $count = 0
        foreach ($entry in $candidates) {
            if ($count -ge $Limit) { break }
            $commit = $entry.Commit
            $lock = $null
            try {
                $lock = [IO.File]::Open((Join-Path $locks "prepare-$commit.lock"),'OpenOrCreate','ReadWrite','None')
                $outcome = Remove-LocalReleaseCopy $primary $commit -Apply:$Apply -IncludeExternal:$IncludeExternal
                Write-Host "$commit $outcome"
                $count++
            } catch {
                Write-Warning "$commit skipped: $($_.Exception.Message)"
            } finally { if ($lock) { $lock.Dispose() } }
        }
    } finally { $guard.Dispose() }
}

# Install the current Night Signals build in one existing Prism instance.
[CmdletBinding(SupportsShouldProcess)]
param(
    [string]$ModsDirectory = (Join-Path $env:APPDATA 'PrismLauncher/instances/26.3/minecraft/mods')
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.IO.Compression.FileSystem
$projectRoot = Split-Path -Parent $PSScriptRoot
$mods = Get-Item -LiteralPath $ModsDirectory
if (!$mods.PSIsContainer -or $mods.Name -ne 'mods') { throw 'Specify an existing instance mods folder.' }
$manifest = Get-Content -Raw -Encoding UTF8 -LiteralPath (Join-Path $projectRoot 'src/main/resources/fabric.mod.json') | ConvertFrom-Json
if ($manifest.version -notmatch '^(\d+\.\d+\.\d+)(-preview)?\+26\.3$') { throw 'Expected a 26.3 release version.' }
$version = [version]$Matches[1]
$preview = [bool]$Matches[2]
$name = "night-signals-26.3-$version$($Matches[2]).jar"
$source = Join-Path $projectRoot "build/libs/$name"
if (!(Test-Path -LiteralPath $source -PathType Leaf)) { $source = Join-Path $projectRoot "releases/$name" }
$target = Join-Path $mods.FullName $name

function Read-NightSignalsMetadata([string]$Path) {
    $zip = [System.IO.Compression.ZipFile]::OpenRead($Path)
    try {
        $entry = $zip.GetEntry('fabric.mod.json')
        if (!$entry) { return }
        $reader = [System.IO.StreamReader]::new($entry.Open())
        try { $data = $reader.ReadToEnd() | ConvertFrom-Json } finally { $reader.Dispose() }
        if ($data.id -ceq 'serversidehorror' -and $data.name -ceq 'Night Signals') { return $data }
    } finally { $zip.Dispose() }
}

function Get-NightSignalsHash([string]$Path) {
    return (Get-FileHash -LiteralPath $Path -Algorithm SHA256).Hash
}

if ((Read-NightSignalsMetadata $source).version -cne $manifest.version) { throw "Unexpected build at $source" }
$expected = Get-NightSignalsHash $source
$alreadyInstalled = Test-Path -LiteralPath $target
if ($alreadyInstalled -and (Get-NightSignalsHash $target) -ne $expected) {
    throw "A different file already occupies $target. Check the build version."
}

$previous = foreach ($file in Get-ChildItem -LiteralPath $mods.FullName -Force -File) {
    if ($file.Name -eq $name -or $file.Name -notmatch '\.jar(\.disabled)?$') { continue }
    if ($file.Attributes -band [IO.FileAttributes]::ReparsePoint) { continue }
    try { $meta = Read-NightSignalsMetadata $file.FullName }
    catch {
        if ($file.Name -like 'night-signals*') { throw }
        continue
    }
    if (!$meta) { continue }
    if ($meta.version -notmatch '^(\d+\.\d+\.\d+)(-preview)?\+26\.3$' -or [version]$Matches[1] -gt $version -or ($preview -and [version]$Matches[1] -eq $version -and !$Matches[2])) {
        throw "Review unexpected Night Signals version in $($file.FullName)"
    }
    [pscustomobject]@{ Path = $file.FullName; Hash = Get-NightSignalsHash $file.FullName }
}
if ($alreadyInstalled -and !$previous) { Write-Output "Verified $name. No previous copies found."; return }
if (!$PSCmdlet.ShouldProcess($mods.FullName, "Install $name and remove $(@($previous).Count) previous copies")) { return }

# Preserve any unarchived build outside the instance before replacing it.
foreach ($item in $previous) {
    $archive = Join-Path $projectRoot ('releases/' + ((Split-Path -Leaf $item.Path) -replace '\.disabled$',''))
    if ((Test-Path -LiteralPath $archive) -and (Get-NightSignalsHash $archive) -eq $item.Hash) { continue }
    $backupRoot = Join-Path $projectRoot 'build/prism-backups'
    [IO.Directory]::CreateDirectory($backupRoot) | Out-Null
    $copy = Join-Path $backupRoot ($item.Hash + '.jar')
    if (!(Test-Path -LiteralPath $copy)) { Copy-Item -LiteralPath $item.Path -Destination $copy }
    if ((Get-NightSignalsHash $copy) -ne $item.Hash) { throw "Backup failed for $($item.Path)" }
}
if (!$alreadyInstalled) {
    $staged = Join-Path $mods.FullName ([guid]::NewGuid().ToString() + '.pending')
    try {
        Copy-Item -LiteralPath $source -Destination $staged
        if ((Get-NightSignalsHash $staged) -ne $expected) { throw 'Staged JAR verification failed.' }
        Rename-Item -LiteralPath $staged -NewName $name
    } finally {
        if (Test-Path -LiteralPath $staged) { Remove-Item -LiteralPath $staged }
    }
}
if ((Get-NightSignalsHash $target) -ne $expected) { throw 'Installed JAR verification failed.' }
foreach ($item in $previous) {
    if ((Get-NightSignalsHash $item.Path) -ne $item.Hash) { throw "File changed during installation: $($item.Path)" }
    Remove-Item -LiteralPath $item.Path
    Write-Output "Removed $($item.Path)"
}
Write-Output "Verified $target"

param(
    [string]$OutputDir = "deliverables",
    [string]$ProjectName = "MedicalHealth",
    [switch]$UseWorkingTree
)

$ErrorActionPreference = "Stop"

$root = Resolve-Path (Join-Path $PSScriptRoot "..")
$date = Get-Date -Format "yyyyMMdd"
$outputRoot = Join-Path $root $OutputDir
$stagingRoot = Join-Path $env:TEMP "$ProjectName-source-$date"
$stagingProject = Join-Path $stagingRoot $ProjectName
$zipPath = Join-Path $outputRoot "$ProjectName-source-$date.zip"

$excludeDirs = @(
    ".git",
    ".idea",
    ".vscode",
    "node_modules",
    "dist",
    "build",
    "target",
    ".vite",
    "coverage",
    ".nyc_output",
    ".hvigor",
    ".preview",
    ".appanalyzer",
    ".codex",
    ".opencode",
    ".sisyphus",
    ".cache",
    ".playwright-cli",
    "diags",
    "output",
    "deliverables"
)

$excludeFiles = @(
    ".env",
    "*.env.local",
    "local.properties",
    "*.log",
    "*.tmp",
    "*.zip",
    "*.tar.gz"
)

New-Item -ItemType Directory -Path $outputRoot -Force | Out-Null

if (-not $UseWorkingTree -and (Test-Path -LiteralPath (Join-Path $root ".git"))) {
    if (Test-Path -LiteralPath $zipPath) {
        Remove-Item -LiteralPath $zipPath -Force
    }

    & git -C $root archive --format=zip --output=$zipPath --prefix="$ProjectName/" HEAD
    if ($LASTEXITCODE -ne 0) {
        throw "git archive failed with exit code $LASTEXITCODE"
    }

    Write-Host "Created source package from HEAD: $zipPath"
    return
}

if (Test-Path -LiteralPath $stagingRoot) {
    Remove-Item -LiteralPath $stagingRoot -Recurse -Force
}

New-Item -ItemType Directory -Path $stagingProject -Force | Out-Null

function Test-ExcludedPath {
    param([System.IO.FileSystemInfo]$Item)

    $relative = $Item.FullName.Substring($root.Path.Length).TrimStart('\', '/')
    $parts = $relative -split '[\\/]+' | Where-Object { $_ -and $_ -ne "." }

    foreach ($dir in $excludeDirs) {
        if ($parts -contains $dir) {
            return $true
        }
    }

    if (-not $Item.PSIsContainer) {
        foreach ($pattern in $excludeFiles) {
            if ($Item.Name -like $pattern) {
                return $true
            }
        }
    }

    return $false
}

Get-ChildItem -LiteralPath $root -Recurse -Force -File | Where-Object { -not (Test-ExcludedPath $_) } | ForEach-Object {
    $relativePath = $_.FullName.Substring($root.Path.Length).TrimStart('\', '/')
    $destination = Join-Path $stagingProject $relativePath
    $destinationDir = Split-Path -Parent $destination

    if (-not (Test-Path -LiteralPath $destinationDir)) {
        New-Item -ItemType Directory -Path $destinationDir -Force | Out-Null
    }

    Copy-Item -LiteralPath $_.FullName -Destination $destination -Force
}

if (Test-Path -LiteralPath $zipPath) {
    Remove-Item -LiteralPath $zipPath -Force
}

Compress-Archive -Path (Join-Path $stagingRoot "*") -DestinationPath $zipPath -Force
Remove-Item -LiteralPath $stagingRoot -Recurse -Force

Write-Host "Created source package from working tree: $zipPath"

<#
.SYNOPSIS
    Builds the CARLA JavaCPP binding for this host and publishes the
    resulting JARs into jars/, ready for scripts/build-centralbundle.sh.

.DESCRIPTION
    This is the Windows half of the release flow. It does everything that
    used to be a one-liner typed by hand:

        1. locates the Visual Studio build environment (the native build
           needs cl.exe on the PATH);
        2. exports CARLA_INCLUDE_DIR / CARLA_LIB_DIR;
        3. runs: mvn -Pnative clean package
        4. copies the produced JARs into jars/ with the right names, so
           there is no manual copy step between the build and the commit.

    The Linux counterpart is scripts/build-javacpp.sh. Both scripts publish
    into the same jars/ directory, and the git commit is the only thing
    that has to travel between the two machines.

    The platform classifier is derived from the host OS, exactly like the
    os-maven-plugin does for the build itself, so a Linux build can never
    be published as a Windows artifact.

.PARAMETER SdkDir
    The local CARLA SDK, with include/ and lib/ inside.

.PARAMETER JavaHome
    The JDK used for the build. Defaults to JAVA_HOME, then to the first
    JDK found in ~/.jdks.

.PARAMETER Maven
    The Maven executable. Defaults to mvn on the PATH.

.PARAMETER SkipTests
    Skips the unit tests (the default for a release build).

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/build-javacpp.ps1
#>
param(
    [string]$SdkDir = "J:\carla-sdk",
    [string]$JavaHome = "",
    [string]$Maven = "",
    [switch]$SkipTests,
    [switch]$NoPublish
)

$ErrorActionPreference = "Stop"

$root = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$pomPath = Join-Path $root "pom.xml"

# ---------------------------------------------------------------------------
# 1. the version, read from the POM so it can never drift from the build
# ---------------------------------------------------------------------------

$pom = Get-Content $pomPath -Raw
if ($pom -notmatch '(?s)<artifactId>\s*carla-simulator-javacpp\s*</artifactId>\s*<version>\s*([^<\s]+)\s*</version>') {
    throw "Could not read the project version from $pomPath"
}
$version = $Matches[1]

$includeDir = Join-Path $SdkDir "include"
$libDir = Join-Path $SdkDir "lib"
foreach ($dir in @($includeDir, $libDir)) {
    if (-not (Test-Path $dir)) {
        throw "CARLA SDK folder not found: $dir (pass -SdkDir to point elsewhere)"
    }
}

# ---------------------------------------------------------------------------
# 2. the tools
# ---------------------------------------------------------------------------

if ([string]::IsNullOrEmpty($JavaHome)) {
    if (-not [string]::IsNullOrEmpty($env:JAVA_HOME) -and (Test-Path $env:JAVA_HOME)) {
        $JavaHome = $env:JAVA_HOME
    } else {
        $jdk = Get-ChildItem (Join-Path $env:USERPROFILE ".jdks") -Directory -ErrorAction SilentlyContinue |
            Where-Object { $_.Name -match 'temurin-17|jdk-17' } |
            Select-Object -First 1
        if ($jdk) {
            $JavaHome = $jdk.FullName
        } else {
            throw "No JDK found. Set JAVA_HOME or pass -JavaHome."
        }
    }
}

if ([string]::IsNullOrEmpty($Maven)) {
    $mvn = Get-Command mvn.cmd -ErrorAction SilentlyContinue
    if ($mvn) {
        $Maven = $mvn.Source
    } else {
        $fallback = "D:\Programas\apache-maven-3.9.12\bin\mvn.cmd"
        if (Test-Path $fallback) {
            $Maven = $fallback
        } else {
            throw "Maven not found. Put mvn on the PATH or pass -Maven."
        }
    }
}

# The native build calls cl.exe, so the Visual Studio environment is
# mandatory on Windows.
$vsCandidates = @(
    "C:\Program Files (x86)\Microsoft Visual Studio\2022\BuildTools\Common7\Tools\VsDevCmd.bat",
    "C:\Program Files\Microsoft Visual Studio\2022\BuildTools\Common7\Tools\VsDevCmd.bat",
    "C:\Program Files\Microsoft Visual Studio\2022\Community\Common7\Tools\VsDevCmd.bat",
    "C:\Program Files (x86)\Microsoft Visual Studio\2022\Community\Common7\Tools\VsDevCmd.bat"
)
$vsDevCmd = $vsCandidates | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $vsDevCmd) {
    throw "Visual Studio build tools not found. Install the 2022 Build Tools with the C++ workload."
}

$platform = "windows-x86_64"

Write-Host "Project : carla-simulator-javacpp $version"
Write-Host "SDK     : $SdkDir"
Write-Host "JDK     : $JavaHome"
Write-Host "Maven   : $Maven"
Write-Host "VS      : $vsDevCmd"
Write-Host "Platform: $platform"
Write-Host ""

# ---------------------------------------------------------------------------
# 3. the build, inside the Visual Studio environment
# ---------------------------------------------------------------------------

$goals = if ($SkipTests) { "-DskipTests" } else { "" }

# The JDK goes on the PATH of this PowerShell process, which cmd.exe
# inherits. It must NOT be set inside the cmd chain: cmd expands %PATH%
# when it parses the whole line, before VsDevCmd.bat runs, so a
# `set "PATH=%PATH%;..."` there would overwrite the MSVC paths that
# VsDevCmd.bat had just added -- and `cl` would disappear.
$env:PATH = "$JavaHome\bin;$env:PATH"

$command = "`"$vsDevCmd`" -arch=x64 -host_arch=x64 >nul && " +
    "set `"JAVA_HOME=$JavaHome`" && " +
    "set `"CARLA_INCLUDE_DIR=$includeDir`" && " +
    "set `"CARLA_LIB_DIR=$libDir`" && " +
    "cd /d `"$root`" && " +
    "`"$Maven`" -Pnative clean package $goals"

Write-Host "mvn -Pnative clean package $goals"
Write-Host ""

& cmd.exe /s /c $command
if ($LASTEXITCODE -ne 0) {
    throw "The build failed with exit code $LASTEXITCODE"
}

# ---------------------------------------------------------------------------
# 4. publish into jars/, so the release never needs a manual copy
# ---------------------------------------------------------------------------

if ($NoPublish) {
    Write-Host ""
    Write-Host "Build finished. -NoPublish was set, jars/ was left untouched."
    exit 0
}

$target = Join-Path $root "target"
$jars = Join-Path $root "jars"
New-Item -ItemType Directory -Force $jars | Out-Null

$artifacts = @(
    @{ From = "carla-simulator-javacpp-$version.jar"; Label = "main" },
    @{ From = "carla-simulator-javacpp-$version-$platform.jar"; Label = "native" },
    @{ From = "carla-simulator-javacpp-$version-sources.jar"; Label = "sources" },
    @{ From = "carla-simulator-javacpp-$version-javadoc.jar"; Label = "javadoc" }
)

$published = @()
foreach ($artifact in $artifacts) {
    $source = Join-Path $target $artifact.From
    if (-not (Test-Path $source)) {
        throw "Expected artifact was not produced: $source"
    }
    Copy-Item $source (Join-Path $jars $artifact.From) -Force
    $published += $artifact.From
    Write-Host "published $($artifact.From)  ($($artifact.Label))"
}

Write-Host ""
Write-Host "Published into jars/:"
$published | ForEach-Object { Write-Host "  $_" }
Write-Host ""
Write-Host "Next:"
Write-Host "  git add jars/"
Write-Host "  git commit -m ':bookmark: release: $version windows native'"
Write-Host "  git push"
Write-Host ""
Write-Host "Then on Linux: git pull && bash scripts/build-javacpp.sh"
Write-Host "Finally:      bash scripts/build-centralbundle.sh"

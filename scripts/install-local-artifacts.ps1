<#
.SYNOPSIS
    Installs the built artifacts into the local Maven repository.

.DESCRIPTION
    Installs the main JAR and the native JAR of the current version
    under the same coordinates the project is published with, so a
    project that depends on carla-simulator-javacpp can resolve it
    from the local repository.

    The version is read from the POM, and the artifacts are taken from
    jars/ (where the build scripts publish them) with target/ as the
    fallback.

.PARAMETER Version
    The version to install. Defaults to the version of the POM.

.PARAMETER Platform
    Native platform classifier. Auto-detected from the host OS by
    default; override with -Platform when installing an artifact
    built on a different host.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File scripts/install-local-artifacts.ps1
#>
param(
    [string]$Version = "",
    # Native platform classifier. Auto-detected from the host OS by
    # default; override with -Platform when installing an artifact
    # built on a different host.
    [string]$Platform = ""
)

$ErrorActionPreference = "Stop"

$root = Resolve-Path (Join-Path $PSScriptRoot "..")
$pomPath = Join-Path $root "pom.xml"

# ---------------------------------------------------------------------------
# 1. the version, read from the POM so it can never drift from the build
# ---------------------------------------------------------------------------

if ([string]::IsNullOrEmpty($Version)) {
    $pom = Get-Content $pomPath -Raw
    if ($pom -notmatch '(?s)<artifactId>\s*carla-simulator-javacpp\s*</artifactId>\s*<version>\s*([^<\s]+)\s*</version>') {
        throw "Could not read the project version from $pomPath"
    }
    $Version = $Matches[1]
}

# ---------------------------------------------------------------------------
# 2. the platform classifier, derived from the host OS
# ---------------------------------------------------------------------------

if ([string]::IsNullOrEmpty($Platform)) {
    $isWindows = ($null -ne $IsWindows -and $IsWindows) `
        -or [System.Environment]::OSVersion.Platform -eq "Win32NT"
    $isLinux = ($null -ne $IsLinux -and $IsLinux) `
        -or [System.Environment]::OSVersion.Platform -eq "Unix"
    $arch = [System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture.ToString().ToLower()
    if ($arch -ne "x64") {
        throw "Unsupported architecture '$arch'. Only x86_64 is supported."
    }
    if ($isWindows) {
        $Platform = "windows-x86_64"
    } elseif ($isLinux) {
        $Platform = "linux-x86_64"
    } else {
        throw "Unsupported host OS. Pass -Platform explicitly (e.g. windows-x86_64 or linux-x86_64)."
    }
}

# ---------------------------------------------------------------------------
# 3. the artifacts: jars/ first (what the build scripts publish), then target/
# ---------------------------------------------------------------------------

$groupId = "io.github.guilherme-alves-silve"
$artifactId = "carla-simulator-javacpp"

function Find-Artifact([string]$name) {
    foreach ($folder in @("jars", "target")) {
        $candidate = Join-Path $root "$folder\$name"
        if (Test-Path $candidate) {
            return $candidate
        }
    }
    throw "Artifact not found: $name (looked in jars/ and target/). Run the build first."
}

$jar = Find-Artifact "$artifactId-$Version.jar"
$nativeJar = Find-Artifact "$artifactId-$Version-$Platform.jar"

Write-Host "Installing $groupId`:$artifactId`:$Version"
Write-Host "  main   : $jar"
Write-Host "  native : $nativeJar"
Write-Host ""

mvn -f "$pomPath" install:install-file `
    "-Dfile=$jar" `
    "-DgroupId=$groupId" `
    "-DartifactId=$artifactId" `
    "-Dversion=$Version" `
    "-Dpackaging=jar"

mvn -f "$pomPath" install:install-file `
    "-Dfile=$nativeJar" `
    "-DgroupId=$groupId" `
    "-DartifactId=$artifactId" `
    "-Dversion=$Version" `
    "-Dclassifier=$Platform" `
    "-Dpackaging=jar"

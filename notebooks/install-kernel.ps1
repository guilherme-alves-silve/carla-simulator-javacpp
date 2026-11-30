<#
.SYNOPSIS
    Installs the Jupyter kernel ("Java (CARLA)") the notebooks of this
    repository run on.

.DESCRIPTION
    The notebooks are Java notebooks: they need the IJava kernel and a
    classpath with the binding of this repository, its native library and
    the JavaCPP runtime.

    The script does all of that:

      1. finds the JDK (JAVA_HOME, then the JDKs of ~/.jdks);
      2. copies the IJava kernel jar into the kernel directory, downloading
         it from Maven Central when it is not there yet;
      3. copies the JARs of the binding (the main one and the native one
         of this platform) and the JavaCPP runtime into the same place;
      4. writes the kernelspec (kernel.json) and the classpath argument
         file (java-carla.args) that Jupyter reads.

    The kernel directory is the one Jupyter uses:
      - Windows: %APPDATA%\jupyter\kernels\<name>
      - Linux and macOS: ${XDG_DATA_HOME:-$HOME/.local/share}/jupyter/kernels/<name>

.PARAMETER JavaHome
    The JDK to run the kernel with. Defaults to JAVA_HOME, then to the
    newest JDK of ~/.jdks.

.PARAMETER Maven
    The Maven executable. Defaults to mvn on the PATH.

.PARAMETER KernelName
    The name of the kernel. Defaults to "java-carla", the name the
    notebooks ask for.

.PARAMETER ExtraClasspath
    Extra entries for the classpath, appended to the ones of the binding.
    The notebooks 04 and 05 need the java-rl-dqn-to-rainbow project (its
    classes and its dependencies) to run.

.EXAMPLE
    powershell -ExecutionPolicy Bypass -File notebooks/install-kernel.ps1
#>
param(
    [string]$JavaHome = "",
    [string]$Maven = "",
    [string]$KernelName = "java-carla",
    [string]$IJavaVersion = "1.3.0",
    [string[]]$ExtraClasspath = @()
)

$ErrorActionPreference = 'Stop'

$root = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$pom = Get-Content (Join-Path $root 'pom.xml') -Raw

# ---------------------------------------------------------------------------
# 1. the versions, read from the POM so they cannot drift from the build
# ---------------------------------------------------------------------------

if ($pom -notmatch '(?s)<artifactId>\s*carla-simulator-javacpp\s*</artifactId>\s*<version>\s*([^<\s]+)\s*</version>') {
    throw "Could not read the project version from the POM"
}
$version = $Matches[1]

if ($pom -notmatch '<javacpp\.version>([^<]+)</javacpp\.version>') {
    throw "Could not read the JavaCPP version from the POM"
}
$javacppVersion = $Matches[1].Trim()

# ---------------------------------------------------------------------------
# 2. the platform and the JDK
# ---------------------------------------------------------------------------

$platform = switch ($env:OS) {
    'Windows_NT' { 'windows-x86_64' }
    'Linux' {
        if ([System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture -eq 'Arm64') { 'linux-aarch64' } else { 'linux-x86_64' }
    }
    'Darwin' {
        if ([System.Runtime.InteropServices.RuntimeInformation]::OSArchitecture -eq 'Arm64') { 'macosx-arm64' } else { 'macosx-x86_64' }
    }
    default { throw "Unsupported platform: $env:OS" }
}

function Resolve-Jdk {
    param([string]$Preferred)

    if ($Preferred -and (Test-Path (Join-Path $Preferred 'bin\java.exe'))) { return $Preferred }
    if ($env:JAVA_HOME -and (Test-Path (Join-Path $env:JAVA_HOME 'bin\java.exe'))) { return $env:JAVA_HOME }
    $candidates = Get-ChildItem (Join-Path $env:USERPROFILE '.jdks') -Directory -ErrorAction SilentlyContinue |
        Where-Object { Test-Path (Join-Path $_.FullName 'bin\java.exe') } |
        Sort-Object Name -Descending
    foreach ($candidate in $candidates) { return $candidate.FullName }
    throw 'No JDK found: set JAVA_HOME or pass -JavaHome'
}

$jdk = Resolve-Jdk -Preferred $JavaHome
$java = Join-Path $jdk 'bin\java.exe'
if (-not (Test-Path $java)) { $java = Join-Path $jdk 'bin\java' }

$maven = if ($Maven) { $Maven } else { 'mvn.cmd' }
if (-not (Get-Command $maven -ErrorAction SilentlyContinue)) {
    if (-not $Maven) { throw 'Maven not found: put mvn on the PATH or pass -Maven' }
}

# ---------------------------------------------------------------------------
# 3. the kernel directory and its libraries
# ---------------------------------------------------------------------------

$kernelDir = Join-Path $env:APPDATA "jupyter\kernels\$KernelName"
$libDir = Join-Path $kernelDir 'lib'
New-Item -ItemType Directory -Force -Path $libDir | Out-Null

# the IJava kernel jar
$ijavaJar = Join-Path $libDir "ijava-$IJavaVersion.jar"
if (-not (Test-Path $ijavaJar)) {
    $url = "https://repo1.maven.org/maven2/com/github/waikato/thirdparty/ijava/$IJavaVersion/ijava-$IJavaVersion.jar"
    Write-Host "downloading $url"
    Invoke-WebRequest -Uri $url -OutFile $ijavaJar -UseBasicParsing
}

# the binding of this repository, with its native library
$mainJar = Join-Path $root "jars\carla-simulator-javacpp-$version.jar"
$nativeJar = Join-Path $root "jars\carla-simulator-javacpp-$version-$platform.jar"
if (-not (Test-Path $mainJar)) { throw "Missing $mainJar - run scripts/build-javacpp.ps1 first" }
if (-not (Test-Path $nativeJar)) { throw "Missing $nativeJar - run scripts/build-javacpp.ps1 first" }
Copy-Item $mainJar, $nativeJar -Destination $libDir -Force

# the JavaCPP runtime: the classes and the natives of this platform
foreach ($artifact in @("org.bytedeco:javacpp:${javacppVersion}", "org.bytedeco:javacpp:${javacppVersion}:jar:${platform}")) {
    & $maven -q -f (Join-Path $root 'pom.xml') dependency:copy "-Dartifact=$artifact" "-DoutputDirectory=$libDir"
    if ($LASTEXITCODE -ne 0) { throw "maven dependency:copy failed for $artifact" }
}

# ---------------------------------------------------------------------------
# 4. the kernelspec and the classpath
# ---------------------------------------------------------------------------

$classpath = @(
    (Join-Path $libDir "ijava-$IJavaVersion.jar"),
    (Join-Path $libDir "carla-simulator-javacpp-$version.jar"),
    (Join-Path $libDir "carla-simulator-javacpp-$version-$platform.jar"),
    (Join-Path $libDir "javacpp-$javacppVersion.jar"),
    (Join-Path $libDir "javacpp-$javacppVersion-$platform.jar")
)
$classpath += $ExtraClasspath

# The argument file of the JVM treats the backslash as an escape
# character, so the paths go in with forward slashes.
$argsFile = Join-Path $kernelDir "$KernelName.args"
$classpathLine = '-cp "' + (($classpath -join ';') -replace '\\', '/') + '"'
[System.IO.File]::WriteAllText($argsFile, $classpathLine, (New-Object System.Text.UTF8Encoding($false)))

$kernelJson = @{
    argv         = @($java, "@$argsFile", 'io.github.spencerpark.ijava.IJava', '{connection_file}')
    display_name = 'Java (CARLA)'
    language     = 'java'
    interrupt_mode = 'message'
    env          = @{ JAVA_HOME = $jdk }
} | ConvertTo-Json -Depth 5
[System.IO.File]::WriteAllText((Join-Path $kernelDir 'kernel.json'), $kernelJson, (New-Object System.Text.UTF8Encoding($false)))

Write-Host ''
Write-Host "kernel '$KernelName' installed in $kernelDir"
Write-Host "  jdk      = $jdk"
Write-Host "  platform = $platform"
Write-Host "  version  = $version"
Write-Host ''
Write-Host 'run the notebooks with:'
Write-Host "  jupyter lab --notebook-dir=$root\notebooks"

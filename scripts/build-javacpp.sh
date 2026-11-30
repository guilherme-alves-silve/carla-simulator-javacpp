#!/usr/bin/env bash
set -euo pipefail

# Builds the CARLA JavaCPP binding for this host and publishes the resulting
# JARs into jars/, ready for scripts/build-centralbundle.sh.
#
# This is the Linux half of the release flow. The Windows counterpart is
# scripts/build-javacpp.ps1. Both scripts publish into the same jars/
# directory, and the git commit is the only thing that has to travel
# between the two machines -- there is no manual copy step.
#
# The platform classifier is derived from the host OS, exactly like the
# os-maven-plugin does for the build itself, so a Linux build can never be
# published as a Windows artifact.
#
# Environment variables:
#   CARLA_SOURCE   CARLA source tree used to assemble the SDK
#                  (default: $HOME/carla-source-full-0.9.16)
#   CARLA_SDK      where the SDK lives  (default: $HOME/carla-sdk)
#   ASSEMBLE_SDK   set to 0 to reuse the SDK that is already there
#   JAVA_HOME      JDK to build with (auto-detected when not set)

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
CARLA_SOURCE="${CARLA_SOURCE:-$HOME/carla-source-full-0.9.16}"
SDK="${CARLA_SDK:-$HOME/carla-sdk}"
ASSEMBLE_SDK="${ASSEMBLE_SDK:-1}"
PLATFORM="linux-x86_64"

# ---------------------------------------------------------------------------
# 1. the version, read from the POM so it can never drift from the build
# ---------------------------------------------------------------------------

VERSION="$(tr -d '\r\n' < "$ROOT/pom.xml" \
    | grep -o 'carla-simulator-javacpp</artifactId>[[:space:]]*<version>[^<]*' \
    | head -1 | sed 's/.*<version>//')"

if [[ -z "$VERSION" ]]; then
    echo "Could not read the project version from $ROOT/pom.xml" >&2
    exit 1
fi

# ---------------------------------------------------------------------------
# 2. the SDK: assemble it from the CARLA source, or reuse the one in place
# ---------------------------------------------------------------------------

if [[ "$ASSEMBLE_SDK" == "1" ]]; then
    if [[ ! -d "$CARLA_SOURCE" ]]; then
        echo "CARLA source tree not found: $CARLA_SOURCE" >&2
        echo "Set CARLA_SOURCE, or set ASSEMBLE_SDK=0 to reuse $SDK." >&2
        exit 1
    fi

    echo "Creating folders..."
    mkdir -p "$SDK/include" "$SDK/lib" "$SDK/bin"

    echo "Copying headers..."
    cp -r "$CARLA_SOURCE/LibCarla/source/." "$SDK/include/"
    cp -r "$CARLA_SOURCE/Unreal/CarlaUE4/Plugins/Carla/CarlaDependencies/include/." "$SDK/include/"

    echo "Copying libraries..."
    find "$CARLA_SOURCE/PythonAPI/carla/dependencies/lib" -maxdepth 1 \
        \( -name "*.a" -o -name "*.so*" \) -exec cp -f {} "$SDK/lib/" \; 2>/dev/null || true
    find "$CARLA_SOURCE/Unreal/CarlaUE4/Plugins/Carla/CarlaDependencies/lib" -maxdepth 1 \
        \( -name "*.a" -o -name "*.so*" \) -exec cp -f {} "$SDK/lib/" \; 2>/dev/null || true

    echo "Searching shared objects (.so)..."
    find "$CARLA_SOURCE" -type f -name "*.so*" -exec cp -f {} "$SDK/bin/" \; 2>/dev/null || true

    echo ""
    echo "Finished."
    echo ""
    echo "Include: $SDK/include"
    echo "Lib:     $SDK/lib"
    echo "Bin:     $SDK/bin"
fi

for dir in "$SDK/include" "$SDK/lib"; do
    if [[ ! -d "$dir" ]]; then
        echo "CARLA SDK folder not found: $dir (set CARLA_SDK)" >&2
        exit 1
    fi
done

# ---------------------------------------------------------------------------
# 3. the tools
# ---------------------------------------------------------------------------

if [[ -z "${JAVA_HOME:-}" ]]; then
    for candidate in /usr/lib/jvm/java-17-openjdk-amd64 /usr/lib/jvm/default-java \
                     "$HOME"/.jdks/temurin-17* "$HOME"/.jdks/*jdk-17*; do
        if [[ -x "$candidate/bin/javac" ]]; then
            JAVA_HOME="$candidate"
            break
        fi
    done
fi

if [[ -z "${JAVA_HOME:-}" || ! -x "$JAVA_HOME/bin/javac" ]]; then
    echo "No JDK found. Set JAVA_HOME to a JDK 17 (or newer) installation." >&2
    exit 1
fi

export JAVA_HOME
export PATH="$JAVA_HOME/bin:$PATH"
export CARLA_INCLUDE_DIR="$SDK/include"
export CARLA_LIB_DIR="$SDK/lib"

echo "Project : carla-simulator-javacpp $VERSION"
echo "SDK     : $SDK"
echo "JDK     : $JAVA_HOME"
echo "Platform: $PLATFORM"
echo ""

# ---------------------------------------------------------------------------
# 4. the build
# ---------------------------------------------------------------------------

cd "$ROOT"
mvn -Pnative clean package -DskipTests

# ---------------------------------------------------------------------------
# 5. publish into jars/, so the release never needs a manual copy
# ---------------------------------------------------------------------------

mkdir -p "$ROOT/jars"

for artifact in \
    "carla-simulator-javacpp-$VERSION.jar" \
    "carla-simulator-javacpp-$VERSION-$PLATFORM.jar" \
    "carla-simulator-javacpp-$VERSION-sources.jar" \
    "carla-simulator-javacpp-$VERSION-javadoc.jar"; do

    if [[ ! -f "$ROOT/target/$artifact" ]]; then
        echo "Expected artifact was not produced: target/$artifact" >&2
        exit 1
    fi
    cp -f "$ROOT/target/$artifact" "$ROOT/jars/$artifact"
    echo "published $artifact"
done

echo ""
echo "Published into jars/:"
ls -1 "$ROOT/jars" | grep "$VERSION" | sed 's/^/  /'
echo ""
echo "Next:"
echo "  git add jars/"
echo "  git commit -m ':bookmark: release: $VERSION linux native'"
echo "  git push"
echo ""
echo "Then on Windows: git pull && powershell -ExecutionPolicy Bypass -File scripts/build-javacpp.ps1"
echo "Finally:         bash scripts/build-centralbundle.sh"

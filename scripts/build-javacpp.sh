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

    # The third party headers (boost, Eigen, rpclib, Recast, OSM) live
    # in the CARLA dependencies package, which "make setup" downloads
    # into Unreal/CarlaUE4/Plugins/Carla/CarlaDependencies. A tree that
    # never ran "make setup" does not have it, so the copy is optional
    # here: the check below says what is missing when it matters.
    DEPENDENCIES="$CARLA_SOURCE/Unreal/CarlaUE4/Plugins/Carla/CarlaDependencies"
    if [[ -d "$DEPENDENCIES/include" ]]; then
        cp -r "$DEPENDENCIES/include/." "$SDK/include/"
    else
        echo "warning: $DEPENDENCIES/include not found, the third party headers were not copied" >&2
        echo "         run 'make setup' in $CARLA_SOURCE to download them" >&2
    fi

    echo "Copying libraries..."
    find "$CARLA_SOURCE/PythonAPI/carla/dependencies/lib" -maxdepth 1 \
        \( -name "*.a" -o -name "*.so*" \) -exec cp -f {} "$SDK/lib/" \; 2>/dev/null || true
    find "$DEPENDENCIES/lib" -maxdepth 1 \
        \( -name "*.a" -o -name "*.so*" \) -exec cp -f {} "$SDK/lib/" \; 2>/dev/null || true

    # The client and the rpc libraries are the ones built by "make
    # LibCarla": they land in the Build tree of the source, and the link
    # needs them by name (libcarla_client.a, librpc.a).
    find "$CARLA_SOURCE/Build" -name 'libcarla_client.a' \
        -exec cp -f {} "$SDK/lib/" \; 2>/dev/null || true
    find "$CARLA_SOURCE/Build" -name 'librpc.a' \
        -exec cp -f {} "$SDK/lib/" \; 2>/dev/null || true

    # The boost headers of the build ("make setup" builds them under
    # Build) come on top of the ones of the dependencies package.
    BOOST_INSTALL="$(find "$CARLA_SOURCE/Build" -maxdepth 1 -iname 'boost-*-install' 2>/dev/null | head -n1)"
    if [[ -n "$BOOST_INSTALL" && -d "$BOOST_INSTALL/include" ]]; then
        cp -r "$BOOST_INSTALL/include/." "$SDK/include/"
    fi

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

# The compile needs the headers of the client and of the third party
# dependencies. When one of them is missing the C++ compiler fails with
# an error that says nothing about where they come from, so the check is
# here: it names the header and the command that provides it.
for header in carla/client/Client.h boost/version.hpp Eigen/Core; do
    if [[ ! -e "$SDK/include/$header" ]]; then
        echo "Missing header in the SDK: $SDK/include/$header" >&2
        echo "The third party headers (boost, Eigen, rpclib, Recast) come from the" >&2
        echo "CARLA dependencies package, downloaded by 'make setup' in the CARLA" >&2
        echo "source tree. Point CARLA_SOURCE at a tree that has it:" >&2
        echo "  Unreal/CarlaUE4/Plugins/Carla/CarlaDependencies/include" >&2
        exit 1
    fi
done

# The link needs the client and the rpc libraries, the ones built by
# "make LibCarla". Without them the linker fails with "cannot find
# -lcarla_client", which says nothing about the Build tree they come
# from.
for library in libcarla_client.a librpc.a; do
    if [[ ! -e "$SDK/lib/$library" ]]; then
        echo "Missing library in the SDK: $SDK/lib/$library" >&2
        echo "The client libraries are built by 'make LibCarla' in the CARLA source," >&2
        echo "and land under its Build tree:" >&2
        echo "  Build/libcarla-client-build.release/LibCarla/cmake/client" >&2
        echo "  Build/libcarla-rpc-build.release/LibCarla/cmake/rpc" >&2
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

#!/usr/bin/env bash
#
# Installs the Jupyter kernel ("Java (CARLA)") the notebooks of this
# repository run on.
#
# The notebooks are Java notebooks: they need the IJava kernel and a
# classpath with the binding of this repository, its native library and the
# JavaCPP runtime.
#
# The script does all of that:
#
#   1. finds the JDK (JAVA_HOME, then the JDKs of ~/.jdks);
#   2. copies the IJava kernel jar into the kernel directory, downloading it
#      from Maven Central when it is not there yet;
#   3. copies the JARs of the binding (the main one and the native one of
#      this platform) and the JavaCPP runtime into the same place;
#   4. writes the kernelspec (kernel.json) and the classpath argument file
#      (java-carla.args) that Jupyter reads.
#
# The kernel directory is the one Jupyter uses:
#   ${XDG_DATA_HOME:-$HOME/.local/share}/jupyter/kernels/<name>
#
# Usage:
#   bash notebooks/install-kernel.sh
#
# Options:
#   --java-home <dir>   the JDK to run the kernel with
#   --maven <path>      the Maven executable (default: mvn on the PATH)
#   --kernel-name <id>  the name of the kernel (default: java-carla)
#   --extra-classpath <entries>
#                       extra classpath entries, separated by ':'. The
#                       notebooks 04 and 05 need the java-rl-dqn-to-rainbow
#                       project (its classes and its dependencies).

set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
POM="$ROOT/pom.xml"
KERNEL_NAME="java-carla"
IJAVA_VERSION="1.3.0"
JAVA_HOME_OVERRIDE=""
MAVEN_OVERRIDE=""
EXTRA_CLASSPATH=""

while [ $# -gt 0 ]; do
  case "$1" in
    --java-home) JAVA_HOME_OVERRIDE="$2"; shift 2 ;;
    --maven) MAVEN_OVERRIDE="$2"; shift 2 ;;
    --kernel-name) KERNEL_NAME="$2"; shift 2 ;;
    --extra-classpath) EXTRA_CLASSPATH="$2"; shift 2 ;;
    *) echo "unknown option: $1" >&2; exit 2 ;;
  esac
done

# ---------------------------------------------------------------------------
# 1. the versions, read from the POM so they cannot drift from the build
# ---------------------------------------------------------------------------

VERSION="$(sed -n 's|.*<artifactId>carla-simulator-javacpp</artifactId>.*||p' "$POM" >/dev/null; \
  awk '/<artifactId>carla-simulator-javacpp<\/artifactId>/{found=1} found && /<version>/{gsub(/.*<version>|<\/version>.*/,""); print; exit}' "$POM")"
JAVACPP_VERSION="$(sed -n 's|.*<javacpp.version>\(.*\)</javacpp.version>.*|\1|p' "$POM" | head -1)"

if [ -z "$VERSION" ] || [ -z "$JAVACPP_VERSION" ]; then
  echo "could not read the versions from $POM" >&2
  exit 1
fi

# ---------------------------------------------------------------------------
# 2. the platform and the JDK
# ---------------------------------------------------------------------------

case "$(uname -s)" in
  Linux)
    if [ "$(uname -m)" = "aarch64" ]; then PLATFORM="linux-aarch64"; else PLATFORM="linux-x86_64"; fi
    ;;
  Darwin)
    if [ "$(uname -m)" = "arm64" ]; then PLATFORM="macosx-arm64"; else PLATFORM="macosx-x86_64"; fi
    ;;
  *) echo "unsupported platform: $(uname -s)" >&2; exit 1 ;;
esac

resolve_jdk() {
  if [ -n "$JAVA_HOME_OVERRIDE" ] && [ -x "$JAVA_HOME_OVERRIDE/bin/java" ]; then
    echo "$JAVA_HOME_OVERRIDE"; return
  fi
  if [ -n "${JAVA_HOME:-}" ] && [ -x "$JAVA_HOME/bin/java" ]; then
    echo "$JAVA_HOME"; return
  fi
  for candidate in $(ls -1d "$HOME"/.jdks/*/ 2>/dev/null | sort -r); do
    if [ -x "${candidate}bin/java" ]; then echo "${candidate%/}"; return; fi
  done
  echo "no JDK found: set JAVA_HOME or pass --java-home" >&2
  exit 1
}

JDK="$(resolve_jdk)"
JAVA="$JDK/bin/java"

MAVEN="${MAVEN_OVERRIDE:-mvn}"
command -v "$MAVEN" >/dev/null 2>&1 || { echo "maven not found: put it on the PATH or pass --maven" >&2; exit 1; }

# ---------------------------------------------------------------------------
# 3. the kernel directory and its libraries
# ---------------------------------------------------------------------------

DATA_HOME="${XDG_DATA_HOME:-$HOME/.local/share}"
KERNEL_DIR="$DATA_HOME/jupyter/kernels/$KERNEL_NAME"
LIB_DIR="$KERNEL_DIR/lib"
mkdir -p "$LIB_DIR"

IJAVA_JAR="$LIB_DIR/ijava-$IJAVA_VERSION.jar"
if [ ! -f "$IJAVA_JAR" ]; then
  URL="https://repo1.maven.org/maven2/com/github/waikato/thirdparty/ijava/$IJAVA_VERSION/ijava-$IJAVA_VERSION.jar"
  echo "downloading $URL"
  curl -fsSL "$URL" -o "$IJAVA_JAR"
fi

MAIN_JAR="$ROOT/jars/carla-simulator-javacpp-$VERSION.jar"
NATIVE_JAR="$ROOT/jars/carla-simulator-javacpp-$VERSION-$PLATFORM.jar"
[ -f "$MAIN_JAR" ] || { echo "missing $MAIN_JAR - run scripts/build-javacpp.sh first" >&2; exit 1; }
[ -f "$NATIVE_JAR" ] || { echo "missing $NATIVE_JAR - run scripts/build-javacpp.sh first" >&2; exit 1; }
cp "$MAIN_JAR" "$NATIVE_JAR" "$LIB_DIR/"

for artifact in "org.bytedeco:javacpp:$JAVACPP_VERSION" "org.bytedeco:javacpp:$JAVACPP_VERSION:jar:$PLATFORM"; do
  "$MAVEN" -q -f "$POM" dependency:copy "-Dartifact=$artifact" "-DoutputDirectory=$LIB_DIR"
done

# ---------------------------------------------------------------------------
# 4. the kernelspec and the classpath
# ---------------------------------------------------------------------------

CLASSPATH="$LIB_DIR/ijava-$IJAVA_VERSION.jar:$LIB_DIR/carla-simulator-javacpp-$VERSION.jar:$LIB_DIR/carla-simulator-javacpp-$VERSION-$PLATFORM.jar:$LIB_DIR/javacpp-$JAVACPP_VERSION.jar:$LIB_DIR/javacpp-$JAVACPP_VERSION-$PLATFORM.jar"
if [ -n "$EXTRA_CLASSPATH" ]; then
  CLASSPATH="$CLASSPATH:$EXTRA_CLASSPATH"
fi

ARGS_FILE="$KERNEL_DIR/$KERNEL_NAME.args"
printf -- '-cp "%s"' "$CLASSPATH" > "$ARGS_FILE"

cat > "$KERNEL_DIR/kernel.json" <<JSON
{
  "argv": [
    "$JAVA",
    "@$ARGS_FILE",
    "io.github.spencerpark.ijava.IJava",
    "{connection_file}"
  ],
  "display_name": "Java (CARLA)",
  "language": "java",
  "interrupt_mode": "message",
  "env": {
    "JAVA_HOME": "$JDK"
  }
}
JSON

echo ""
echo "kernel '$KERNEL_NAME' installed in $KERNEL_DIR"
echo "  jdk      = $JDK"
echo "  platform = $PLATFORM"
echo "  version  = $VERSION"
echo ""
echo "run the notebooks with:"
echo "  jupyter lab --notebook-dir=$ROOT/notebooks"

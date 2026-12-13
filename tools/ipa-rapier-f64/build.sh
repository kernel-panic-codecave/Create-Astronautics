#!/usr/bin/env bash
# Builds Immersive Portals Revamped's physics library (ipa_rapier) at f64 for this machine: its source at the tag of
# the version we run, with f64.patch (a cargo feature, f64; f32 builds as before), into build/ipa-rapier-f64/. Its
# JNI functions are checked against the library in that version's jar (they must be the same, or the game won't link).
# Run the game with -Dastronautics.physicsLibrary=<the library> (PhysicsLibraryMixin) to use it.
#   tools/ipa-rapier-f64/build.sh [version]       (default: the version build.gradle.kts names)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
HERE="$ROOT/tools/ipa-rapier-f64"
VERSION=${1:-$(grep -oP 'val immersivePortalsVersion = "\K[^"]+' "$ROOT/build.gradle.kts")}
WORK=$(mktemp -d "${TMPDIR:-/tmp}/ipa-rapier-f64.XXXXXX")
trap 'rm -rf "$WORK"' EXIT
OUT="$ROOT/build/ipa-rapier-f64"
mkdir -p "$OUT"

echo "ipa_rapier $VERSION at f64"
git clone -q --depth 1 --branch "v$VERSION" https://github.com/Alex-Guha/immersive-portals-revamped.git "$WORK/src"
git -C "$WORK/src" apply "$HERE/f64.patch"
(cd "$WORK/src/natives" && cargo build -q -p ipa_rapier --release --no-default-features --features f64)

case "$(uname -s)-$(uname -m)" in
	Linux-x86_64) name=ipa_rapier_x86_64_linux.so; built=libipa_rapier.so ;;
	Linux-aarch64) name=ipa_rapier_aarch64_linux.so; built=libipa_rapier.so ;;
	Darwin-x86_64) name=ipa_rapier_x86_64_macos.dylib; built=libipa_rapier.dylib ;;
	Darwin-arm64) name=ipa_rapier_aarch64_macos.dylib; built=libipa_rapier.dylib ;;
	*) echo "no build for $(uname -s) $(uname -m)" >&2; exit 1 ;;
esac
cp "$WORK/src/natives/target/release/$built" "$OUT/${name/ipa_rapier/ipa_rapier_f64_$VERSION}"

# (The same JNI functions as the jar's own library.)
JAR=$(ls "$ROOT"/build/immersive-portals/*"$VERSION"*.jar 2>/dev/null | head -1 || true)
if [ -n "$JAR" ] && command -v nm >/dev/null; then
	unzip -p "$JAR" "natives/ipa_rapier/$name" > "$WORK/stock"
	diff <(nm -D --defined-only "$WORK/stock" | awk '/Java_/{print $3}' | sort) \
		<(nm -D --defined-only "$OUT/${name/ipa_rapier/ipa_rapier_f64_$VERSION}" | awk '/Java_/{print $3}' | sort) \
		&& echo "JNI functions: the same as the jar's"
fi
echo "-Dastronautics.physicsLibrary=$OUT/${name/ipa_rapier/ipa_rapier_f64_$VERSION}"

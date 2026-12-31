#!/usr/bin/env bash
# Builds Immersive Portals Revamped's physics library (ipa_rapier) at f64: its source at the tag of the version we run,
# with f64.patch (a cargo feature, f64; f32 builds as before). Its JNI functions are checked against the library in
# that version's jar (they must be the same, or the game won't link).
#
#   tools/ipa-rapier-f64/build.sh [version]          this machine's alone, into build/ipa-rapier-f64/ (to try:
#                                                     -Dastronautics.physicsLibrary=<file>, PhysicsLibraryMixin)
#   tools/ipa-rapier-f64/build.sh --all [version]    the six platforms Sable supports, by Immersive Portals' own
#                                                     cross-build (Docker: cargo-zigbuild, cargo-xwin), into
#                                                     src/main/resources/natives/ipa_rapier_f64/ (bundled), stamped
#                                                     with the version and the patch they're built from (BUILT-FOR).
#                                                     Without Docker, by the same tools on this machine's PATH: rustup's
#                                                     cargo, cargo-zigbuild (and zig), cargo-xwin (and lld-link)
set -euo pipefail
ROOT=$(cd "$(dirname "$0")/../.." && pwd)
HERE="$ROOT/tools/ipa-rapier-f64"
ALL=0
[ "${1:-}" = --all ] && { ALL=1; shift; }
VERSION=${1:-$(grep -oP 'val immersivePortalsVersion = "\K[^"]+' "$ROOT/build.gradle.kts")}
WORK=$(mktemp -d "${TMPDIR:-/tmp}/ipa-rapier-f64.XXXXXX")
# (The cross-build's containers run as root: what they leave is handed back before it's removed.)
trap '! command -v docker >/dev/null || docker run --rm -v "$WORK:/w" ipa-build-zigbuild chown -R "$(id -u):$(id -g)" /w >/dev/null 2>&1; rm -rf "$WORK"' EXIT

echo "ipa_rapier $VERSION at f64"
git clone -q --depth 1 --branch "v$VERSION" https://github.com/Alex-Guha/immersive-portals-revamped.git "$WORK/src"
git -C "$WORK/src" apply "$HERE/f64.patch"
JAR=$(ls "$ROOT"/build/immersive-portals/*"$VERSION"*.jar 2>/dev/null | head -1 || true)

# (The same JNI functions as the jar's own library of that name, when there's nm to read them with.)
check() { # ours, the jar's name for it
	[ -n "$JAR" ] && command -v nm >/dev/null || return 0
	unzip -p "$JAR" "natives/ipa_rapier/$2" > "$WORK/stock" 2>/dev/null || return 0
	case $2 in *.so) ;; *) return 0 ;; esac # (nm reads ELF here; the cross-built others are from the same source)
	diff <(nm -D --defined-only "$WORK/stock" | awk '/Java_/{print $3}' | sort) \
		<(nm -D --defined-only "$1" | awk '/Java_/{print $3}' | sort) && echo "  $2: the same JNI functions as the jar's"
}

# The six, by the tools on this machine (as Immersive Portals' build-natives.sh does in its containers), with none of its own paths left in them.
here() {
	export RUSTFLAGS="--remap-path-prefix=${CARGO_HOME:-$HOME/.cargo}=/cargo --remap-path-prefix=${RUSTUP_HOME:-$HOME/.rustup}=/rustup --remap-path-prefix=$WORK=/io"
	# (Its containers' own.)
	export XWIN_ACCEPT_LICENSE=1 XWIN_SDK_VERSION=10.0.22621
	local flags=$RUSTFLAGS arch triple to="$WORK/src/src/main/resources/natives/ipa_rapier"
	cd "$WORK/src/natives/rapier"
	for arch in x86_64 aarch64; do
		rustup target add $arch-unknown-linux-gnu $arch-apple-darwin $arch-pc-windows-msvc
		triple=$arch-unknown-linux-gnu
		cargo zigbuild -q --release --target $triple.2.17
		cp ../target/$triple/release/libipa_rapier.so "$to/ipa_rapier_${arch}_linux.so"
		triple=$arch-apple-darwin
		RUSTFLAGS="$flags -Clink-arg=-Wl,-install_name,@rpath/libipa_rapier.dylib" cargo zigbuild -q --release --target $triple
		cp ../target/$triple/release/libipa_rapier.dylib "$to/ipa_rapier_${arch}_macos.dylib"
		triple=$arch-pc-windows-msvc
		cargo xwin build -q --release --target $triple
		cp ../target/$triple/release/ipa_rapier.dll "$to/ipa_rapier_${arch}_windows.dll"
	done
	cd "$ROOT"
}

if [ $ALL = 1 ]; then
	OUT="$ROOT/src/main/resources/natives/ipa_rapier_f64"
	mkdir -p "$OUT"
	# (Immersive Portals' cross-build, of the f64 feature: it builds the crate's default.)
	sed -i 's/^default = \["f32"\]/default = ["f64"]/' "$WORK/src/natives/rapier/Cargo.toml"
	if command -v docker >/dev/null; then
		# (Its images' toolchain by an argument of another name: the Rust base images set RUST_VERSION themselves, and an
		# ENV beats an ARG of its name, so they got the base's stable Rust, its cross targets on that, while cargo builds
		# with the pinned nightly, without them. Rebuilt so.)
		sed -i 's/ARG RUST_VERSION/ARG TOOLCHAIN/; s/\${RUST_VERSION}/${TOOLCHAIN}/g' "$WORK"/src/natives/container/*/Dockerfile
		sed -i 's/--build-arg "RUST_VERSION=/--build-arg "TOOLCHAIN=/' "$WORK/src/scripts/build-natives.sh"
		"$WORK/src/scripts/build-natives.sh" --images
	else
		here
	fi
	for f in "$WORK"/src/src/main/resources/natives/ipa_rapier/ipa_rapier_*; do
		cp "$f" "$OUT/"
		check "$OUT/$(basename "$f")" "$(basename "$f")"
	done
	cp "$WORK"/src/src/main/resources/natives/ipa_rapier/{LICENSE-RAPIER,THIRD-PARTY-LICENSES.txt} "$OUT/"
	cp "$WORK/src/LICENSE" "$OUT/LICENSE-POLYFORM-SHIELD"
	cp "$WORK/src/NOTICE" "$OUT/NOTICE"
	echo "$VERSION $(sha256sum "$HERE/f64.patch" | cut -d' ' -f1)" > "$OUT/BUILT-FOR"
	echo "bundled: $OUT ($(cat "$OUT/BUILT-FOR"))"
	exit 0
fi

OUT="$ROOT/build/ipa-rapier-f64"
mkdir -p "$OUT"
(cd "$WORK/src/natives" && cargo build -q -p ipa_rapier --release --no-default-features --features f64)
case "$(uname -s)-$(uname -m)" in
	Linux-x86_64) name=ipa_rapier_x86_64_linux.so; built=libipa_rapier.so ;;
	Linux-aarch64) name=ipa_rapier_aarch64_linux.so; built=libipa_rapier.so ;;
	Darwin-x86_64) name=ipa_rapier_x86_64_macos.dylib; built=libipa_rapier.dylib ;;
	Darwin-arm64) name=ipa_rapier_aarch64_macos.dylib; built=libipa_rapier.dylib ;;
	*) echo "no build for $(uname -s) $(uname -m)" >&2; exit 1 ;;
esac
ours="$OUT/${name/ipa_rapier/ipa_rapier_f64_$VERSION}"
cp "$WORK/src/natives/target/release/$built" "$ours"
check "$ours" "$name"
echo "-Dastronautics.physicsLibrary=$ours"

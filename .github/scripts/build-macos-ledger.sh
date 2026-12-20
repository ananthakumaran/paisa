#!/usr/bin/env bash
# Build Ledger for the current Mac with all third-party libraries linked statically.
set -euo pipefail

output=${1:?Usage: build-macos-ledger.sh OUTPUT}
output_dir=$(cd "$(dirname "$output")" && pwd)
output="$output_dir/$(basename "$output")"
work=$(mktemp -d "${RUNNER_TEMP:-${TMPDIR:-/tmp}}/paisa-ledger.XXXXXXXX")
trap 'rm -rf "$work"' EXIT
cd "$work"

jobs=${JOBS:-4}
ledger_version=3.4.1
boost_version=1.92.0
boost_prefix="$work/boost-static"
gmp=$(brew --prefix gmp)
mpfr=$(brew --prefix mpfr)
test -f "$gmp/lib/libgmp.a"
test -f "$mpfr/lib/libmpfr.a"

download() {
  local url=$1 digest=$2 archive=${1##*/}
  curl -fsSL --retry 2 -o "$archive" "$url"
  printf '%s  %s\n' "$digest" "$archive" | shasum -a 256 -c
}

download "https://github.com/ledger/ledger/archive/refs/tags/v$ledger_version.tar.gz" \
  1cf012cdc8445cab0efc445064ef9b2d3f46ed0165dae803c40fe3d2b23fdaad
download "https://github.com/boostorg/boost/releases/download/boost-$boost_version/boost-$boost_version-b2-nodocs.tar.xz" \
  ea7b982002cc9dfbe59b0b217b206f470dc75f3de0bb2973d844118934d82411

tar -xzf "v$ledger_version.tar.gz"
tar -xJf "boost-$boost_version-b2-nodocs.tar.xz"
(
  cd "boost-$boost_version"
  mkdir "$work/boost-home"
  export HOME="$work/boost-home" # Ignore user-config.jam.
  ./bootstrap.sh --with-toolset=clang --with-libraries=date_time,filesystem,iostreams,regex,test,nowide --prefix="$boost_prefix"
  # Do not pick up ICU or compression libraries from the build machine.
  ./b2 -d0 -j "$jobs" --layout=system --disable-icu -sNO_COMPRESSION=1 \
    toolset=clang target-os=darwin variant=release link=static threading=multi cxxstd=17 install
)

cmake -S "ledger-$ledger_version" -B ledger-build \
  -DCMAKE_BUILD_TYPE=Release -DBUILD_SHARED_LIBS=OFF -DBUILD_LIBRARY=OFF -DBUILD_DOCS=OFF \
  -DUSE_PYTHON=OFF -DUSE_GPGME=OFF -DCMAKE_DISABLE_FIND_PACKAGE_Python=ON \
  -DBoost_DIR="$boost_prefix/lib/cmake/Boost-$boost_version" -DBoost_USE_STATIC_LIBS=ON \
  -DBOOST_REGEX_UNICODE_RUNS=0 -DHAVE_EDIT=0 -DHAVE_READLINE=0 \
  -DGMP_PATH="$gmp/include" -DGMP_LIB="$gmp/lib/libgmp.a" \
  -DMPFR_PATH="$mpfr/include" -DMPFR_LIB="$mpfr/lib/libmpfr.a"
cmake --build ledger-build --target ledger --parallel "$jobs"

ledger="$work/ledger-build/ledger"
arch=$(lipo -archs "$ledger")
if [[ "$arch" != "$(uname -m)" ]]; then
  echo "Expected native Ledger architecture $(uname -m), got $arch" >&2
  exit 1
fi
links=$(otool -L "$ledger")
printf '%s\n' "$links"
if ! printf '%s\n' "$links" | awk 'NR > 1 && NF && $1 !~ /^\/(usr\/lib|System\/Library)\// { bad=1 } END { exit bad }'; then
  echo 'Unexpected non-system dylib in the bundled Ledger binary' >&2
  exit 1
fi
"$ledger" --version
balance=$("$ledger" --args-only --file - --no-total --balance-format '%(amount)\n' balance '^Assets:Cash$' <<'EOF'
2026-01-01 Opening balance
    Assets:Cash    $10.00
    Equity:Opening Balance
EOF
)
expected="\$10.00"
if [[ "$balance" != "$expected" ]]; then
  printf 'Expected Ledger balance %s, got %s\n' "$expected" "$balance" >&2
  exit 1
fi
cp "$ledger" "$output"

#!/bin/sh
# Builds, checks and (with --publish) releases the signed companion APK that libreboox bundles.
#
#   scripts/release.sh VERSION [--publish]
#
# VERSION must equal versionName in app/build.gradle.kts. The release signing key stays on this
# machine: Gradle reads ~/.local/share/libreboox-companion/signing/app.properties, and an unsigned
# build is refused. Without --publish nothing leaves the machine: the APK, its SHA-256 and its
# certificate SHA-256 land in dist/. With --publish (main must equal origin/main) gh creates the
# GitHub release with the APK and its tag vVERSION at HEAD. Last, it prints the companion.lock for
# the libreboox repository.
#
# Overridable: JAVA_HOME, ANDROID_HOME, BUILD_TOOLS (default: newest under $ANDROID_HOME/build-tools),
# GRADLE_FLAGS (for example --offline). Never calls sudo.
set -eu

repo=overcuriousity/libreboox-companion
die() { echo "release.sh: $*" >&2; exit 1; }
usage() { echo "Usage: scripts/release.sh VERSION [--publish]" >&2; exit 2; }

version=""
publish=0
for a in "$@"; do
  case "$a" in
    --publish) publish=1 ;;
    -h|--help) usage ;;
    -*) usage ;;
    *) [ -z "$version" ] || usage; version=$a ;;
  esac
done
[ -n "$version" ] || usage
case "$version" in *[!0-9A-Za-z.+-]*) die "VERSION has odd characters: $version" ;; esac

cd "$(dirname "$0")/.."

branch=$(git symbolic-ref --short -q HEAD || true)
[ "$branch" = main ] || die "release from main; this is ${branch:-a detached HEAD}."
[ -z "$(git status --porcelain)" ] || die "the working tree is not clean; commit or stash first."

gradle_file=app/build.gradle.kts
name=$(sed -n 's/.*versionName *= *"\([^"]*\)".*/\1/p' "$gradle_file" | head -n 1)
code=$(sed -n 's/.*versionCode *= *\([0-9][0-9]*\).*/\1/p' "$gradle_file" | head -n 1)
[ -n "$name" ] && [ -n "$code" ] || die "cannot read versionName and versionCode from $gradle_file."
[ "$version" = "$name" ] ||
  die "VERSION $version is not versionName $name in $gradle_file. Set versionName (and a higher versionCode) there and commit first."

JAVA_HOME=${JAVA_HOME:-$HOME/.local/share/jdks/jdk-17.0.21.1+2}
ANDROID_HOME=${ANDROID_HOME:-$HOME/Android/Sdk}
export JAVA_HOME ANDROID_HOME
[ -x "$JAVA_HOME/bin/java" ] || die "no JDK at JAVA_HOME=$JAVA_HOME."
if [ -z "${BUILD_TOOLS:-}" ]; then
  BUILD_TOOLS=$(find "$ANDROID_HOME/build-tools" -mindepth 1 -maxdepth 1 -type d 2>/dev/null | sort -V | tail -n 1)
fi
[ -x "${BUILD_TOOLS:-}/apksigner" ] || die "no apksigner in BUILD_TOOLS=${BUILD_TOOLS:-} (set ANDROID_HOME or BUILD_TOOLS)."
# aapt2 reads package and version from the built APK; without it nothing checks them.
[ -x "$BUILD_TOOLS/aapt2" ] || die "no aapt2 in BUILD_TOOLS=$BUILD_TOOLS; it checks the APK's package and version."

head=$(git rev-parse HEAD)
if [ "$publish" = 1 ]; then
  command -v gh >/dev/null 2>&1 || die "--publish needs gh."
  gh auth status >/dev/null 2>&1 || die "--publish needs gh signed in (gh auth login)."
  git fetch -q origin || die "git fetch origin failed."
  [ "$head" = "$(git rev-parse origin/main)" ] || die "HEAD is not origin/main: push main first."
  if git rev-parse -q --verify "refs/tags/v$version" >/dev/null; then
    die "the tag v$version exists already here; bump versionName and versionCode."
  fi
  remote_tag=$(git ls-remote --tags origin "refs/tags/v$version") || die "git ls-remote origin failed."
  [ -z "$remote_tag" ] || die "the tag v$version exists already on origin; bump versionName and versionCode."
fi

out=app/build/outputs/apk/release
# A stale signed APK from an earlier build must never pass for this one.
rm -rf "$out"
# shellcheck disable=SC2086 # GRADLE_FLAGS is a list of flags
./gradlew ${GRADLE_FLAGS:-} :app:testReleaseUnitTest :app:lintRelease :app:assembleRelease

if [ ! -f "$out/app-release.apk" ]; then
  [ -f "$out/app-release-unsigned.apk" ] &&
    die "the build is unsigned: ~/.local/share/libreboox-companion/signing/app.properties is missing (see libreboox's docs/guide.md, section 8)."
  die "no release APK in $out."
fi
apk=$out/app-release.apk

certs=$("$BUILD_TOOLS/apksigner" verify --print-certs "$apk") || die "apksigner verify refused $apk."
cert=$(printf '%s\n' "$certs" | sed -n 's/^Signer #1 certificate SHA-256 digest: *\([0-9a-f]\{64\}\).*/\1/p' | head -n 1)
[ -n "$cert" ] || die "apksigner printed no signer certificate for $apk."
signers=$(printf '%s\n' "$certs" | grep -c '^Signer #[0-9]* certificate SHA-256 digest:' || true)
[ "$signers" = 1 ] || die "$apk has $signers signers; libreboox expects exactly one."
badging=$("$BUILD_TOOLS/aapt2" dump badging "$apk" | head -n 1) || die "aapt2 dump badging cannot read $apk."
case "$badging" in
  *"name='dev.overcuriousity.libreboox.companion'"*"versionCode='$code'"*"versionName='$version'"*) ;;
  *) die "the APK does not say package dev.overcuriousity.libreboox.companion, version $version ($code): $badging" ;;
esac

mkdir -p dist
file=libreboox-companion-$version.apk
cp "$apk" "dist/$file"
sha=$(sha256sum "dist/$file" | cut -d' ' -f1)
printf '%s  %s\n' "$sha" "$file" >"dist/$file.sha256"
printf '%s\n' "$cert" >"dist/$file.cert-sha256"
echo "Built dist/$file"
echo "  SHA-256:             $sha"
echo "  Certificate SHA-256: $cert"

url=https://github.com/$repo/releases/download/v$version/$file
if [ "$publish" = 1 ]; then
  notes=dist/notes-$version.md
  if [ -f CHANGELOG.md ] && grep -q "^## \[$version\]" CHANGELOG.md; then
    awk -v v="$version" 'index($0, "## [" v "]") == 1 { f = 1; next } /^## \[/ { f = 0 } f' CHANGELOG.md >"$notes"
  else
    printf 'libreboox Companion %s.\n' "$version" >"$notes"
  fi
  printf '\nSHA-256 %s, signing certificate SHA-256 %s.\n' "$sha" "$cert" >>"$notes"
  # gh creates the tag at the commit that was built, on GitHub; nothing is pushed from here.
  if ! gh release create "v$version" "dist/$file" --repo "$repo" --target "$head" --title "v$version" --notes-file "$notes"; then
    echo "release.sh: gh release create failed. Once the cause is fixed, resume with:" >&2
    echo "  gh release create v$version dist/$file --repo $repo --target $head --title v$version --notes-file $notes" >&2
    exit 1
  fi
  git fetch -q origin "refs/tags/v$version:refs/tags/v$version" || echo "Note: could not fetch the new tag v$version; run git fetch --tags." >&2
  echo "Published $url"
else
  echo "Not published (no --publish): the url below exists only after scripts/release.sh $version --publish."
fi

echo ""
echo "companion.lock for the libreboox repository:"
echo ""
printf 'version=%s\nurl=%s\nsha256=%s\ncert_sha256=%s\n' "$version" "$url" "$sha" "$cert"

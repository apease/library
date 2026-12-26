#!/bin/sh
# Builds the release APK, checks it is signed with the release key (not the
# debug key), copies it to bin/home-library.apk and commits and pushes just
# that file, so it can be downloaded on a phone from GitHub.
#
# Usage: android/scripts/publish-apk.sh   (from anywhere in the repository)
set -e
repo=$(git -C "$(dirname "$0")" rev-parse --show-toplevel)
cd "$repo/android"

./gradlew -q assembleRelease
apk=app/build/outputs/apk/release/app-arm64-v8a-release.apk
[ -f "$apk" ] || { echo "No signed release APK at $apk. Has the release key been set up (scripts/create-release-key.sh)?" >&2; exit 1; }

apksigner=$(ls -d "${ANDROID_HOME:-$HOME/Android/Sdk}"/build-tools/*/apksigner 2>/dev/null | tail -1)
if [ -n "$apksigner" ]; then
    signer=$("$apksigner" verify --print-certs "$apk" | sed -n 's/^Signer #1 certificate DN: //p')
    case "$signer" in
        *"Android Debug"*) echo "Refusing to publish: $apk is signed with the debug key." >&2; exit 1 ;;
    esac
    echo "Signed by: $signer"
fi

version=$(sed -n 's/.*versionName = "\(.*\)".*/\1/p' app/build.gradle.kts)
cp "$apk" "$repo/bin/home-library.apk"
cd "$repo"
git add bin/home-library.apk
if git diff --cached --quiet -- bin/home-library.apk; then
    echo "bin/home-library.apk is already up to date; nothing to push."
    exit 0
fi
git commit -q -m "build: publish android apk $version" -m "Written with the help of a Frontier model LLM." -- bin/home-library.apk
git push -q
echo "Pushed bin/home-library.apk ($version)."
echo "Download on the phone (signed in to GitHub): https://github.com/apease/library/raw/main/bin/home-library.apk"

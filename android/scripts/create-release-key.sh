#!/bin/sh
# Creates the signing key for release APKs. keytool asks for the passwords;
# choose your own and keep them safe. Every future update must be signed
# with this same key, or phones will refuse to install it over the old app.
set -e
dir="$HOME/.android-keys"
store="$dir/home-library-release.jks"
if [ -e "$store" ]; then
    echo "$store already exists; refusing to overwrite it." >&2
    exit 1
fi
mkdir -p "$dir"
chmod 700 "$dir"
keytool -genkeypair -v -keystore "$store" -alias home-library \
    -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=Home Library"
chmod 600 "$store"
cat <<MSG

Created $store.

Add these lines to ~/.gradle/gradle.properties (create the file if needed),
replacing the placeholders with the passwords you just chose:

library.release.storeFile=$store
library.release.storePassword=<store password>
library.release.keyAlias=home-library
library.release.keyPassword=<key password>

Then build with:  cd android && ./gradlew assembleRelease
Back up $store and the passwords somewhere safe.
MSG

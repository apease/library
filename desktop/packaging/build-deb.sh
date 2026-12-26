#!/bin/sh
# Builds dist/library-desktop_<version>_all.deb from this checkout.
# Usage: packaging/build-deb.sh   (run from desktop/; needs dpkg-deb and python3)
set -e
umask 022
cd "$(dirname "$0")/.."
version=$(sed -n 's/^version = "\(.*\)"/\1/p' pyproject.toml)
stage=$(mktemp -d)
trap 'rm -rf "$stage"' EXIT

lib="$stage/usr/lib/python3/dist-packages"
mkdir -p "$lib" "$stage/usr/bin" "$stage/usr/share/applications" "$stage/usr/share/metainfo" \
    "$stage/usr/share/icons/hicolor/scalable/apps" "$stage/usr/share/doc/library-desktop" "$stage/usr/share/man/man1" \
    "$stage/DEBIAN"
find library_desktop -name '*.py' -o -name '*.sql' | while read -r f; do
    install -D -m 644 "$f" "$lib/$f"
done

cat > "$stage/usr/bin/library-desktop" <<'SH'
#!/usr/bin/python3
import sys

from library_desktop.app import main

sys.exit(main())
SH
cat > "$stage/usr/bin/library-desktop-sync" <<'SH'
#!/usr/bin/python3
import sys

from library_desktop.sync.__main__ import main

sys.exit(main())
SH
chmod 755 "$stage/usr/bin/library-desktop" "$stage/usr/bin/library-desktop-sync"
install -m 644 packaging/org.home.library.desktop "$stage/usr/share/applications/"
install -m 644 packaging/org.home.library.metainfo.xml "$stage/usr/share/metainfo/"
install -m 644 packaging/org.home.library.svg "$stage/usr/share/icons/hicolor/scalable/apps/"
install -m 644 packaging/copyright "$stage/usr/share/doc/library-desktop/copyright"
gzip -9n < packaging/changelog > "$stage/usr/share/doc/library-desktop/changelog.gz"
for page in library-desktop library-desktop-sync; do
    gzip -9n < "packaging/$page.1" > "$stage/usr/share/man/man1/$page.1.gz"
done
chmod 644 "$stage"/usr/share/doc/library-desktop/changelog.gz "$stage"/usr/share/man/man1/*.gz

size=$(du -sk "$stage/usr" | cut -f1)
cat > "$stage/DEBIAN/control" <<CTRL
Package: library-desktop
Version: $version
Architecture: all
Section: utils
Priority: optional
Maintainer: Home Library <apease@users.noreply.github.com>
Installed-Size: $size
Depends: python3 (>= 3.12), python3-gi, gir1.2-gtk-4.0, gir1.2-adw-1 (>= 1.5), gir1.2-gstreamer-1.0, gir1.2-gst-plugins-base-1.0, gstreamer1.0-plugins-good, python3-pil, python3-pyzbar, libtesseract5, tesseract-ocr-eng
Recommends: python3-qrcode
Description: Home library filing system
 Catalogue the books you own and track where each one is: home, work,
 ranch, loaned (and to whom) or elsewhere. Add books by scanning their
 barcode with a webcam or a photo, by photographing the cover, or by
 hand, and sync with the Home Library Android app over the home network.
CTRL
cat > "$stage/DEBIAN/postinst" <<'SH'
#!/bin/sh
set -e
if [ "$1" = configure ] && command -v py3compile >/dev/null 2>&1; then
    py3compile -q /usr/lib/python3/dist-packages/library_desktop
fi
SH
cat > "$stage/DEBIAN/prerm" <<'SH'
#!/bin/sh
set -e
if command -v py3clean >/dev/null 2>&1; then
    py3clean /usr/lib/python3/dist-packages/library_desktop
fi
SH
chmod 755 "$stage/DEBIAN/postinst" "$stage/DEBIAN/prerm"

mkdir -p dist
out="dist/library-desktop_${version}_all.deb"
find "$stage" -type d -exec chmod 755 {} +
dpkg-deb --root-owner-group --build "$stage" "$out" >/dev/null
echo "$out"

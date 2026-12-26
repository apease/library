#!/bin/sh
# Installs dist/library-desktop_*_all.deb in a fresh Ubuntu 24.04 container,
# runs the installed commands, starts the GUI on a private display with the
# camera off, and removes the package again. Needs Docker; run from desktop/.
set -e
cd "$(dirname "$0")/.."
deb=$(ls dist/library-desktop_*_all.deb | tail -1)
docker run --rm -v "$PWD/dist:/deb:ro" ubuntu:24.04 bash -c '
export DEBIAN_FRONTEND=noninteractive
apt-get update -qq
apt-get install -y -qq "/deb/'"$(basename "$deb")"'" libgtk-4-bin >/tmp/apt.log 2>&1 || { tail -20 /tmp/apt.log; exit 1; }
echo "installed library-desktop $(dpkg-query -W -f="\${Version}" library-desktop)"
cd /tmp
library-desktop-sync --help >/dev/null && echo "library-desktop-sync runs"
python3 -c "import library_desktop.ui.application, library_desktop.scan.ocr as o; o.Tesseract().close()" && echo "GTK UI and Tesseract OK"
gtk4-broadwayd :5 >/dev/null 2>&1 &
sleep 1
GDK_BACKEND=broadway BROADWAY_DISPLAY=:5 LIBRARY_CAMERA=off timeout 6 library-desktop >/tmp/gui.log 2>&1
code=$?
[ "$code" -eq 124 ] && echo "GUI started and kept running" || { echo "GUI exited early ($code)"; cat /tmp/gui.log; exit 1; }
apt-get remove -y -qq library-desktop >/dev/null 2>&1
[ ! -e /usr/lib/python3/dist-packages/library_desktop ] && echo "removed cleanly"
'

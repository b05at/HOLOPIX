#!/bin/sh
# Macht das von jpackage erzeugte .deb portabler:
#  1. Abhängigkeiten ohne "t64"-Suffix (Ubuntu 24.04/Debian 13 stellen die alten Namen bereit,
#     ältere Systeme wie Ubuntu 22.04, Debian 12 oder Mint 21 kennen nur die alten Namen).
#  2. Startmenü-Eintrag: schlägt xdg-desktop-menu fehl, wird die .desktop-Datei direkt kopiert,
#     statt die ganze Installation abzubrechen.
# Aufruf: fix-deb.sh <eingabe.deb> <ausgabe.deb>
set -e
in="$1"; out="$2"
tmp=$(mktemp -d)
dpkg-deb -R "$in" "$tmp/pkg"
sed -i -E '/^Depends:/ s/([a-z0-9.+-]+)t64([ ,]|$)/\1\2/g' "$tmp/pkg/DEBIAN/control"
desk=/opt/holopix/lib/holopix-HOLOPIX.desktop
sed -i "s|^xdg-desktop-menu install $desk\$|xdg-desktop-menu install $desk 2>/dev/null \|\| { mkdir -p /usr/share/applications \&\& cp $desk /usr/share/applications/holopix-HOLOPIX.desktop; }|" "$tmp/pkg/DEBIAN/postinst"
sed -i "s|^xdg-desktop-menu uninstall $desk\$|xdg-desktop-menu uninstall $desk 2>/dev/null \|\| true; rm -f /usr/share/applications/holopix-HOLOPIX.desktop|" "$tmp/pkg/DEBIAN/prerm"
grep -q "|| {" "$tmp/pkg/DEBIAN/postinst"
grep -q "|| true" "$tmp/pkg/DEBIAN/prerm"
dpkg-deb --root-owner-group -Zxz --build "$tmp/pkg" "$out" >/dev/null
rm -rf "$tmp"
dpkg-deb -f "$out" Depends

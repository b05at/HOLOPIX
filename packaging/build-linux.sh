#!/bin/sh
# Baut holopix .deb und .rpm, die die Java-Laufzeit der Distribution verwenden.
# Aufruf: sh packaging/build-linux.sh VERSION [LIBDIR] [OUTDIR]
#   LIBDIR: Ordner mit allen .jar-Dateien (Standard: desktop/build/linux/lib, aus ./gradlew :desktop:linuxLib)
set -eu
VER="$1"
LIBDIR="${2:-desktop/build/linux/lib}"
OUT="${3:-dist}"
HERE=$(cd "$(dirname "$0")" && pwd)
ROOT=$(cd "$HERE/.." && pwd)
WORK=$(mktemp -d)
trap 'rm -rf "$WORK"' EXIT
mkdir -p "$OUT"; OUT=$(cd "$OUT" && pwd)

# ---- gemeinsamer Dateibaum ----
T="$WORK/tree"
install -d "$T/usr/share/holopix/lib" "$T/usr/bin" "$T/usr/share/applications" \
           "$T/usr/share/icons/hicolor/256x256/apps" "$T/usr/share/icons/hicolor/512x512/apps" \
           "$T/usr/share/doc/holopix"
install -m 644 "$LIBDIR"/*.jar "$T/usr/share/holopix/lib/"
install -m 755 "$HERE/holopix.sh" "$T/usr/bin/holopix"
# Alter Startpfad (Versionen bis 1.0.27 mit eigener Java-Laufzeit): Autostart & Neustart nach Update laufen weiter
install -d "$T/opt/holopix/bin"; ln -s /usr/bin/holopix "$T/opt/holopix/bin/HOLOPIX"
install -m 644 "$HERE/holopix.desktop" "$T/usr/share/applications/holopix.desktop"
install -m 644 "$ROOT/desktop/src/main/resources/holopix.png" "$T/usr/share/icons/hicolor/256x256/apps/holopix.png"
install -m 644 "$ROOT/desktop/icon.png" "$T/usr/share/icons/hicolor/512x512/apps/holopix.png"
printf 'HOLOPIX %s – https://github.com/b05at/HOLOPIX\n' "$VER" > "$T/usr/share/doc/holopix/README"

SUMMARY="Foto-Collage als Bildschirmschoner"
DESC="HOLOPIX zeigt nach einstellbarer Leerlaufzeit eine Foto-Collage aus lokalen Ordnern oder SMB-Freigaben, mit Zeitplan, Uhr und optionalem Wetter."

# ---- .deb ----
D="$WORK/deb"; cp -a "$T" "$D"; install -d "$D/DEBIAN"
SIZE=$(du -sk "$D/usr" | cut -f1)
cat > "$D/DEBIAN/control" <<CTL
Package: holopix
Version: $VER
Architecture: amd64
Maintainer: b05at <b05at@users.noreply.github.com>
Installed-Size: $SIZE
Section: graphics
Priority: optional
Depends: default-jre (>= 2:1.17) | openjdk-25-jre | openjdk-21-jre | openjdk-17-jre
Recommends: xprintidle, libglib2.0-bin
Suggests: zenity
Homepage: https://github.com/b05at/HOLOPIX
Description: $SUMMARY
 $DESC
CTL
for s in postinst postrm; do
cat > "$D/DEBIAN/$s" <<'SCR'
#!/bin/sh
set -e
command -v update-desktop-database >/dev/null 2>&1 && update-desktop-database -q /usr/share/applications || true
command -v gtk-update-icon-cache >/dev/null 2>&1 && gtk-update-icon-cache -q -t -f /usr/share/icons/hicolor || true
exit 0
SCR
chmod 755 "$D/DEBIAN/$s"
done
dpkg-deb --root-owner-group -Zxz --build "$D" "$OUT/HOLOPIX-$VER-linux-amd64.deb"

# ---- .rpm ----
if command -v rpmbuild >/dev/null 2>&1; then
R="$WORK/rpm"; mkdir -p "$R/SPECS" "$R/BUILD" "$R/RPMS" "$R/SOURCES" "$R/SRPMS"
cat > "$R/SPECS/holopix.spec" <<SPEC
Name:           holopix
Version:        $VER
Release:        1
Summary:        $SUMMARY
License:        Proprietary
URL:            https://github.com/b05at/HOLOPIX
BuildArch:      x86_64
AutoReqProv:    no
Requires:       (java-25-openjdk or java-21-openjdk or java-17-openjdk or java-latest-openjdk)
Recommends:     xprintidle

%global debug_package %{nil}
%global __os_install_post %{nil}

%description
$DESC

%install
mkdir -p %{buildroot}
cp -a $T/. %{buildroot}/

%post
update-desktop-database -q /usr/share/applications >/dev/null 2>&1 || :
gtk-update-icon-cache -q -t -f /usr/share/icons/hicolor >/dev/null 2>&1 || :

%postun
update-desktop-database -q /usr/share/applications >/dev/null 2>&1 || :
gtk-update-icon-cache -q -t -f /usr/share/icons/hicolor >/dev/null 2>&1 || :

%files
/usr/bin/holopix
/opt/holopix
/usr/share/holopix
/usr/share/applications/holopix.desktop
/usr/share/icons/hicolor/256x256/apps/holopix.png
/usr/share/icons/hicolor/512x512/apps/holopix.png
%doc /usr/share/doc/holopix/README
SPEC
rpmbuild --define "_topdir $R" -bb "$R/SPECS/holopix.spec" >/dev/null
cp "$R"/RPMS/x86_64/*.rpm "$OUT/HOLOPIX-$VER-linux-x86_64.rpm"
else
echo "rpmbuild fehlt – .rpm übersprungen" >&2
fi
ls -la "$OUT"

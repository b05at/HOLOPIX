#!/bin/sh
# HOLOPIX-Starter: nutzt die Java-Laufzeit der Distribution (Java 17 oder neuer, mit Grafik/AWT).
LIB=/usr/share/holopix/lib

ok() { # $1 = java-Programm; Version >= 17 und nicht "headless"
    [ -x "$1" ] || return 1
    home=$(dirname "$(dirname "$(readlink -f "$1")")")
    [ -e "$home/lib/libawt_xawt.so" ] || return 1
    v=$("$1" -XshowSettings:properties -version 2>&1 | sed -n 's/^ *java\.specification\.version = //p' | head -1)
    [ -n "$v" ] && [ "${v%%.*}" -ge 17 ] 2>/dev/null
}

J=""
for c in "${HOLOPIX_JAVA:-}" "${JAVA_HOME:+$JAVA_HOME/bin/java}" \
         $(ls -d /usr/lib/jvm/java-25-openjdk* /usr/lib/jvm/java-21-openjdk* /usr/lib/jvm/java-17-openjdk* \
                 /usr/lib/jvm/jre-25* /usr/lib/jvm/jre-21* /usr/lib/jvm/jre-17* /usr/lib/jvm/* 2>/dev/null | sed 's|$|/bin/java|') \
         "$(command -v java 2>/dev/null)"; do
    [ -n "$c" ] && ok "$c" && { J="$c"; break; }
done

if [ -z "$J" ]; then
    msg="HOLOPIX braucht Java 17 oder neuer (nicht die headless-Variante). Debian/Ubuntu: sudo apt install openjdk-17-jre – Fedora: sudo dnf install java-21-openjdk"
    echo "$msg" >&2
    command -v notify-send >/dev/null 2>&1 && notify-send -i holopix "HOLOPIX" "$msg"
    exit 1
fi

exec "$J" -Dfile.encoding=UTF-8 -Dholopix.launcher=/usr/bin/holopix \
    -Dcompose.application.configure.swing.globals=true \
    -cp "$LIB/*" at.b05.holopix.desktop.MainKt "$@"

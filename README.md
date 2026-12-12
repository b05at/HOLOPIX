# HOLOPIX

Foto-Collage als Bildschirmschoner für Android-Tablets (ab Android 10). HOLOPIX hat nur eine Einstellungsseite, läuft im Hintergrund und zeigt nach der eingestellten Zeit ohne Bedienung eine Vollbild-Collage – über jeder App. Antippen beendet den Bildschirmschoner und man ist wieder in der vorherigen App.

## Funktionen
| Bereich | Umsetzung |
|---|---|
| Hintergrunddienst | Vordergrunddienst mit dezenter Benachrichtigung („HOLOPIX aktiv“, Knopf „Jetzt starten“). Ein unsichtbares 1-Pixel-Overlay erkennt jede Berührung auf dem Bildschirm; nach X Minuten ohne Berührung startet der Bildschirmschoner. Startet nach Neustart des Geräts und nach Updates automatisch. |
| Optionen | Leerlaufzeit, Display nicht ausschalten (solange HOLOPIX aktiv ist), nicht während Musik/Video, nur beim Laden. |
| Display-Zeitplan | Pro Wochentag mehrere An-Zeiträume. Zu Beginn weckt HOLOPIX das Display (exakter Wecker, startet den Bildschirmschoner direkt dank „Über anderen Apps einblenden“; immer über Vollbild-Benachrichtigung wie Wecker-Apps, zusätzlich direkter Start; Android 14 setzt die Berechtigung bei Updates zurück – HOLOPIX erinnert dann per Benachrichtigung) und startet den Bildschirmschoner. Außerhalb eines Zeitraums wird das Display nicht geweckt oder wach gehalten: von Hand eingeschaltet startet der Bildschirmschoner nach der Leerlaufzeit trotzdem, Android schaltet nach seinem Bildschirm-Zeitlimit ab. Pro Zeitraum schaltbar „nur Display“: zur Startzeit wird nur das Display eingeschaltet und wach gehalten, ohne Bildschirmschoner. Tag nicht angehakt oder ohne Zeitraum = Display bleibt aus, ganztägig an = Zeitraum 00:00–00:00. Test-Knopf und Berechtigungs-Checkliste. |
| Besuchermodus | Konfetti-Symbol oben, Schalter oder Knopf in der Benachrichtigung: Display und Bildschirmschoner bleiben unbegrenzt an, Zeitplan pausiert, und der Kiosk-Modus ist automatisch mit an. Beenden mit 4× Tippen (+ PIN, falls vergeben) – danach gilt wieder der Zeitplan. |
| Kiosk-Modus | Schloss-Symbol oben oder Schalter: das Tablet zeigt nur den Bildschirmschoner – sobald das Display an ist, sofort; Antippen und Tasten beenden ihn nicht, erst 4× schnelles Tippen schaltet den Kiosk-Modus aus – optional erst nach Eingabe einer PIN (in den Einstellungen vergeben, ändern, entfernen; gespeichert nur als Hash). Display-Zeitplan, Wecken und Android-Zeitlimit bleiben unverändert. |
| Sperrbildschirm überspringen | Bildschirmschoner erscheint über dem Sperrbildschirm; eine Wischsperre ohne PIN wird beim Einschalten und Beenden automatisch weggeblendet. |
| Fotoquellen | **Ordner am Gerät** (Galerie/Kamera/Album-Ordner über die Android-Ordnerauswahl, mehrere möglich, ohne Speicher-Berechtigung) und/oder **SMB-Freigabe** (SMB2/3 über jcifs-ng, optional SMB1/Gast) mit Schritt-für-Schritt-Verbindungstest. Beide werden gemischt. |
| Smarte Collage | Passt sich an jeden Bildschirm an: aus Größe (dp) und Format folgt die Fotoanzahl (Handy 2, 8"-Tablet 4, 10"+ bis 6, in den Einstellungen begrenzbar) und die Mindestgröße einer Kachel. **Keine schmalen Streifen:** jede Kachel hat mindestens ⅓ der kurzen Bildschirmseite und 12 % der Fläche. Bewertet werden alle Anordnungen (Guillotine-Bäume, bis 5 Fotos vollständig, darüber Zufallssuche mit Nachbesserung) mit den echten Kachelgrößen. **Zwei Durchgänge:** erst nach Format, dann – sobald die Fotos geladen und analysiert sind – noch einmal so, dass kein Gesicht und möglichst auch das Hauptmotiv nicht abgeschnitten wird; Ausschnitt und Zoom liegen auf den Gesichtern bzw. dem Motiv. **Abwechslung:** Beschnitt bis ca. 7 % zählt nicht (der Zoom nimmt mehr weg), dafür wechseln Fotoanzahl und Aufbau, die letzten drei Anordnungen werden gemieden, gelegentlich füllt ein Einzelfoto den Bildschirm. **Auswahl:** Ordner werden mit der Wurzel ihrer Fotoanzahl gewichtet (ein riesiger Kamera-Ordner verdrängt kleine Alben nicht), derselbe Ordner kommt nicht zweimal hintereinander, Partner stammen aus demselben Ordner. **Keine Doppelten:** Serienbilder (innerhalb von 90 s) und Fotos mit sehr ähnlichem Bildaufbau und Farben (gleiche Szene) kommen nicht gemeinsam in eine Collage. Eine Collage füllt den Bildschirm immer ganz – unscharfe Ränder gibt es nur bei einem einzelnen Foto, das sonst zu stark beschnitten würde. |
| Ordner ausschließen | Einzelne Ordner samt Unterordnern von der Anzeige ausnehmen – für Ordner am Gerät und auf der SMB-Freigabe: Ordnerbaum beider Quellen mit Fotoanzahl und Suche, Haken raus = nicht zeigen. Wirkt sofort; ausgeschlossene Ordner werden auch nicht mehr durchsucht. |
| Overlay | Uhr, Datum, Bildunterschrift (Ordner & Aufnahmedatum) einzeln schaltbar; Position (5 Ecken/Mitte oder geteilt) und Größe wählbar. Einbrennschutz: Uhr, Datum und Wetter wandern langsam und ruckfrei (Bahn wiederholt sich erst nach Stunden) und wechseln alle 30 Minuten die Seite. |
| Wetter-Widget (optional) | Open-Meteo (kostenlos, ohne Schlüssel) als Zeile im Bildschirmschoner – ausführlich (Zustand, Min/Max, Regen) oder kompakt (nur Symbol + aktuelle Temperatur), keine eigene Seite. |
| Updater | Prüft `github.com/b05at/HOLOPIX/releases/latest`, meldet neue Versionen per Benachrichtigung und installiert sie aus den Einstellungen. |
| Absturzprotokoll | Speichert den letzten Absturz (in den Einstellungen anzeigen/kopieren) und startet den Dienst neu. |

Farben farbenblind-freundlich (kein Rot, Hinweise in Orange).

## Einrichtung am Tablet
1. APK aus den Releases installieren, HOLOPIX öffnen.
2. Unter *Automatisch starten* die Berechtigungen erlauben: **Über anderen Apps einblenden** (Pflicht), Akku-Optimierung aus, Benachrichtigungen.
3. Fotoquelle wählen (Ordner und/oder SMB), „Jetzt starten“ zum Testen.
4. „HOLOPIX im Hintergrund aktiv“ einschalten.

## Build & Release
GitHub Actions (`.github/workflows/release.yml`) baut bei jedem Push auf `main` eine signierte APK und veröffentlicht sie als Release `v1.0.<Lauf>`. Signiert wird immer mit `keystore/holopix.jks` (oder eigenem Schlüssel über die Secrets `HOLOPIX_KEYSTORE_*`), damit In-App-Updates funktionieren.

## Lokale KI: Gesichter & Hauptmotiv
Auf dem Tablet und unter Linux analysieren zwei kleine KI-Modelle jedes Foto – **vollständig offline**, nichts verlässt das Gerät:

| Modell | Aufgabe | Größe | Lizenz |
|---|---|---|---|
| [YuNet](https://github.com/ShiqiYu/libfacedetection.train) | Gesichter (auch seitlich, klein, mit Brille), auf den ganzen Kopf erweitert; kleine Gesichter im Hintergrund zählen nicht | 0,3 MB | BSD-3 |
| [U²-Net-p](https://github.com/xuebinqin/U-2-Net) | Hauptmotiv (Salienz): Menschen, Tiere, Gegenstände, Gebäude | 4,4 MB | Apache-2.0 |

Damit wählt die Collage Kacheln, in die Gesichter **und** Motiv passen, und legt Ausschnitt und Zoom darauf (ohne Gesichter auf den Schwerpunkt des Motivs). Würde ein Einzelfoto das Motiv stark beschneiden, wird es ganz mit unscharfem Rand gezeigt. Laufzeit: [ONNX Runtime](https://onnxruntime.ai) (CPU, 2 Threads). Ein Foto braucht auf einem Intel N100 grob 0,2–0,4 s, auf einem Tablet grob 0,5–1,5 s – und wird nur **einmal** analysiert (Ergebnis wird gemerkt). In den Einstellungen unter „Ablauf“ abschaltbar; ohne KI nutzt Android die einfache eingebaute Gesichtserkennung. Die APK enthält die KI für ARM-Geräte (arm64-v8a, armeabi-v7a).

## HOLOPIX für Linux (.deb / .rpm)
Jedes Release enthält neben der APK auch (für 64-Bit-PCs, x86_64) `HOLOPIX-<Version>-linux-amd64.deb` (Debian, Ubuntu, Mint …) und `HOLOPIX-<Version>-linux-x86_64.rpm` (Fedora, openSUSE …).

```
sudo apt install ./HOLOPIX-1.0.x-linux-amd64.deb      # Debian/Ubuntu
sudo dnf install ./HOLOPIX-1.0.x-linux-x86_64.rpm     # Fedora
```

### Abhängigkeiten
HOLOPIX bringt **keine eigene Java-Laufzeit** mit, sondern verwendet die der Distribution. Sicherheitsupdates für Java kommen damit ganz normal über `apt upgrade` / `dnf upgrade` – HOLOPIX muss dafür nicht neu gebaut werden.

| | Debian / Ubuntu / Mint (.deb) | Fedora / RHEL (.rpm) |
|---|---|---|
| **Pflicht:** Java 17 oder neuer, mit Grafik (nicht `-headless`) | `default-jre` (oder `openjdk-17-jre`, `openjdk-21-jre`, `openjdk-25-jre`) | `java-21-openjdk` (oder `java-17-openjdk`, `java-25-openjdk`, `java-latest-openjdk`) |
| Empfohlen: Leerlauf-Erkennung unter X11 | `xprintidle` | `xprintidle` |
| Empfohlen: GNOME-Leerlauf/Wecken (`gdbus`) | `libglib2.0-bin` | `glib2` (meist schon installiert) |
| Optional: Ordnerauswahl im Systemdialog | `zenity` (GNOME) bzw. `kdialog` (KDE) | `zenity` bzw. `kdialog` |

`apt` und `dnf` installieren die Pflicht-Abhängigkeit automatisch mit. **openSUSE:** dort heißen die Pakete `java-21-openjdk` usw. ebenfalls, bei Bedarf mit `sudo zypper install java-21-openjdk` vorher installieren und das .rpm dann mit `sudo zypper install --allow-unsigned-rpm ./HOLOPIX-….rpm`.

Welche Java-Installation verwendet wird: `HOLOPIX_JAVA` (Pfad zu `java`), sonst `JAVA_HOME`, sonst die neueste unter `/usr/lib/jvm`, sonst `java` im Pfad. Findet der Starter kein passendes Java, meldet er das mit einem Hinweis, welches Paket fehlt. Programmdateien liegen in `/usr/share/holopix`, der Starter ist `/usr/bin/holopix`.

**Wayland:** Läuft über XWayland. Unter GNOME und KDE funktionieren Leerlauf-Erkennung und Bildschirmschoner; auf wlroots-Desktops (Sway, Hyprland …) gibt es keine Leerlauf-Schnittstelle, dort reagiert HOLOPIX nur auf Mausbewegung. `xset` (Display wecken) wirkt unter Wayland nicht, GNOME/KDE werden stattdessen über D-Bus geweckt.

Gebaut mit Compose for Desktop aus **demselben Code** wie die Android-App (Collage-Algorithmus, Zeitplan, Ordner-Ausnahmen, Wetter, Bildschirmschoner-Darstellung, PIN-Feld – siehe `desktop/build.gradle.kts`).

| Funktion | Unter Linux |
|---|---|
| Hintergrund & Start | Läuft nach dem Anmelden im Hintergrund (Autostart abschaltbar), Symbol in der Leiste (wo unterstützt), Einstellungen über das Startmenü. Startet nach X Minuten ohne Tastatur/Maus den Bildschirmschoner – auf allen Bildschirmen, jeweils mit eigener Collage. Maus bewegen, klicken oder Taste beendet ihn. |
| Leerlauf-Erkennung | GNOME (Wayland/X11) über Mutter, X11 über `xprintidle`, KDE & andere über `org.freedesktop.ScreenSaver`; Notlösung: nur Mausbewegung. |
| Fotoquellen | Ordner am Rechner (auch eingebundene Netzlaufwerke) und SMB-Freigabe mit Verbindungstest; JPEG, PNG, WebP, BMP, GIF mit EXIF-Drehung. HEIC kann Java nicht lesen. Ordner ausschließen wie auf Android. |
| Collage & Overlay | Gleicher Algorithmus und gleiche Darstellung wie auf dem Tablet, inkl. lokaler KI für Gesichter und Hauptmotiv; Uhr, Datum, Bildunterschrift, Wetter-Widget, Einbrennschutz. |
| Display-Zeitplan | Zeiträume je Wochentag inkl. „nur Display“; zu Beginn weckt HOLOPIX das Display (xset/GNOME/KDE) und startet den Bildschirmschoner, im Zeitraum wird die Bildschirmsperre des Systems verhindert (gnome-session-inhibit, kde-inhibit oder systemd-inhibit), außerhalb schaltet das System nach seinem Zeitlimit ab. Optional Sperre aufheben beim Wecken (`loginctl unlock-session`). Der Rechner muss laufen (kein Ruhezustand). |
| Besucher- & Kiosk-Modus | Wie auf Android, inkl. 4× klicken + PIN zum Beenden. Kiosk ist unter Linux kein Sicherheitsschutz (andere Tastenkürzer des Desktops bleiben möglich). |
| Weitere Optionen | Nicht starten, während Musik/Video läuft (MPRIS), nur am Netzteil (Laptop), hell/dunkel. |
| Updates | Prüft die Releases, lädt das passende Paket und installiert es nach Passwortabfrage (pkexec), danach Neustart. |

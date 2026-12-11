# Diawars Client

## Bilder hochladen

Lege Bilder (PNG/JPG/...) in den Ordner `diawars-images` in deinem
Minecraft-Verzeichnis oder wähle über das Menü einen beliebigen Pfad.
Mit den Knöpfen wechselst du zwischen Game-Ordner, Bilder-Ordner und
Downloads; „Aktualisieren“ lädt die Dateiliste neu. Die Systemordner
folgen der OS-Konfiguration (XDG `user-dirs.dirs` auf Linux, sonst
`~/Pictures` bzw. `~/Downloads`). Öffne den Upload über das Bilder-Menü
auf dem Server oder mit `/image upload`. Die Mod sendet das Bild in
Originalqualität (nur bei Übergröße verkleinert) stückweise als
`diawars:image`-Paket an den Server; die 128x128-Kartenvorschau leitet
der Server selbst ab. Vor dem Senden wählst du im Zuschneide-Menü den
Ausschnitt: ziehen zum Verschieben, Ecken ziehen, Mausrad oder −/+ für
die Größe, Pfeiltasten (Shift = 10px) zum Feinverschieben. Optional
lässt sich die Auswahl in Zeilen×Spalten Bilder aufteilen. Die Antwort
kommt im Chat; mit `/image get <datei>` oder über das Bilder-Menü
erhältst du die Karte.

## Eingabe-Dialoge

Fragt der Server nach einer Eingabe (z. B. Bug-Beschreibung, Spielername
beim Vault, Eventname), öffnet die Mod automatisch einen Eingabe-Dialog
(`diawars:text_input`, JSON mit Befehlspräfix, Titel, Beschriftung, Hinweis
und Maximal-Länge). Mit "Senden" oder Enter läuft der Text dann durch die
Mod direkt als Befehl weiter (`sendCommand`), genau als hätte der Spieler
den Befehl selbst im Chat getippt.

## Setup

For setup instructions, please see the [Fabric Documentation page](https://docs.fabricmc.net/develop/getting-started/creating-a-project#setting-up) related to the IDE that you are using.

## License

This template is available under the CC0 license. Feel free to learn from it and incorporate it in your own projects.

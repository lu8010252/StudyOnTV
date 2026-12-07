<div align="center">

# StudyOnTV · Tablet / Smartphone / Android TV

### Erst lernen, dann fernsehen · Bildschirmzeit für Kinder sinnvoll gestalten

**Android TV & Google TV Kindersicherung · Bildschirmzeit Kinder begrenzen · Offline-Quiz & Karteikarten (Spaced Repetition)**

[![Stars](https://img.shields.io/github/stars/chadyi/StudyOnTV?style=for-the-badge&logo=github&label=Stars)](https://github.com/chadyi/StudyOnTV/stargazers)
[![Release](https://img.shields.io/github/v/release/chadyi/StudyOnTV?style=for-the-badge&label=Release)](https://github.com/chadyi/StudyOnTV/releases/latest)
[![Website](https://img.shields.io/badge/Website-Live%20Demo-d8f45c?style=for-the-badge)](https://chadyi.github.io/StudyOnTV/en/)
[![Platform](https://img.shields.io/badge/Android-5.0%2B-3DDC84?style=for-the-badge&logo=android)](https://github.com/chadyi/StudyOnTV)
[![License](https://img.shields.io/badge/license-Personal%20Use%20Only-orange?style=for-the-badge)](./LICENSE)

</div>

---

[简体中文](./README.md) · [繁體中文](./README.zh-TW.md) · [English](./README.en.md) · [Tiếng Việt](./README.vi.md) · [日本語](./README.ja.md) · [한국어](./README.ko.md) · [Español](./README.es.md) · [Français](./README.fr.md) · **Deutsch** · [Русский](./README.ru.md) · [ไทย](./README.th.md) · [Bahasa Indonesia](./README.id.md)

---

**StudyOnTV** ist eine lokale Lern- und Bildschirmzeit-App für Android-Tablets, Smartphones, **Android TV** und **Google TV** – ganz ohne eigenen Server oder Cloud-Zwang. Kinder lösen zuerst Lernaufgaben (Offline-Quiz oder Karteikarten mit Spaced Repetition) und schalten sich damit Bildschirmzeit frei. Ist die Zeit abgelaufen, erscheint automatisch die nächste Lernaufgabe.

## Download & Installation

Wählen Sie das passende APK für Ihr Gerät – alle Editionen teilen sich dasselbe Fragenbank- und Regelformat:

- [**GitHub Releases (Offizieller Download – alle APKs)**](https://github.com/chadyi/StudyOnTV/releases/latest)
  - **TV-Edition**: Für Android TV, Google TV, TV-Boxen und Beamer (optimiert für die Fernbedienung).
  - **Smartphone- / Tablet-Edition**: Für Android-Smartphones und -Tablets der Kinder (Touch, Handschrift, Spracheingabe).
  - **Eltern-App (`StudyOnTV Eltern`)**: Optional für das Android-Smartphone der Eltern – erkennt Geräte im Heim-WLAN automatisch und ermöglicht die drahtlose Installation sowie Berechtigungsvergabe auf dem Fernseher ohne USB-Stick oder PC.
  - **DSGVO-freundliche Local-Only Datenschutz-Edition (`-PlocalOnly=true`)**: Komplett ohne ausgehende Internetverbindungen, ohne Online-Updateprüfung und ohne Telemetrie – 100 % lokal im Heimnetzwerk.

**Kurzanleitung:**
- **Smartphone / Tablet für Kinder**: Mobile-APK direkt herunterladen und installieren.
- **Android TV / Google TV**: Über die Eltern-App im selben WLAN drahtlos installieren und Berechtigungen einrichten – oder klassisch per USB-Stick / ADB.
- **iPhone / Mac / PC**: Eltern benötigen keine App – einfach den QR-Code auf dem Gerät scannen oder die angezeigte LAN-Adresse im Browser öffnen.

Beim ersten Start legen Sie ein Admin-Passwort fest. Alle Systemberechtigungen sind optional; auf Wunsch lässt sich StudyOnTV auch im Modus **„Nur Lernen, ohne Sperre“** nutzen.

👉 **[Vollständige Installations- & ADB-Anleitung → docs/install.md](./docs/install.md)**

---

## Funktionen im Überblick

### Offline-Quiz, Karteikarten & Spaced Repetition
- **Vielseitige Fragetypen**: Einfachauswahl, Mehrfachauswahl, Richtig/Falsch, Lückentext und offene Fragen (inkl. Handschriftfeld auf Tablet/Smartphone).
- **Offline-LaTeX-Formeln**: Mathematische Formeln werden dank integriertem KaTeX komplett offline dargestellt.
- **Karteikarten mit Spaced Repetition**: Wissenschaftliche Wiederholungsintervalle (ähnlich Anki) planen fällige Lernkarten automatisch und speichern den Lernfortschritt lokal über Neustarts hinweg.
- **Fehlerbuch & Extra-Übungspool**: Falsch beantwortete Fragen werden automatisch gesammelt. Überschreitet die Fehlerzahl einen einstellbaren Schwellenwert, wandern Extra-Übungsfragen in den Pool und müssen gezielt nachgearbeitet werden.
- **Sterne-Belohnungen & Lernmodi**: 1–5 Sterne für unterschiedliche Schwierigkeitsgrade, Rundenziele, Serien-Ziele oder freies Üben.
- **Sofortiges Lernfeedback**: Nach jeder Antwort werden Richtigkeit, Musterlösung und Erklärung angezeigt; Lob- und Ermutigungstexte lassen sich im Eltern-Panel anpassen.
- **TV-Optimierung**: Komplette Bedienung per D-Pad/Fernbedienung, Vorlesefunktion (TTS), Heller & Dunkler Modus sowie automatisches Pausieren von Hintergrund-Videos beim Einblenden der Lernaufgabe.

### Bildschirmzeit Kinder begrenzen & Kindersicherung
- **Erst lernen, dann fernsehen**: Native Android-Komponenten erfassen die tatsächliche Vordergrund-Nutzungszeit anderer Apps – Lernzeit, Startbildschirm und ausgeschalteter Bildschirm werden nicht abgezogen.
- **Flexible Zeitpläne**: Legen Sie tägliche Limits, maximale Runden pro Tag, Zwangspausen sowie erlaubte Zeitfenster (inkl. Nachtruhe und Über-Mitternacht-Fenster) fest. Wahlweise gilt die Sperre ganztägig oder nur zu bestimmten Uhrzeiten (z. B. tagsüber frei für Großeltern, abends Lernpflicht für Kinder).
- **Unterrichts- & Erwachsenen-Ausnahmen**: Definieren Sie Online-Unterrichtszeiten oder automatische Erwachsenen-Zeitfenster, in denen keine Lernaufgaben nötig sind.
- **Schutz vor Umgehung**: Optionale Sperre der Android-Systemeinstellungen während aktiver Kontrollzeiten (mit temporärer Eltern-Freigabe per Passwort) sowie optionaler Deinstallationsschutz über den Geräteadministrator auf unterstützten Geräten.
- **DSGVO-freundlich & Local-Only**: Alle Kinderprofile, Fragenbanken, Lernstatistiken und Zeitregeln verbleiben ausschließlich in der lokalen SQLite-Datenbank auf dem Gerät – kein Cloud-Zwang, keine zentrale Kontenpflicht.

### Elternverwaltung im Heim-WLAN
- **Lokales Web-Panel**: Das verwaltete Gerät stellt ein eigenes Eltern-Dashboard im lokalen WLAN bereit (`http://<LAN-IP>:8099/admin/`), geschützt durch Ihr Admin-Passwort.
- **Versteckter Elternzugang**: 5-maliges Tippen auf den App-Titel (bzw. 5-maliges Drücken von „Nach oben“ auf der TV-Fernbedienung ganz oben auf dem Lernbildschirm) öffnet die geschützte Verbindungsseite erneut.
- **KI-Unterstützung (optional)**: Offene Fragen und Handschrift-Abgaben können manuell von Eltern, von lokalen/externen Agents oder optional über OpenAI-kompatible APIs (inkl. lokalem **Ollama / LM Studio**, DeepSeek usw.) korrigiert werden. Bei aktivierter KI werden nur die jeweilige Frage und Antwort an den gewählten Anbieter gesendet.
- **Mehrgeräte-Sync & Home Assistant**: Erkennen Sie mehrere Kinder-Geräte im WLAN, synchronisieren Sie Fragenbanken und Regeln per Klick oder binden Sie StudyOnTV über die lokale REST-API in **Home Assistant** ein.
- **12 Sprachen integriert**: Folgt automatisch der Systemsprache auf TV, Tablet/Smartphone, Eltern-App und Web-Panel (Deutsch, Englisch, Chinesisch, Französisch, Spanisch, Japanisch, Koreanisch, Vietnamesisch, Russisch, Thai, Indonesisch) und lässt sich jederzeit in den Einstellungen umschalten.

[Fragenbank- & Korrektur-API](./docs/ai-api.md) · [Spielregeln](./docs/gameplay.md) · [Home Assistant Integration](./docs/home-assistant.md) · [Beispiel-Fragenbank](./data/banks/open-play.json) · [Fragenbank-Format](./docs/question-format.md)

---

## Screenshots

<div align="center">
<img src="./docs/screenshots/de/tablet-hub.png" width="780" alt="Lernzentrum"><br><sub>Lernzentrum · Fällige Wiederholungen, Fehlertraining, Karteikarten und Quiz-Runden</sub><br><br>
<img src="./docs/screenshots/de/tablet-quiz.png" width="780" alt="Tablet Quiz mit Formeln"><br><sub>Tablet-Lernansicht · Offline-Formeln, Spracheingabe und Textantworten</sub><br><br>
<img src="./docs/screenshots/de/tablet-handwriting.png" width="780" alt="Tablet Handschrifteingabe"><br><sub>Integriertes Handschriftfeld · Zur Korrektur durch Eltern oder Vision-KI</sub><br><br>
<table><tr>
<td align="center"><img src="./docs/screenshots/de/phone-quiz.png" width="240" alt="Smartphone Quiz"><br><sub>Smartphone-Quiz · Gleiche Fragenbank & Regeln</sub></td>
<td align="center"><img src="./docs/screenshots/de/parent-home.png" width="240" alt="Eltern-Startseite"><br><sub>Eltern-Startseite · Schnell-Entsperrung & Verlauf</sub></td>
<td align="center"><img src="./docs/screenshots/de/parent-review.png" width="240" alt="Eltern-Korrektur"><br><sub>Eltern- & KI-Korrektur</sub></td>
</tr></table>
<br>
<table><tr>
<td align="center"><img src="./docs/screenshots/de/parent-wrongbook.png" width="240" alt="Fehlerbuch"><br><sub>Fehlerbuch & Extra-Übungspool</sub></td>
<td align="center"><img src="./docs/screenshots/de/parent-ai-generate.png" width="240" alt="KI-Fragenerstellung"><br><sub>KI-Fragenerstellung & Fehlervarianten</sub></td>
<td align="center"><img src="./docs/screenshots/de/parent-log.png" width="240" alt="Lernanalyse"><br><sub>Lernanalyse & Gedächtnisreife</sub></td>
</tr></table>
<br>
<img src="./docs/screenshots/de/parent-desktop.png" width="780" alt="Eltern-Dashboard Desktop"><br><sub>Eltern-Dashboard im Desktop-Browser</sub><br><br>
<img src="./docs/screenshots/de/tv-quiz.png" width="780" alt="Android TV Quiz"><br><sub>Android TV Quiz · Navigation per Fernbedienung & Vorlesefunktion</sub><br><br>
<img src="./docs/screenshots/de/tv-flashcard.png" width="780" alt="Android TV Karteikarten"><br><sub>Android TV Karteikarten · Spaced Repetition direkt auf dem Fernseher</sub>
</div>

---

## Häufige Fragen (FAQ)

**F: Werden Familiendaten in eine Cloud hochgeladen?**
A: Nein. Fragenbanken, Regeln und Lernverläufe bleiben lokal in SQLite auf dem Gerät. Mit der **DSGVO Local-Only-Edition** (`-PlocalOnly=true`) werden sämtliche ausgehenden Internetverbindungen blockiert.

**F: Welche Geräte werden unterstützt?**
A: Android 5.0+ auf Android TV, Google TV, TV-Boxen, Tablets und Smartphones (Samsung Tizen und LG webOS werden nicht unterstützt).

**F: Benötigt die separate Eltern-App sensible Berechtigungen?**
A: Nein. Die Eltern-App fordert ausschließlich `INTERNET` und `ACCESS_NETWORK_STATE` an – kein Bedienungshilfen-Dienst, kein Overlay, kein Hintergrund-Daemon.

**F: Wie ziehe ich meine Fragenbank auf ein neues Gerät um?**
A: Exportieren Sie im Eltern-Panel unter **Einstellungen → Gerät** ein JSON-Backup und importieren Sie es auf dem neuen Gerät.

👉 **[Vollständige FAQ auf der offiziellen Website lesen](https://chadyi.github.io/StudyOnTV/en/faq/)**

---

## Lizenz

Der Quellcode ist gemäß [LICENSE](./LICENSE) für den persönlichen, nicht-kommerziellen Gebrauch im privaten Haushalt verfügbar. Das Projekt steht nicht unter der MIT-Lizenz. Verwendete Drittanbieter-Komponenten behalten ihre jeweiligen Lizenzen (siehe [THIRD_PARTY_NOTICES.md](./THIRD_PARTY_NOTICES.md)).

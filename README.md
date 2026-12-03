# FlowVault – Versionierung und Backup für n8n

Verbinde beliebig viele n8n-Instanzen. FlowVault sichert automatisch alle Workflows, legt bei jeder Änderung eine neue Version an und zeigt dir visuell, was sich geändert hat.

![FlowVault zeigt beim Workflow „Daily KPI Report“ die Versionshistorie und warnt, dass seit v2 45 % der Läufe fehlschlagen, mit Vorschlag zum Zurücksetzen auf v1](docs/images/workflow-health-de.png)

**Status: frühe Entwicklung (0.x).** FlowVault wird selbst gehostet und verwendet ein einzelnes Admin-Konto mit E-Mail und Passwort sowie optionaler Zwei-Faktor-Authentifizierung (TOTP). Mehrere Benutzer und Rollen sind nicht implementiert. Das Projekt ist unabhängig von n8n und GitHub.

[Schnellstart](#schnellstart-lokal) · [Docker](#betrieb-mit-docker) · [Konfiguration](#konfiguration) · [Sicherheit](#sicherheit) · [Entwicklung](#entwicklung) · [Beiträge](CONTRIBUTING.md) · [Sicherheitsmeldungen](SECURITY.md) · [English](README.en.md)

## Features

- **Mehrere Instanzen**: Produktion, Staging, Kunden-Instanzen – alles an einem Ort
- **Automatische Backups** in einstellbarem Intervall (5 Min. bis täglich) oder manuell
- **Versionshistorie** wie Git-Commits, mit automatisch generierter Beschreibung („„Slack“ hinzugefügt · „HTTP Request“ geändert“) und eigenen Notizen
- **Visueller Diff**: Workflow-Canvas mit farbig markierten Nodes (neu / geändert / entfernt), Änderungen pro Node, geänderte Verbindungen, kompletter JSON-Diff
- **Beliebige Versionen vergleichen**
- **Wiederherstellen**: Version zurück nach n8n schreiben – oder als Kopie anlegen, auch auf einer anderen Instanz (Staging → Prod)
- **Umgebungen (Staging → Prod)**: Workflows zwischen Instanzen übernehmen, ohne an IDs zu scheitern – FlowVault ersetzt Credentials, Sub-Workflow-/Error-Workflow-IDs, Data-Table-IDs und Webhook-Pfade anhand einmal gespeicherter Zuordnungen. Die Drift-Ansicht zeigt, welche Workflows zwischen zwei Instanzen abweichen und in welche Richtung (siehe [Umgebungen](#umgebungen-staging--produktion))
- **Gelöschte Workflows** bleiben mit kompletter Historie erhalten
- **Archivierte Workflows** werden standardmäßig übersprungen. Pro Instanz einschaltbar unter *Instanz bearbeiten → Archivierte Workflows sichern*. Schon gesicherte Historie bleibt erhalten (Workflows → „Archiviert“).
- **Welche Änderung hat es kaputt gemacht?** FlowVault holt die Ausführungen aus n8n und legt sie über die Versionshistorie: Fehlerquote pro Version („seit v14 schlagen 38 % fehl, vorher 0 %“), im Diff-Canvas rot markiert, welcher Node seit der Änderung scheitert, und bei einem Anstieg eine Warnung mit Rollback-Vorschlag. Rollback per Klick. Läuft als eigener Prozess innerhalb von FlowVault, siehe [Health-Dienst](#health-dienst-fehlerquote-pro-version)
- **KI-Agents fragen nach (MCP)**: Claude, ChatGPT oder Cursor fragen nur lesend, wie es den Instanzen geht und welche Läufe gescheitert sind. Ohne Workflow-Inhalte, Schlüssel in Meldungen geschwärzt, standardmäßig aus. Siehe [KI-Agents (MCP)](#ki-agents-mcp)
- **Warum dokumentieren**: Versionsnachrichten im Git-Stil (Titel plus Begründung, bis 10.000 Zeichen). KI-Agents mit Berechtigung schreiben das Warum direkt nach einer Änderung, siehe [Änderungsnotizen](#änderungsnotizen-das-warum-dokumentieren)
- **Kunden & Changelog**: Workflows über einen n8n-Tag einem Kunden zuordnen, danach filtern und pro Kunde den Changelog als Markdown herunterladen
- **Download** jeder Version als n8n-importierbares JSON
- **Anpassbares Dashboard**: Kennzahlen, Änderungsverlauf, letzte Änderungen, Instanzübersicht und Health-Warnungen einzeln ein- und ausblenden ([Details](docs/DASHBOARD.md))
- Aktivitäts-Feed und Heatmap, Sync-Protokoll pro Instanz
- **Deutsch und Englisch**: Oberfläche, Fehlermeldungen und KI-Texte; weitere Sprachen lassen sich ohne Codeänderung ergänzen (siehe [Sprachen](#sprachen))
- API-Keys und Workflow-Snapshots AES-256-GCM-verschlüsselt, Login mit E-Mail und Passwort, optionale 2FA per Authenticator-App mit einmaligen Wiederherstellungscodes (siehe [Sicherheit](#sicherheit))
- **KI-Änderungstexte (optional)** über [Melious](https://melious.ai): Ein Modell auf EU-Infrastruktur schreibt zu jeder neuen Version einen Titel im Commit-Stil plus Stichpunkte. Zugangsdaten werden vorher herausgefiltert (siehe [KI-Änderungstexte](#ki-änderungstexte-optional))

Nur echte Änderungen erzeugen Versionen – Laufzeitdaten wie `staticData` (z. B. Polling-Zeitstempel) werden ignoriert.

![Visueller Diff zwischen v1 und v2: neue Node grün, geänderte Nodes gelb, die seit der Änderung scheiternde Node „Fetch Stripe“ rot umrandet](docs/images/diff-canvas-de.png)

*Screenshots mit Demo-Daten aus dem mitgelieferten Mock (`npm run mock-n8n`).*

## Schnellstart (lokal)

Voraussetzung: **Node.js ≥ 22.18** (empfohlen 24) und Git. Keine Datenbank nötig – SQLite ist eingebaut.

```bash
git clone https://github.com/rootbyteDS/flowvault.git
cd flowvault
npm ci
npm run build
npm start            # → http://127.0.0.1:4000
```

Beim ersten Aufruf legst du die E-Mail und das Passwort für dein Admin-Konto fest und verbindest dann deine erste Instanz. Dafür brauchst du den **Einrichtungscode**, den der Server beim Start ins Terminal schreibt – so kann niemand anderes eine frisch gestartete Instanz übernehmen. Anschließend kannst du unter **Einstellungen → Zwei-Faktor-Authentifizierung** 2FA aktivieren.

Für den Betrieb auf einem Server siehe [Betrieb mit Docker](#betrieb-mit-docker).

### n8n-API-Key besorgen

In n8n: **Settings → n8n API → Create an API key**. Der Key braucht Lesezugriff auf Workflows (für das Wiederherstellen und Übernehmen auch Schreibzugriff). Für die Fehlerquoten werden zusätzlich Leserechte auf Ausführungen benötigt. Ob die Public API und einzelne Berechtigungen verfügbar sind, hängt von deiner n8n-Installation ab.

## Betrieb mit Docker

Im geklonten Projektordner (siehe [Schnellstart](#schnellstart-lokal)):

```bash
cp .env.example .env
openssl rand -base64 32
```

Trage den erzeugten Wert in `.env` hinter `APP_SECRET=` ein. Die Datei und den Schlüssel aufbewahren; bei einer bestehenden Installation den Schlüssel nicht neu erzeugen. Dann starten:

```bash
docker compose up -d --build
docker compose logs flowvault  # zeigt den Einrichtungscode für das Admin-Konto
```

Docker Compose übergibt aus der `.env` diese Variablen an den Container: `APP_SECRET`, `ADMIN_EMAIL`, `ADMIN_PASSWORD`, `TRUST_PROXY`, `DEFAULT_LANGUAGE` und die `UPDATE_…`-Variablen (siehe [Konfiguration](#konfiguration)). Port, Bind-Adresse und Datenverzeichnis sind im Container fest eingestellt. Nach einer Änderung an der `.env` übernimmt `docker compose up -d` die neuen Werte.

Der Port ist nur auf `127.0.0.1` freigegeben. Von außen erreichbar machst du FlowVault über einen Reverse Proxy mit HTTPS (Caddy, Traefik, nginx) – dann in der `.env` **`TRUST_PROXY=1` setzen**, sonst zählen alle Login-Versuche für die IP des Proxys. Läuft FlowVault im selben Docker-Netzwerk wie n8n, kannst du als URL z. B. `http://n8n:5678` eintragen.

Für [Arcane](https://getarcane.app) liegt `docker-compose.arcane.yml` bei. Sie baut direkt aus diesem GitHub-Repository; `APP_SECRET` und die übrigen Variablen setzt du in Arcanes `.env`-Editor.

Der Container läuft als Benutzer `node` (UID 1000). Ein Volume aus einer älteren Version (lief als root) einmalig übergeben. Über Compose wird dabei das tatsächlich verwendete Volume angesprochen, auch wenn sein Name einen Projekt-Präfix enthält:

```bash
docker compose stop flowvault
docker compose run --rm --no-deps --user root --entrypoint chown flowvault -R 1000:1000 /data
docker compose up -d
```

## Konfiguration

| Variable         | Standard     | Beschreibung |
|------------------|--------------|--------------|
| `PORT`           | `4000`       | HTTP-Port |
| `HOST`           | `127.0.0.1`  | Bind-Adresse (`0.0.0.0` im Container) |
| `DATA_DIR`       | `./data`     | Speicherort für Datenbank & Schlüssel |
| `APP_SECRET`     | –            | Anwendungsschlüssel für API-Keys, 2FA und Workflow-Snapshots. Ohne: wird bei der Einrichtung automatisch in `data/secret.key` erzeugt. Nicht ändern oder verlieren. |
| `ADMIN_PASSWORD` | –            | Festes Admin-Passwort statt Einrichtung im Browser |
| `ADMIN_EMAIL`    | –            | Feste Admin-E-Mail; zusammen mit `ADMIN_PASSWORD` ohne Ersteinrichtung nutzbar. Ohne diese Variable wird die E-Mail im Browser hinterlegt |
| `DEFAULT_LANGUAGE` | `de`       | `de` oder `en`: Sprache der Server-Logs und der KI-Änderungstexte sowie Ausweichsprache der Oberfläche (siehe [Sprachen](#sprachen)) |
| `TRUST_PROXY`    | –            | `1` hinter einem Reverse Proxy (Pflicht, sonst greift die Login-Sperre für alle) |
| `APP_REVISION`   | –            | Optionaler Docker-Build-Parameter für den gebauten Git-Commit |
| `UPDATE_WEBHOOK_URL` | –        | Externer Deployment-Webhook (POST); ohne diesen ist der UI-Update-Button nicht aktiv |
| `UPDATE_WEBHOOK_TOKEN` | –      | Optionaler Bearer-Token für den Deployment-Webhook, nur serverseitig verwendet |
| `UPDATE_MANAGEMENT_URL` | –     | Optionaler öffentlicher Link zum Deployment-Verlauf bzw. Arcane-Projekt |
| `HEALTH_PORT`    | `4100`       | Interner Port des Health-Dienstes (nur `127.0.0.1`, nie nach außen) |
| `MCP_PORT`       | `4200`       | Interner Port des MCP-Dienstes (nur `127.0.0.1`; Agents erreichen ihn über `/mcp` des Cores) |
| `NOTIFY_PORT`    | `4300`       | Interner Port des Notify-Dienstes (nur `127.0.0.1`; die Android-App erreicht ihn über `/mobile/v1` des Cores) |
| `NOTIFY_ALLOW_PRIVATE_PUSH` | `0` | `1` erlaubt UnifiedPush-Ziele im eigenen LAN/Docker-Netz (z. B. lokales ntfy); Loopback und Cloud-Metadaten bleiben gesperrt |
| `NOTIFY_PUSH_ALLOWLIST` | –      | Optional: kommagetrennte erlaubte Hostnamen für UnifiedPush-Endpunkte |

Docker Compose übergibt nur die Variablen, die in `docker-compose.yml` unter `environment` stehen; weitere dort ergänzen. Beim direkten Start über npm wird `.env` nicht automatisch geladen: Variablen in der Shell setzen, z. B. `PORT=4001 HEALTH_PORT=4101 npm start` (macOS/Linux).

FlowVault startet den Health- und den MCP-Dienst selbst als Kindprozesse und startet sie nach einem Absturz neu. Fällt einer aus, läuft FlowVault normal weiter, nur ohne Betriebsdaten bzw. ohne Agent-Zugang. Core und Dienste nutzen interne Tokens, die automatisch in `data/internal.token` und `data/mcp.token` liegen.

## Backup von FlowVault selbst

Sichere `flowvault.db` (SQLite, Workflow-Versionen komprimiert und verschlüsselt) aus `DATA_DIR` und den verwendeten Schlüssel: entweder `secret.key` aus demselben Verzeichnis oder den Wert von `APP_SECRET` aus deiner Betriebskonfiguration. FlowVault für eine Dateikopie vorher stoppen und gegebenenfalls vorhandene `flowvault.db-wal`/`flowvault.db-shm` mit sichern, oder eine konsistente SQLite-Sicherung erstellen. **Datenbank und ursprünglichen Schlüssel als zusammengehörige Sicherung aufbewahren**, möglichst getrennt und mit eigenen Zugriffsrechten. Ohne den ursprünglichen Schlüssel sind verschlüsselte Workflow-Versionen nicht mehr lesbar oder wiederherstellbar; Wiederherstellungscodes für 2FA ersetzen diesen Schlüssel nicht. Bei einem unpassenden Schlüssel bricht FlowVault den Start ab.

**Update bestehender Installationen:** Beim ersten Start werden bisher unverschlüsselte Snapshots automatisch in einer Transaktion verschlüsselt. Anschließend werden freie Datenbankseiten und das SQLite-WAL bereinigt; erst danach starten API und Hintergrunddienste. Vor dem Update eine konsistente Sicherung einschließlich des bisherigen Schlüssels erstellen. Die Migration kann den ersten Start verlängern und benötigt für die Datenbankbereinigung bis etwa zur doppelten Datenbankgröße zusätzlichen freien Speicher. Bei einem Fehler startet FlowVault nicht; nach Beheben der Ursache wird die Migration bzw. Bereinigung beim nächsten Start wiederholt. Ein Downgrade auf Versionen ohne Snapshot-Verschlüsselung kann diese Historie nicht lesen. Frühere Backups und Dateisystem-Snapshots werden nicht nachträglich verschlüsselt.

Für eine einfache Dateikopie FlowVault vorher stoppen (`docker compose stop flowvault` bzw. den lokalen Server beenden). Im laufenden Betrieb keine isolierte Kopie von `flowvault.db` anlegen: SQLite verwendet zusätzlich WAL-Dateien. Danach FlowVault wieder starten.

`health.db` enthält abgeleitete Ausführungsdaten, Warnungen und die Einstellungen des Health-Dienstes. Vorhandene Ausführungen können erneut aus n8n geladen werden, soweit n8n sie noch gespeichert hat. Sichere die Datei ebenfalls, wenn du Einstellungen und Warnungszustände erhalten möchtest. `mcp.db` enthält Ein/Aus und die Fingerabdrücke der Agent-Tokens; ohne sie musst du den Zugang neu einschalten und Tokens neu anlegen.

## Version und Updates

Was sich zwischen den Releases geändert hat, steht im [Changelog](CHANGELOG.md) und auf der Seite [Releases](https://github.com/rootbyteDS/flowvault/releases). Jede abgeschlossene Projektänderung erhält eine höhere Version, veröffentlicht werden ausgewählte Stände als Release. Versionshook, CI-Prüfung und Release-Ablauf sind unter [Versionierung](docs/VERSIONING.md) beschrieben.

Die installierte Versionsnummer steht unten in der Seitenleiste. Ein Klick darauf öffnet **Einstellungen → Über FlowVault**. Dort siehst du zusätzlich den Git-Commit (falls bekannt) und im Docker-Image das Build-Datum. Lokale Änderungen werden gesondert markiert. Die Angaben kommen vom laufenden Server, nicht aus einer fest eingetragenen Versionsnummer im Frontend. Es gibt derzeit keine automatische Prüfung auf neuere Releases.

### Manuell aktualisieren

Bei Docker aus einem lokalen Checkout zuerst das [FlowVault-Backup](#backup-von-flowvault-selbst) sicherstellen, dann im Projektordner:

```bash
git pull --ff-only
APP_REVISION="$(git rev-parse HEAD)" docker compose build --pull flowvault
docker compose up -d flowvault
```

Der Build-Parameter `APP_REVISION` hinterlegt den gebauten Commit im Image. Ohne diesen Parameter zeigt ein Docker-Image die Versionsnummer und das Build-Datum; ein Git-Commit wird nicht geraten. Beim direkten Start aus einem Git-Checkout erkennt FlowVault den Commit beim Serverstart selbst. Anschließend die Seite neu laden.

Für die vorhandene `docker-compose.arcane.yml` in **Arcane → Projekt → Build & Deploy** den neuen Stand bauen und deployen. Ein Neustart oder das reine Pullen eines Images übernimmt bei dieser `build:`-Konfiguration keinen neuen Quellcode. Ohne Docker: nach `git pull --ff-only` die Befehle `npm ci` und `npm run build` ausführen und den FlowVault-Prozess neu starten. Daten-Volume und `APP_SECRET` beibehalten.

**Update von einer Version ohne E-Mail-Anmeldung:** Melde dich zunächst mit dem bisherigen Admin-Passwort an und hinterlege anschließend einmalig die Admin-E-Mail. Bis dahin sind die übrigen Funktionen gesperrt. Das bisherige Passwort bleibt erhalten; die Umstellung meldet andere Geräte ab.

### Update aus der Oberfläche anfordern

Der Button **Update anfordern** wird verfügbar, sobald ein externer Deployment-Webhook konfiguriert ist. FlowVault bestätigt vor jeder Anfrage das aktuelle Passwort und bei aktiver 2FA zusätzlich einen frischen App- oder Wiederherstellungscode. Der Deployment-Dienst übernimmt den eigentlichen Neubau und Austausch des Containers; FlowVault braucht dafür keinen Docker-Socket und keine Schreibrechte auf seinen Quellcode.

In der `.env` des Compose-/Arcane-Projekts setzen und den Container einmal neu deployen:

```dotenv
UPDATE_WEBHOOK_URL=https://deployment.example.com/trigger
# Nur falls der Deployment-Dienst einen Bearer-Token erwartet:
UPDATE_WEBHOOK_TOKEN=
# Optional: Link zum Projekt bzw. Deployment-Verlauf, wird im Browser angezeigt:
UPDATE_MANAGEMENT_URL=https://deployment.example.com/projects/flowvault
```

Der Webhook erhält einen JSON-POST mit `app`, installierter `version`, bekanntem `revision` und `requestedAt` (Unix-Millisekunden). Er muss den Job zeitnah mit HTTP 2xx annehmen und im Hintergrund ausführen. Ein optionaler Token wird als `Authorization: Bearer …` gesendet. Ziel und Token stammen ausschließlich aus der Serverkonfiguration und werden nicht an den Browser ausgegeben. Weiterleitungen werden nicht verfolgt. Bei Timeout nach zehn Sekunden oder Verbindungsabbruch wird der Ausgang als unklar angezeigt; es gibt keine automatischen Wiederholungen. Gleichzeitige Anfragen sind gesperrt, zwischen Versuchen liegen mindestens zwei Minuten. Der Deployment-Dienst sollte ebenfalls parallele Jobs verhindern.

**Arcane:** Nach dessen [Webhook-Dokumentation](https://getarcane.app/docs/reference/api) werden Webhooks unter **Settings → Webhooks** angelegt. Wähle nur das betroffene Projekt als Ziel. Ein Project-Redeploy-Webhook kann bereitgestellte Images aktualisieren; für unseren aktuellen Quellcode-Build reicht das allein nicht: Der angebundene Job muss **Build & Deploy** ausführen. Dafür beispielsweise einen eigenen Deployment-Job über einen Webhook ansteuern. Solange der nicht eingerichtet ist, direkt in Arcane bauen und deployen. `UPDATE_MANAGEMENT_URL` kann auf das Arcane-Projekt zeigen.

Eine angenommene Anfrage bedeutet **nicht**, dass das Update erfolgreich installiert wurde. Den Verlauf beim Deployment-Dienst prüfen und nach Abschluss FlowVault neu laden; die angezeigte Version und Build-Informationen zeigen dann den laufenden Stand.

## Wiederherstellen und Credentials

FlowVault sichert bei n8n-Credentials nur die Verweise (Typ, ID und Name), nicht die Zugangsdaten selbst. Auch innerhalb derselben Instanz werden beim Wiederherstellen die Verweise der gewählten Version übernommen: Nutzt v1 Credential A und v2 Credential B, verweist ein Restore von v1 wieder auf A. Verwendet werden dabei die **heutigen** Zugangsdaten von A; frühere Passwörter oder Tokens werden nicht zurückgesetzt. Gelöschte oder mit neuer ID angelegte Credentials müssen in n8n neu zugewiesen werden. Ihre Verfügbarkeit wird beim Wiederherstellen innerhalb derselben Instanz nicht geprüft; der Dialog weist darauf hin.

## Umgebungen: Staging → Produktion

Kopieren zwischen Instanzen scheitert in der Praxis an IDs, die überall anders sind: Credentials („Slack Staging“ ↔ „Slack Prod“), Sub-Workflow-IDs in Execute Workflow, Error-Workflows in den Settings, Data-Table-IDs, Webhook-Pfade. **Umgebungen** unterstützt diese Übernahme über die n8n Public API mit eigenen Zuordnungen:

1. **Instanzpaar einrichten**: Quelle und Ziel ausdrücklich auswählen und für diese Richtung speichern. Es gibt keine automatische Auswahl der ersten beiden Instanzen. Die Gegenrichtung braucht eine eigene Einrichtung; vorhandene Zuordnungen bleiben erhalten, geben aber allein noch keine Übernahme frei.
2. **Workflows zuordnen**: Für relevante Quell-Workflows das bestehende Gegenstück bestätigen oder „Neu auf dem Ziel anlegen (inaktiv)“ wählen. Gleiche IDs und Namen sind nur Vorschläge. Explizite Paarungen haben Vorrang; fehlende Ziele verlangen eine neue Entscheidung. Ein Ziel-Workflow kann innerhalb eines Paares nur einer Quelle zugeordnet werden. Nicht benötigte Workflows dürfen offen bleiben und werden als „Noch nicht zugeordnet“ angezeigt.
3. **Abhängigkeiten zuordnen**: Credentials, Sub-/Error-Workflows und Data-Tables bestätigen. Vorschläge nutzen die n8n Public API (sofern Credential-Lesezugriff verfügbar ist) und gesicherte Snapshots. Credentials werden nach Typ gefiltert; mehrdeutige Namens-Treffer werden nicht als eindeutige Treffer behandelt. Ohne vollständigen API-Lesezugriff müssen Zielressourcen gegebenenfalls manuell angegeben und in n8n geprüft werden. Webhook-Pfade können ohne Ersetzung identisch bleiben.
4. **Prüfen und übernehmen**: Workflows einzeln oder per Checkbox auswählen. Die Prüfung zeigt die konkreten Ziel-Workflows, Versionen, Änderungen per „Diff“ und zusätzlich benötigte neue Sub-/Error-Workflows. Diese werden nach bestätigter Neuanlage automatisch aufgenommen und vor ihren Aufrufern angelegt. Ihre neuen IDs werden im selben Lauf verwendet und für Wiederholungen gespeichert. Fehlende erforderliche Zuordnungen blockieren den gesamten Plan vor dem ersten Schreibzugriff.

Bestehende Ziel-Workflows werden vor dem Schreiben aus n8n gelesen und gesichert. Änderungen seit der Prüfung verlangen eine neue Prüfung; auch Änderungen an Quellversionen, Paarungen oder Instanzkonfiguration machen den Plan ungültig. Nach dem Schreiben wird der über die API schreibbare Inhalt zurückgelesen und verglichen. Bei einem Fehler werden folgende Übernahmen gestoppt und Einzelergebnisse angezeigt. Bereits erfolgte Schreibzugriffe bleiben bestehen; es gibt keine instanzübergreifende Transaktion und keine atomare Sperre gegen parallele Änderungen direkt im n8n-Editor.

Neue zyklische Abhängigkeiten müssen zunächst separat auf dem Ziel angelegt und zugeordnet werden. Dynamische Workflow-/Data-Table-Referenzen können nicht statisch geprüft werden und blockieren die geprüfte Übernahme. Normale Expressions in Eingabefeldern bleiben unverändert. Die Ersetzung berücksichtigt auch n8n Resource-Locators (`{ value, mode, __rl }`). Aktiv-Status, Tags und Pin-Daten sind nicht Teil der schreibbaren n8n-Workflow-Payload; Aktivierung erfolgt separat in n8n.

Auch das Kopieren aus der Versionshistorie auf eine andere Instanz verlangt ein eingerichtetes Paar und vollständige Referenz-Zuordnungen. Eine Kopie ersetzt keine bestehende Workflow-Paarung. Die passenden Credentials müssen auf dem Ziel vorhanden und nutzbar sein; gleiche Namen allein genügen nicht. Ihre Zugangsdaten werden nicht übertragen. Die Ziel-Instanz wird nur über ihre gespeicherte Adresse und ihren eigenen API-Key erreicht.

## Health-Dienst: Fehlerquote pro Version

GitHub sieht nur den Code, nicht den laufenden Betrieb. FlowVault verbindet beides: Jede Ausführung aus n8n wird der Workflow-Version zugeordnet, die zu dem Zeitpunkt lief.

- **Zuordnung**: Maßgeblich ist der Speicherzeitpunkt in n8n (`updatedAt`), nicht der Zeitpunkt der Sicherung. Liefert n8n eine `workflowVersionId` an der Ausführung, wird sie bevorzugt. Speicherst du zwischen zwei Sicherungen mehrfach, landen die Läufe dazwischen bei der vorherigen gesicherten Version. Ein kürzeres Sync-Intervall macht die Zuordnung genauer.
- **Bewertung**: Eine Version wird erst ab einer Mindestzahl Läufe bewertet (Standard 5). Verglichen wird mit den Versionen davor. Steigt die Fehlerquote um mindestens 20 Prozentpunkte, gibt es eine Warnung auf der Übersicht und beim Workflow, mit Vorschlag der letzten stabilen Version. Zurückgesetzt wird nur auf Klick, nie automatisch.
- **Testläufe** aus dem Editor (`mode: manual`) zählen standardmäßig nicht.
- **Datensparsam**: Der Core reduziert jede Ausführung auf Status, Zeit, Modus, Node-Name und Fehlermeldung, bevor er sie weitergibt. Ein- und Ausgabedaten verlassen den Core nie. API-Keys auch nicht: Der Health-Dienst holt die Ausführungen über die interne API des Cores, nicht direkt bei n8n.
- **Grenzen**: Pro Abruf höchstens 10.000 Ausführungen und 200 Fehler mit Details je Instanz. Sehr aktive Instanzen holen ältere Läufe beim ersten Abruf daher nicht vollständig nach. Der n8n-API-Key braucht Lesezugriff auf Executions.

Alle Schwellenwerte stehen unter **Einstellungen → Fehlerquote pro Version**.

## KI-Agents (MCP)

Über das [Model Context Protocol](https://modelcontextprotocol.io) fragen KI-Assistenten wie Claude, ChatGPT oder Cursor FlowVault, wie es deinen n8n-Instanzen geht: „Wie laufen gerade meine Instanzen, muss ich etwas beachten?“ oder „Ist dir in den letzten Ausführungen etwas aufgefallen?“. Der Zugang ist **nur lesend** und standardmäßig aus.

**Einrichten:** Unter **Einstellungen → Zugang für KI-Agents (MCP)** einschalten und pro Agent ein Token anlegen, optional auf bestimmte Instanzen beschränkt. Das Token wird genau einmal angezeigt. Im Agent die Adresse `https://<deine-flowvault-adresse>/mcp` und den Header `Authorization: Bearer fv_mcp_…` eintragen, zum Beispiel:

```json
{
  "mcpServers": {
    "flowvault": {
      "type": "http",
      "url": "https://flowvault.example.com/mcp",
      "headers": { "Authorization": "Bearer fv_mcp_…" }
    }
  }
}
```

| Tool | Antwortet auf |
|------|---------------|
| `get_status` | Urteil je Instanz (ok, Warnung, kritisch) mit Gründen: Sync, Abruf der Ausführungen, offene Warnungen, Fehler der letzten 24 Stunden |
| `list_recent_failures` | Fehlläufe gruppiert nach Workflow, Node und Meldung, mit Hinweis, ob der Workflow inzwischen wieder läuft |
| `list_alerts` | Offene Warnungen mit scheiternden Nodes und Rollback-Vorschlag |
| `get_workflow_health` | Fehlerquote je Version eines Workflows |
| `get_recent_changes` | Angelegte, geänderte, gelöschte und wiederhergestellte Workflows, Sync-Fehler |
| `list_workflows` | Gesicherte Workflows mit Status, Anzahl Nodes und Versionen |

- **Nur lesend**: Agents können nichts synchronisieren, wiederherstellen oder ändern (einzige Ausnahme: Tokens mit [Änderungsnotizen](#änderungsnotizen-das-warum-dokumentieren) schreiben Versionsnachrichten). Der MCP-Dienst ruft nie selbst bei n8n ab, sondern liest, was FlowVault bereits gespeichert hat. Die Daten sind so aktuell wie der letzte Abruf (Standard alle 5 Minuten); jede Antwort nennt den Stand.
- **Keine Workflow-Inhalte**: Kein JSON, keine Node-Parameter, kein Diff, keine KI-Texte. Von Hand in Nodes eingetragene Schlüssel erreichen den Agent daher nicht über den Workflow.
- **Schwärzung in Meldungen**: Fehlermeldungen und Namen werden vor der Ausgabe an den Agent geschwärzt: Schlüssel und Tokens (benannte Werte wie `API key: …`, typische Key-Formate, Query-Parameter in URLs, Zugangsdaten in URLs) und E-Mail-Adressen (`j***@example.com`). In FlowVault selbst siehst du weiter die vollständigen Meldungen. Die Schwärzung arbeitet mit Mustern; ein kurzer Schlüssel ohne erkennbares Format mitten im Freitext kann durchrutschen.
- **Tokens**: Gespeichert wird nur ein SHA-256-Fingerabdruck in `data/mcp.db`. Pro Agent ein Token, einzeln widerrufbar, mit Anzeige „zuletzt benutzt“. Nach 10 falschen Tokens von einer Adresse bremst FlowVault diese Adresse (wie die Login-Sperre).
- **Eigener Prozess**: Der MCP-Dienst läuft wie der Health-Dienst als Kindprozess auf `127.0.0.1` und ist nur über `/mcp` des Cores erreichbar. Er bekommt keinen `APP_SECRET` und ein eigenes Token, das der Core nur für lesende Aufrufe annimmt. Er läuft im selben Container unter demselben Benutzer; das trennt Schnittstellen, nicht das Dateisystem.

### Änderungsnotizen: das Warum dokumentieren

Ein Token mit der Berechtigung **Änderungsnotizen** (beim Anlegen einschaltbar, standardmäßig aus) darf zusätzlich den Changelog lesen und begründen, **warum** ein Workflow geändert wurde. Das ist der einzige schreibende Zugriff für Agents.

| Tool | Wofür |
|------|-------|
| `annotate_version` | Nach einer Änderung in n8n aufrufen: FlowVault sichert genau diesen Workflow sofort und schreibt die Begründung als Versionsnachricht an die neue Version. Mit `versionNumber` lässt sich eine ältere Version nachträglich begründen. |
| `get_changelog` | Pro Version das Was (von FlowVault erkannt) und das Warum (Versionsnachricht). `whyOpen` markiert Änderungen, die noch niemand begründet hat. Filter: Kunde, n8n-Tag, Instanz, Workflow, Zeitraum. |
| `list_customers` | Kunden und ihr n8n-Tag (siehe [Kunden und Changelog](#kunden-und-changelog)). |

- **Nichts wird überschrieben**: Hat eine Version schon eine Nachricht, hängt FlowVault den Agent-Text unter einer Trennlinie an. Die Oberfläche zeigt, wer die Nachricht geschrieben hat (von Hand oder Agent mit Tokenname).
- **Instanz-Beschränkung gilt weiter**: Ein Token schreibt und liest nur auf seinen Instanzen.
- **Ohne MCP-Client**: Dieselben Funktionen gibt es als HTTP-API mit demselben Token, etwa für Skripte:

```bash
curl -H "Authorization: Bearer fv_mcp_…" "https://flowvault.example.com/agent/v1/changelog?customer=prozess-fabrik&format=md"
curl -H "Authorization: Bearer fv_mcp_…" "https://flowvault.example.com/agent/v1/changelog?instanceId=1&tag=kunde:prozess-fabrik"
curl -H "Authorization: Bearer fv_mcp_…" -H "Content-Type: application/json" \
  -d '{"instanceId":1,"n8nWorkflowId":"AbC123","message":"Dublettenprüfung ergänzt\n\nDas Formular feuert doppelt."}' \
  https://flowvault.example.com/agent/v1/annotate
```

## Kunden und Changelog

Liegen Workflows mehrerer Kunden auf einer Instanz, ordnet ein **n8n-Tag** sie einem Kunden zu, z. B. `kunde:prozess-fabrik`. Kunden legst du unter **Einstellungen → Kunden & Changelog** an, optional beschränkt auf bestimmte Instanzen. Danach:

- filtert die Workflow-Liste nach Kunde,
- lädt **Changelog (Markdown)** pro Kunde eine Datei mit allen Versionen herunter: Was sich geändert hat, warum (Versionsnachricht) und wer es begründet hat. Fehlt die Begründung, steht dort „Warum: offen“.

**Versionsnachrichten** sind bis zu 10.000 Zeichen lang und folgen der Git-Konvention: Die erste Zeile ist der Titel und erscheint in Listen, darunter steht das Warum.

## KI-Änderungstexte (optional)

Über [Melious](https://melious.ai) schreibt ein Modell auf EU-Infrastruktur zu jeder neuen Version einen Titel im Commit-Stil plus Stichpunkte. Einrichtung unter **Einstellungen → KI-Änderungstexte**: einschalten und API-Key hinterlegen; dort wählst du auch die Sprache der Texte (siehe [Sprachen](#sprachen)). Ohne API-Key wird nichts an eine KI gesendet.

- **Was gesendet wird**: nur die geänderten Nodes und Parameter. Den ganzen Workflow nur, wenn du für eine erste Version selbst einen Text anforderst.
- **Was vorher entfernt wird**: Werte von Feldern, Headern und Parametern wie `password`, `token`, `apiKey`, `key`, `Authorization` oder `X-…-Auth`, typische Key-Formate (Bearer, JWT, `sk_…`, `ghp_…`, AWS, Telegram), Zugangsdaten in URLs (`benutzer:passwort@host`), Webhook-Adressen von Slack und Discord sowie lange, zufällig wirkende Zeichenfolgen (z. B. Hex- oder Base64-Schlüssel als Konstante im Code).
- **Grenzen**: Das ist eine Heuristik. Zugangsdaten gehören in n8n-Credentials, nicht in Code-Nodes. Was tatsächlich gesendet würde, zeigt der Mock mit `MOCK_LOG_PROMPT=1` (siehe [Entwicklung](#entwicklung)).

## Sprachen

Die Oberfläche gibt es auf **Deutsch** und **Englisch**. Sie folgt zunächst der Browsersprache; im Sprachwähler auf der Anmeldeseite und unter **Einstellungen → Sprache** lässt sie sich pro Browser umstellen. Fehlermeldungen des Servers erscheinen in derselben Sprache.

Mit `DEFAULT_LANGUAGE=en` (in der `.env` bzw. in Arcane) schreibt FlowVault Server-Logs – z. B. den Einrichtungscode in `docker logs flowvault` – und neue KI-Änderungstexte auf Englisch; die Oberfläche greift darauf zurück, wenn der Browser keine unterstützte Sprache meldet. Die Sprache der KI-Texte lässt sich zusätzlich unter **Einstellungen → KI-Änderungstexte** wählen.

Weitere Sprachen sind ein Ordner mit Textdateien, ohne Eingriff in den Programmcode: [docs/I18N.md](docs/I18N.md).

## Sicherheit

Wer in FlowVault angemeldet ist, kann Workflows in alle verbundenen n8n-Instanzen schreiben. Deshalb:

- **Einrichtung nur mit Code** aus dem Server-Log.
- **Login-Sperre**: Nach 5 falschen Versuchen (Login, Einrichtung, Passwort- oder Code-Bestätigung) sperrt FlowVault die Adresse mit wachsender Wartezeit (1 bis 15 Minuten). IPv6-Adressen zählen pro /64-Netz. Gleichzeitig gesendete Versuche werden nicht öfter geprüft als nacheinander gesendete. Über alle Adressen hinweg pausiert die Anmeldung nach 50 Fehlversuchen innerhalb von 15 Minuten, bis das Zeitfenster abläuft. Das bremst Angriffe von vielen Adressen, kann dich während eines laufenden Angriffs aber auch selbst aussperren; bestehende Sitzungen bleiben gültig.
- **Admin-Konto**: Anmeldung mit E-Mail und Passwort. Die E-Mail wird als Anmeldename verwendet, nicht per Mail bestätigt. Mailversand und Passwort-Reset per E-Mail sind noch nicht implementiert. Über `ADMIN_EMAIL` bzw. `ADMIN_PASSWORD` konfigurierte Werte können nicht im Browser geändert werden. 2FA lässt sich auch mit diesen Variablen aktivieren und gilt dann zusätzlich zum Passwort.
- **2FA (optional)**: Unter **Einstellungen → Zwei-Faktor-Authentifizierung** mit dem aktuellen Passwort starten, QR-Code mit einer Authenticator-App scannen (oder Schlüssel manuell eingeben) und einen sechsstelligen App-Code bestätigen. Die Einrichtung ist zehn Minuten gültig und bis zur Bestätigung nicht aktiv. Das TOTP-Geheimnis wird mit AES-256-GCM verschlüsselt gespeichert. App-Codes gelten für 30 Sekunden, mit einem Zeitschritt Toleranz in beide Richtungen; akzeptierte Codes können nicht wiederverwendet werden. Server und Handy sollten eine synchronisierte Uhr haben.
- **Wiederherstellungscodes**: Bei Aktivierung werden zehn zufällige Codes einmalig angezeigt und können als Textdatei heruntergeladen werden. Sicher getrennt vom Passwort aufbewahren. Ein Code ersetzt einmalig den App-Code, das Passwort bleibt nötig. Gespeichert werden nur SHA-256-Hashes. Neue Codes können mit Passwort und einem gültigen App- oder Wiederherstellungscode erstellt werden; damit werden alle alten Codes ungültig. Bei verlorenem Handy mit einem Wiederherstellungscode anmelden und mit einem weiteren Code 2FA deaktivieren, dann neu einrichten.
- **Anmeldung mit 2FA**: Nach gültiger E-Mail und Passwort gibt es nur eine fünf Minuten gültige Anmeldeprüfung, noch keine Sitzung oder API-Zugriff. Nach fünf falschen Codes wird diese Prüfung auch bei wechselnder IP ungültig. QR-Einrichtungen sind an die angemeldete Sitzung gebunden und werden nach fünf falschen Codes verworfen.
- **Sitzungen**: HttpOnly-Cookies mit `SameSite=Strict` (unter HTTPS zusätzlich `Secure`), Sitzungstokens und Anmeldeprüfungen in der Datenbank nur als SHA-256 gespeichert. Änderungen an E-Mail oder Passwort sowie Aktivieren/Deaktivieren von 2FA und Erneuern der Wiederherstellungscodes melden alle anderen Geräte ab und verwerfen ausstehende Anmeldungen. Solche Änderungen benötigen das aktuelle Passwort und bei aktiver 2FA zusätzlich einen frischen App- oder Wiederherstellungscode.
- **CSRF**: Schreibende Requests nur von der eigenen Seite (`Sec-Fetch-Site`/`Origin`) und nur als JSON.
- **API-Keys** verlassen FlowVault nur zur gespeicherten Adresse. Wird die URL einer Instanz oder der KI-API geändert, muss der Key neu eingegeben werden. Weiterleitungen werden nicht verfolgt, Cloud-Metadaten-Adressen (169.254.x.x) sind gesperrt.
- **Header**: strikte Content-Security-Policy, kein Einbetten in fremde Seiten, HSTS hinter HTTPS-Proxy.
- **Dateien** in `DATA_DIR` sind nur für den Benutzer lesbar, unter dem FlowVault läuft.
- **Schriften** werden lokal ausgeliefert, der Browser lädt nichts von Drittanbietern.

**Workflow-Snapshots** werden vollständig komprimiert und mit AES-256-GCM verschlüsselt gespeichert, einschließlich direkt in Nodes eingetragener Schlüssel, Pin-Data (Testdaten) und `staticData`. Manipulierte verschlüsselte Inhalte werden beim Lesen abgelehnt. Die Verschlüsselung schützt die gespeicherten Snapshots bei Zugriff auf die Datenbank ohne Anwendungsschlüssel. Workflow-Namen, Änderungsübersichten, Notizen und KI-Texte bleiben unverschlüsselt; dort keine Secrets eintragen. Angemeldete Nutzer können die entschlüsselten Inhalte ansehen, kopieren, herunterladen und wiederherstellen; exportierte JSON-Dateien sind nicht verschlüsselt. Datenbank, Schlüssel und Exporte entsprechend absichern. Direkt eingetragene Secrets bleiben Bestandteil jeder betroffenen Version; Zugangsdaten gehören möglichst in n8n-Credentials. Bei einem bereits offengelegten Schlüssel diesen beim Anbieter widerrufen bzw. rotieren – Verschlüsselung macht eine frühere Offenlegung nicht rückgängig.

Sicherheitslücken bitte vertraulich gemäß [SECURITY.md](SECURITY.md) melden, nicht als öffentliches Issue.

## Entwicklung

Nach `npm ci` startest du die Entwicklung mit `npm run dev`. Den Mock und die folgenden Testbefehle führst du jeweils in einem weiteren Terminal aus. In FlowVault verbindest du den Mock über `http://localhost:5679` mit dem API-Key `test-key`; eine echte n8n-Instanz ist dafür nicht nötig.

```bash
npm run dev          # API (Port 4000, startet den Health-Dienst mit) + Vite-Frontend (http://localhost:5173)
npm run mock-n8n     # Fake-n8n auf Port 5679, API-Key: test-key, erzeugt laufend Ausführungen
MOCK_ENV=Prod MOCK_PORT=5680 npm run mock-n8n   # zweite Fake-Instanz mit eigenen IDs – für Umgebungen (Staging → Prod)
curl -X POST localhost:5679/_mock/mutate   # simuliert eine Workflow-Änderung
curl -X POST localhost:5679/_mock/break    # Änderung, nach der ein Node in 40 % der Läufe scheitert
curl -X POST 'localhost:5679/_mock/run?n=30'  # sofort 30 Läufe pro aktivem Workflow
npm test             # Auth-/2FA-Tests, Umgebungs-Zuordnungen, Health-Auswertung und Übersetzungen
# Der Mock spielt auch Melious: API-Adresse http://localhost:5679/v1, Key test-ai-key
MOCK_LOG_PROMPT=1 npm run mock-n8n          # zeigt, was an die KI gesendet würde
npm run typecheck
```

Vor einem Pull Request: Version erhöhen und Prüfungen ausführen, siehe [CONTRIBUTING.md](CONTRIBUTING.md).

## Architektur

```
server/          Node.js + Express (TypeScript, läuft nativ ohne Build)
  index.ts       REST-API & Auslieferung des Frontends
  auth-router.ts Admin-Konto, E-Mail-Migration, 2FA und bestätigter Update-Auslöser
  version.ts     Versions- und Buildinformationen des laufenden Servers
  updates.ts     Optionaler externer Deployment-Webhook
  auth.ts        Passwortprüfung, Sitzungen und Login-Sperre
  two-factor.ts  TOTP-Prüfung, Replay-Schutz und Wiederherstellungscodes
  dashboard.ts   Gespeicherte Dashboard-Auswahl (/api/dashboard/layout)
  sync.ts        Sync-Engine, Scheduler, Wiederherstellen
  n8n.ts         Client für die n8n Public API
  net.ts         Ausgehende Requests: keine Weiterleitungen, Sperre für Cloud-Metadaten
  internal.ts    Interne API für Dienste (Token) + Weiterleitung /api/health → Health-Dienst
  mcp.ts         /mcp für Agents (Weiterleitung, Sperre) + Verwaltung /api/mcp → MCP-Dienst
  ai.ts          KI-Änderungstexte über Melious, Warteschlange, Secret-Filter
  promote/       Umgebungen (Staging → Prod)
    pairs.ts     Instanzpaare und Entscheidungen zum Neuanlegen
    mappings.ts  Zuordnungs-Speicher, Vorschläge, Workflow-Paarung
    plan.ts      Schreibfreie Übernahmeplanung, Abhängigkeiten vor Aufrufern
    transform.ts Ersetzt IDs in Snapshots – rein funktional + Tests
    drift.ts     Abweichungen zwischen zwei Instanzen
    promote.ts   Übernahme auf die Ziel-Instanz
    router.ts    HTTP-API des Moduls (/api/promote)
  db.ts          SQLite-Schema (node:sqlite)
  crypto.ts      Verschlüsselung, Passwort-Hashing, Kompression
  services.ts    Startet und überwacht Health- und MCP-Dienst (Kindprozesse)
services/health/ Health-Dienst: Ausführungen ↔ Versionen, Fehlerquoten, Warnungen
  index.ts       HTTP-API (nur für den Core)
  core.ts        Client für die interne API des Cores
  poller.ts      Holt Ausführungen über den Core
  analysis.ts    Reine Auswertung (Zuordnung, Fehlerquote, Rollback-Vorschlag) + Tests
  evaluate.ts    Verknüpft Auswertung mit Versionen, pflegt Warnungen
  db.ts          Eigene SQLite-Datenbank (health.db)
  failures.ts    Fehlläufe gruppiert und Summen je Instanz (für den MCP-Dienst)
services/mcp/    MCP-Dienst: nur lesende Tools für KI-Agents
  app.ts         HTTP: /mcp und Verwaltung (nur über den Core)
  tools.ts       Tools, feste Ausgabefelder, Schwärzung
  verdict.ts     Urteil je Instanz (ok, Warnung, kritisch)
  store.ts       Ein/Aus und Token-Fingerabdrücke (mcp.db)
  core.ts        Client für die interne API des Cores (nur lesend)
shared/          Von Server, Dienst und Browser gemeinsam genutzt
  diff.ts        Workflow-Vergleich
  executions.ts  Ausführungen reduzieren, Typen für Core, Dienst & Browser
  redact.ts      Schwärzung von Zugangsdaten (KI-Texte, MCP)
  mcp.ts         Antworttypen der MCP-Tools
  dashboard.ts   Widget-IDs, Speicherformat und Validierung des Dashboards
  i18n/          Sprachen: Übersetzer und Texte (Deutsch, Englisch)
web/             React + Tailwind (Vite)
scripts/         Mock-n8n zum Testen, Versionsprüfung, Git-Hook-Installation, Build-Infos
```

## Beiträge

Hinweise für Entwicklung, Fehlermeldungen und Pull Requests stehen in [CONTRIBUTING.md](CONTRIBUTING.md), der Ablauf für Versionsnummern in [docs/VERSIONING.md](docs/VERSIONING.md). Die GitHub Actions unter [`.github/workflows/ci.yml`](.github/workflows/ci.yml) prüfen Versionssprung, Tests, TypeScript und den Frontend-Build mit Node.js 22.18 und 24.

Sicherheitsprobleme bitte nicht als Issue, sondern vertraulich gemäß [SECURITY.md](SECURITY.md) melden.

## Lizenz

FlowVault steht unter der [MIT-Lizenz](LICENSE). Abhängigkeiten unterliegen ihren jeweiligen Lizenzen.

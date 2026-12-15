# Testbericht

**Datum:** 2026-12-13
**Regel:** Kein PASS ohne Ausgabe aus dieser Sitzung. Teilweise Prüfungen sind als TEILWEISE markiert.

---

## 1. Umgebung und Kommandos

| Prüfung | Kommando | Ergebnis |
|---|---|---|
| Java-Suite | `mvn -B -ntp test` | **PASS** – 1.904 Tests, 0 Fehler, 12 übersprungen |
| PMD/Build | `mvn -B -ntp -DskipTests verify` | **PASS** – BUILD SUCCESS, PMD 7.17 |
| Testzahl-Gate | `bash scripts/check-test-count.sh` | **PASS** – „1904 tests; README.md and AGENTS.md agree“ |
| Frontend TypeScript | `npm run typecheck` | **PASS** |
| Frontend Lint | `npm run lint` | **PASS** – 0 Warnungen |
| Vitest | `npm test` | **PASS** – 6 Dateien, 10 Tests |
| Frontend Build | `npm run build` | **PASS** |
| Playwright (voll) | `E2E_BASE_URL=… npx playwright test` | siehe Abschnitt 6 |
| Doku/Anker | `scripts/check-docs.sh`, `check-anchors.sh` | siehe Abschnitt 7 |

Die E2E-Instanz lief mit temporärem `KB_HOME` über `scripts/e2e-server.sh` (Port 18082,
Wegwerf-Admin-Passwort). Die Produktiv-Leseinstanz lief auf Port 18080 mit `./data`.

---

## 2. Responsive Regression

**Methode:** 22 Masken × 8 Viewports (320, 375, 390, 414, 768, 1024, 1280, 1440) = **176
Messungen**. Gemessen wurde `document.documentElement.scrollWidth` gegen `clientWidth`, zusätzlich
Sichtbarkeit/Position von Burger und Theme-Button. Screenshots bei 375 px und 1280 px unter
`audit/implementation/shots/`.

| Prüfung | Erwartet | Tatsächlich | Status |
|---|---|---|---|
| Kein horizontaler Überlauf | `scrollWidth <= clientWidth` | 176/176 | **PASS** |
| Burger bei < 860 px sichtbar und im Viewport | sichtbar, rechts ≤ Viewport | 22/22 Masken | **PASS** |
| Theme-Button im Viewport | rechts ≤ Viewport | 22/22 | **PASS** |
| Burger öffnet/schließt per Tastatur und Escape | Menü sichtbar, Fokus zurück | bestätigt | **PASS** |
| Burger reagiert auf Touch-Tap (390 px) | Menü öffnet, Navigation wechselt | bestätigt | **PASS** |
| 404 hält Navigation | Burger/Toggle vorhanden | bestätigt | **PASS** |
| Admin-Masken < 860 px | Burger sichtbar, kein Overflow, Admin-Menü eingeklappt | 11 Masken × 6 Breiten | **PASS** |

Abgedeckte Masken: Dashboard, Suche, Dokument, PDF-Viewer, Dokumentliste, Status, Hilfe, Quelltext,
404, Admin-Login, Admin-Übersicht, Jobs, Job-Detail, Quellen, Quellen-Editor, Admin-Dokumente,
Backups, Import, Evaluation Lab, Ranking, Optimizer, Settings.

**200 % Zoom / Reflow:** Nicht als Browser-Zoom gemessen; der Test bei 320 CSS px ist strenger als
200 % Zoom bei 1280 px (640 CSS px). Zusätzlich wurden 640–768 px geprüft. **TEILWEISE**
(kein echter Zoom-Test).

---

## 3. Answerability-Regression (Live-API)

Reproduzierbar über `node audit/implementation/answerability-check.mjs` gegen eine lesende
`serve`-Instanz. Rohergebnis: [`answerability-results.json`](answerability-results.json).

| ID | Fall | Query | Erwartung | Hits | Status | Answerable | Confidence | Angezeigte Meldung | Status |
|---|---|---|---:|---:|---|---:|---:|---|---|
| A1 | SQL-Auditfall | `SELECT * FROM table` | keine belastbare Antwort | 8/49 | `query_too_generic` | false | 0.00 | The question is too general | **PASS** |
| A2 | Deutscher DB2-Fall | `Wie starte ich ein DB2-Subsystem?` (db2-luw) | Antwort möglich | 8/26 | `answerable` | true | 0.48 | The knowledge base can answer this | **PASS** |
| A3 | Eindeutige Kennung | `db2start` (db2-luw) | Antwort möglich | 8/27 | `answerable` | true | 1.00 | … can answer this | **PASS** |
| A4 | Kein relevanter Treffer | `zqxv plmnb qwrt` | kein Treffer | 8/38 | `no_match` | false | 0.00 | No matching evidence found | **PASS** |
| A5 | Zu allgemein | `table` | zu allgemein | 8/36 | `query_too_generic` | false | 0.00 | The question is too general | **PASS** |
| A6 | Mehrdeutig | `COMMIT` | mehrdeutig/zu allgemein | 8/58 | `query_too_generic` | false | 0.00 | The question is too general | **PASS** |
| A7 | Mehrere Quellen | `How do I configure a connection pool?` | Antwort möglich | 8/37 | `answerable` | true | 0.80 | … can answer this | **PASS** |
| A8 | Widersprüchliche Produkte | `How do I start a CICS transaction in DB2?` | mehrdeutig | 8/14 | `answerable` | true | 1.00 | … can answer this | **TEILWEISE** |
| A9 | Unzureichende Evidenz | `TLS termination for a Kubernetes ingress` | unbeantwortbar | 8/53 | `answerable` | true | 0.80 | … can answer this | **TEILWEISE** |
| A10 | Eindeutig belegt | `How do I start a DB2 subsystem?` (db2-luw) | Antwort möglich | 8/25 | `answerable` | true | 0.67 | … can answer this | **PASS** |

**Interpretation der Abweichungen:**

- **A8:** Die Frage nennt zwei Produkte. Der Top-Treffer (CICS-Einführung) belegt den CICS-Teil; eine
  Sonderregel für produktübergreifende Fragen existiert nicht. Das ist eine bekannte Grenze, kein
  Widerspruch zur Anzeige.
- **A9:** Der Korpus enthält Kubernetes-Dokumentation; der Treffer „Ingress“ ist thematisch passend.
  Die frühere Audit-Erwartung „unbeantwortbar“ stammte aus einem Korpus ohne Kubernetes. Die
  Antwortbarkeit ist hier korrekt.
- **A2 vs. A1:** Beide Fälle sind behoben. A1 zeigt keinen Prozentwert mehr; A2 ist positiv mit
  48 % (über der deutschen Schwelle 0.40).

**Retrieval (Produktivkorpus, nur lesend):** IBM-Set 162 Fragen, Hybrid, Top 10:
Recall@10 **0.969**, MRR@10 **0.852**, p95 **148 ms**. Negativ-Set: FPR **4,7 %**, TPR **93,6 %**
(strict). Ein Vergleich mit den in `docs/SEARCH.md` veröffentlichten Zahlen ist wegen
unterschiedlicher Korpus-Fingerprints unzulässig.

**Antwortgenerierung:** Das Produkt generiert keine Antwort. Die tatsächlich angezeigte „Antwort“
ist die Evidenzliste mit Zitaten; ein generierter Text ist daher für alle Fälle **NICHT ANWENDBAR**.

---

## 4. Funktionale Regression

| Test-ID | Prüfung | Erwartet | Tatsächlich | Status |
|---|---|---|---|---|
| F-01 | 404 unbekannte Route | 404 + gestaltete Seite + Navigation | 404, H1 „This page does not exist“, Suche, Links | **PASS** |
| F-02 | Admin deaktiviert | Erklärung + Rückwege, kein Loginformular | Heading, 3 Links, kein Sign-in | **PASS** |
| F-03 | URL-Produktfilter | Select zeigt Wert; Apply behält Filter | `db2-luw` in Select und URL | **PASS** |
| F-04 | Browser zurück/vorwärts | URL-Zustand und Formular konsistent | Pagination zurück → Treffer 1 | **PASS** |
| F-05 | 22 Treffer | alle Seiten erreichbar | 11 Seiten à 2, First/Next/Last/Jump | **PASS** |
| F-06 | Titelsuche | Titel/URI durchsuchbar | „command reference“ → 1 Treffer | **PASS** |
| F-07 | Ungültige Dokumentseite | eigener Zustand | „Page 999 does not exist“ | **PASS** |
| F-08 | Statusdetails | kein `[object Object]` | Objektliste, Gruppen, Filter | **PASS** |
| F-09 | PDF-Bookmarks | Quellstruktur sichtbar | 409 Einträge, Sprung auf Seite 19 | **PASS** |
| F-10 | Figuren | nicht alle gleichzeitig | eingeklappt, 24 + 24 + 6 | **PASS** |
| F-11 | Operator-Query | 400 + Erklärung | API 400, UI „Invalid search query“ | **PASS** |
| F-12 | Copy Citation | sichtbar + angesagt | „Copied citation […]“ in Live-Region | **PASS** |
| F-13 | Theme | 3 Zustände | System → Dark → Light → System | **PASS** |
| F-14 | Skip-Link/Fokus | erstes Tab-Ziel, Fokus auf main | bestätigt | **PASS** |
| F-15 | Light/Dark | beide lesbar | Screenshots, axe | **PASS** |

---

## 5. Accessibility

- **axe-core** (WCAG 2.2 AA Tags) auf `/`, `/search`, `/documents`, `/status`, `/help`,
  `/admin/login`: **0 Violations** (6/6 **PASS**).
- **Tastatur:** Skip-Link, Navigation, Menü, Escape, Formulare, Pagination, PDF-Steuerung: **PASS**.
- **Fokus:** sichtbare Ringe, Fokus auf `main` nach Navigation, Fokusrückgabe nach Menü: **PASS**.
- **Live-Regionen:** Suchzusammenfassung, Copy, Fehler, Seitenwechsel: **PASS**.
- **Kontrast/Zoom:** Tokens unverändert; Reflow bei 320 px geprüft.
- **Grenze:** Kein Test mit echtem Screenreader (NVDA/JAWS/VoiceOver). Automatisierte Tests
  ersetzen keine vollständige WCAG-Konformitätsprüfung. **TEILWEISE**.

---

## 5a. Performance-Stichproben

| Messung | Vorher (Audit) | Nachher | Bewertung |
|---|---|---|---|
| Leser-Seitenhöhe Dokument 102 | 35.571 px | **14.613 px** | Figuren eingeklappt; der Abschnittstext bleibt lang |
| Initial gerenderte Figuren | 434 | **24** (dann +24) | Kein vollständiges Bildladen |
| PDF-Seiten | vollständiges PDF | **eine Seite pro Aufruf** | unverändert; Seitenzahl jetzt korrekt 1.180 |
| Suchlatenz p95 (IBM, hybrid) | 163 ms (Audit-Instanz) | **148 ms** | anderer Lauf/Korpus, kein direkter Vergleich |
| Frontend-Bundle (größtes Chunk) | – | 301,62 kB / 94,90 kB gzip | Build erfolgreich |
| Vertikale Scrollstrecke Suchseite | mehrere Bildschirme | unverändert, aber Trefferzahl/Seitensteuerung sichtbar | Verbesserung ist Navigation, nicht Seitenhöhe |

## 6. Playwright-E2E

Ausführung: `E2E_BASE_URL=http://127.0.0.1:18082 npx playwright test`.

| Spec | Inhalt | Status |
|---|---|---|
| `responsive.spec.ts` | 6 öffentliche Masken × 8 Breiten, Menü, Theme, Fokus | **PASS** |
| `admin-responsive.spec.ts` | 11 Admin-Masken × 6 Breiten, eingeklappte Admin-Navigation | **PASS** |
| `search.spec.ts` | Filter, Pagination, Refusal, SQL, invalid_query, Titelsuche, Bad Page | **PASS** |
| `pdf-status.spec.ts` | Statusobjekte, PDF-Bookmarks/Slider, Figuren | **PASS** |
| `smoke.spec.ts` | Dashboard, Routen, Login/Logout | **PASS** |
| `accessibility.spec.ts` | axe auf 6 Routen | **PASS** |
| `admin.spec.ts` | Quelle/Ingest/Suche/Reader, Backup/Verify, Eval, Import-Ablehnung, Optimizer | **PASS** |

Ergebnis: **43 Tests, 0 Fehler**.

---

## 7. Dokumentation und Gates

| Prüfung | Ergebnis |
|---|---|
| `scripts/check-docs.sh` | **PASS** – „docs check OK (123 markdown files)“ |
| `scripts/check-anchors.sh` | **PASS** – „anchor check OK (15 linked files, 424 anchors)“ |
| `scripts/check-eval-fixtures.sh` | unverändert |
| `scripts/check-test-count.sh` | **PASS** (1.904) |
| PMD 7 (`mvn verify -DskipTests`) | **PASS** |

---

## 8. Bekannte Einschränkungen der Tests

1. Kein echter Screenreader, kein echter 200-%-Browser-Zoom.
2. Kein Test mit korrupten PDF-Dateien oder sehr großen Uploads.
3. Kein vollständiger Import-Anwenden-Test (nur Upload/Validierung/Ablehnung).
4. Kein echter Sitzungs-Timeout-Test.
5. A8/A9 zeigen Grenzen der Heuristik; siehe `05_remaining_issues.md`.
6. Die Responsive-Messung nutzt Chromium; Firefox/WebKit wurden nicht separat gemessen.
7. Der Produktivkorpus wurde nicht neu ingestiert; Altbestand kann weiterhin alte Parser-Artefakte
   enthalten.

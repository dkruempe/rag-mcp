# 07 — Answer-Synthesis-Readiness

## 1. Umgebung (in dieser Sitzung geprüft)

| Fakt | Ergebnis |
|---|---|
| CPU | 4 Kerne |
| RAM | 31 GB gesamt; ca. 9 GB verfügbar |
| GPU | keine (`nvidia-smi` fehlt) |
| Ollama | nicht installiert, kein Listener auf `127.0.0.1:11434` |
| Docker | installiert; `/var/run/docker.sock` ist `root:docker` und für den Benutzer nicht lesbar |
| Default-Provider | `kb.answer.provider=none`; `kb_answer` wird nicht registriert |
| CLI-Lauf ohne Provider | Exit **2** mit „no reachable answer provider is configured“; keine Review-Datei geschrieben |

Damit ist eine echte 50-Antworten-Qualitätsmessung in dieser Umgebung **nicht möglich**.
Es wurden keine Systemberechtigungen erweitert und kein Docker-Zugriff erzwungen.

## 2. Architektur

- `AnswerProvider` ist optional; der einzige konkrete Adapter ist **Ollama** (lokal,
  `http://127.0.0.1:11434`). Kein Cloud-Provider, kein externer Default.
- `OllamaAnswerProvider.available()` prüft jetzt Endpoint **und** Erreichbarkeit über
  `/api/tags` mit kurzem Timeout und 15-Sekunden-Cache. Ein toter Endpoint registriert
  `kb_answer` nicht; die deterministische Suche bleibt unabhängig.
- Die Generierung läuft mit `temperature: 0`, damit dasselbe Modell und dieselben
  Fragen reproduzierbar sind.
- `AnswerVerifier` verlangt für jeden Satz eine auflösbare Evidenz-Zitation und prüft
  Zahlen/Identifier gegen den zitierten Chunk. Er ist bewusst kein Vollständigkeits-
  oder Korrektheitsbeweis.
- `AnswerService` gibt bei `answerable=false` eine Abstention zurück, ohne den Provider
  aufzurufen; leere Evidenz und Providerfehler führen ebenfalls zu einer expliziten
  Abstention.
- `kb_answer` bleibt nur verfügbar, wenn der Provider konfiguriert **und** erreichbar ist;
  das Default-Toolset bleibt bei sechs Tools.

## 3. 50-Antworten-Review: vollständig vorbereitet

| Baustein | Stand |
|---|---|
| Eingabeset | `questions-answer-review.yaml`, **50** Fragen aus zehn Produktsets |
| Vorkommen | identisch in `src/main/resources/eval/` und `src/test/resources/eval/` |
| SHA-256 | `4d20f74262aceab9b3a02f7619a01d130f5e02038217dd3095c0b74cc27932ad` |
| Default-Konfiguration | `kb.answer.review-file=eval/questions-answer-review.yaml`; classpath-fähig |
| Harness | `--kb.mode=answer-eval` schreibt `answer-review.jsonl` und `answer-review.md` |
| Paket-Test | Mock-Provider-Test erzeugt 50/50 Einträge und einen Bewertungsbogen mit Citation-Precision-/Unsupported-/Complete-Spalten |
| Provider-Gate | ohne erreichbaren Provider Exit 2, keine leere „Messung“ |

Das Set ist bewusst **nicht** der Retrieval-Holdout und nicht zum Tuning gedacht. Es
enthält Fragen aus bestehenden, bereits verifizierten Produktsets (u. a. Db2, CICS,
COBOL, z/OS, Spring Boot, Spring Batch, PostgreSQL, Docker, Kubernetes, Maven, Gradle,
TypeScript, JUnit).

## 4. Reproduzierbares lokales Setup

Voraussetzung ist eine ausdrückliche Freigabe für Installation/Modell-Download. Kein
Cloud-Endpoint.

```bash
# 1) Ollama lokal installieren (einmalig, offizieller Installer oder Paket)
curl -fsSL https://ollama.com/install.sh | sh

# 2) CPU-taugliches Modell laden (~2 GB)
ollama pull qwen2.5:3b

# 3) Endpoint prüfen
curl -s http://127.0.0.1:11434/api/tags

# 4) Review-Paket erzeugen (50 Fragen, temperature=0)
KB_ANSWER_PROVIDER=ollama KB_ANSWER_MODEL=qwen2.5:3b \
  KB_HOME=./data java -jar target/kb.jar --kb.mode=answer-eval \
  --kb.answer.review-file=eval/questions-answer-review.yaml \
  --kb.answer.review-limit=50
```

Das Kommando schreibt standardmäßig
`$KB_HOME/eval/answer-review/answer-review.jsonl` und `answer-review.md`. Es schreibt
nichts, wenn der Provider fehlt oder nicht erreichbar ist.

## 5. Review- und Freigabeverfahren

1. Ein vom Implementierer unabhängiger Reviewer füllt den Bogen aus; er sieht zuerst
   Antwort, Zitate und Evidenz, nicht die Verifier-/Answerable-Spalten.
2. Pro Zeile: `citation_precision` (auflösbare und stützende Zitate / alle Zitate),
   `unsupported_claims` (Anzahl nicht belegter Aussagen), `complete` (0..1),
   `abstention_ok` (yes/no), Notizen.
3. Aggregat und exakten Lauf dokumentieren: Modell, Endpoint, Fragen-SHA, Paket-Hash.
4. Freigabegrenzen: Citation Precision ≥ 0,90, Unsupported ≤ 0,05, verlässliche
   Abstention, kein kritisches Sicherheitsfinding, reproduzierbar mit `temperature: 0`.
5. `kb_answer` bleibt bis dahin aus. Eine Freigabe ist eine Produktentscheidung, keine
   Code-Änderung.

## 6. Status

- Architektur, Verifier, Erreichbarkeitsprüfung, 50-Fragen-Harness und Reproduzierbarkeit:
  **PASS (technisch)**.
- Reale 50-Antworten-Messung: **BLOCKED** (kein lokaler Provider).
- `kb_answer`-Freigabe: **BLOCKED / nicht vorgesehen**. Die deterministische Suche ist
  davon vollständig unabhängig und funktioniert ohne LLM.

## 7. Was ausdrücklich nicht getan wurde

- Keine Ollama-Installation, kein Modell-Download.
- Kein Docker-Zugriff, keine Rechteerweiterung.
- Keine erfundenen Citation-Precision- oder Unsupported-Zahlen.
- Keine Aktivierung von `kb_answer` ohne die 50-Antworten-Messung.

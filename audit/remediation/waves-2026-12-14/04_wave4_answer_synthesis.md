# Wave 4 — Answer Synthesis Readiness

**Datum:** 2026-12-14 (UTC 2026-12-14T22:51Z)
**Status: BLOCKED** (keine lokale LLM-Runtime auf diesem Host; keine 50-Antworten-Messung möglich)

## 1. Erreichbarkeitsprüfung

| Prüfung | Ergebnis |
|---|---|
| `curl -s http://127.0.0.1:11434/api/tags` | Verbindung abgelehnt (`Failed to connect`, HTTP 000) |
| `ollama` auf `PATH` | nicht installiert (`command not found`) |
| Listener auf Port 11434 | keiner |
| GPU | keine (`nvidia-smi` nicht vorhanden) |
| Host | 4 CPU-Kerne, ca. 10 GiB verfügbar, kein Docker-Socket-Zugriff |
| Default-Provider | `kb.answer.provider=none`; `kb_answer` nicht registriert |

## 2. Harness-Gate ohne Provider (isoliertes Home)

```bash
KB_HOME=/tmp/opencode/wave4-home java -jar target/kb.jar \
  --kb.mode=answer-eval --kb.answer.review-limit=50
```

Ergebnis: **Exit 2**, Meldung
`answer-eval: no reachable answer provider is configured (kb.answer.provider=none)`;
**kein** `answer-review.jsonl`/`answer-review.md` geschrieben. Damit erzeugt der Harness
keine leere Scheinmessung.

## 3. Vorbereitete Bewertungsgrundlage (unverändert)

| Baustein | Stand |
|---|---|
| Review-Set | `questions-answer-review.yaml`, **50** Fragen, 10 Produktsets |
| Vorkommen | identisch in `src/main/resources/eval/` und `src/test/resources/eval/` |
| SHA-256 | `4d20f74262aceab9b3a02f7619a01d130f5e02038217dd3095c0b74cc27932ad` |
| Generierung | `temperature: 0`, fester Fragen-für-Frage-Lauf, nur lokaler Ollama-Adapter |
| Verifier | deterministisch: Zitat auflösbar; Zahlen/Identifier im zitierten Chunk belegt; sonst explizite Abstention |
| Bewertungskriterien | Citation Precision ≥ 0,90; Unsupported Claims ≤ 0,05; verlässliche Abstention; kein kritisches Security-Finding; reproduzierbar mit `temperature: 0` |
| `kb_answer` | bleibt aus, bis die Messung vorliegt und freigegeben ist |

## 4. Setup-Anleitung (aktualisiert)

Die Anleitung in `docs/ANSWER-SYNTHESIS.md` wurde mit dem erneut gemessenen Host-Status
(2026-12-14) aktualisiert und enthält den vollständigen reproduzierbaren Ablauf:

```bash
# 1) Ollama lokal installieren (einmalig, nur mit Freigabe)
curl -fsSL https://ollama.com/install.sh | sh

# 2) CPU-taugliches Modell laden (~2 GB)
ollama pull qwen2.5:3b

# 3) Endpoint prüfen (muss HTTP 200 + Modell liefern)
curl -s http://127.0.0.1:11434/api/tags

# 4) 50-Fragen-Review-Paket erzeugen (temperature=0, kein Cloud-Endpoint)
KB_ANSWER_PROVIDER=ollama KB_ANSWER_MODEL=qwen2.5:3b \
  KB_HOME=<freigegebenes Home> java -jar target/kb.jar --kb.mode=answer-eval \
  --kb.answer.review-file=eval/questions-answer-review.yaml \
  --kb.answer.review-limit=50
```

Hinweis: Ein Lauf gegen `./data` ist erst nach Freigabe und vorherigem Backup zulässig;
für einen Trockentest dient eine isolierte Kopie. `kb.answer.endpoint` bleibt auf
`http://127.0.0.1:11434` (kein Cloud-Default).

## 5. Exit-Kriterien

| Kriterium | Status |
|---|---|
| Ollama-Prüfung dokumentiert | **ERFÜLLT** |
| Klar BLOCKED mit exakter Ursache | **ERFÜLLT** (kein Ollama-Binary, kein Listener, kein GPU) |
| Reproduzierbares Setup | **ERFÜLLT** (`docs/ANSWER-SYNTHESIS.md` + obige Sequenz) |
| 50-Antworten-Messung | **NICHT MÖGLICH** (BLOCKED) |
| `kb_answer` aus | **ERFÜLLT** |

**Wave 4 abgeschlossen (BLOCKED) — weiter zu Wave 5.**

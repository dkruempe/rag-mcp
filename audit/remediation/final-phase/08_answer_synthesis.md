# 08 — Answer Synthesis (W3-3, W3-4, F1–F3)

## F1 — Umgebung

| Fakt | Wert |
|---|---|
| CPU | 4 Kerne |
| RAM | 31 GB, ~10 GB verfügbar |
| GPU | keine (`nvidia-smi` fehlt) |
| Ollama | nicht installiert, kein Listener auf 11434 |
| Docker | installiert, aber Socket-Zugriff verweigert (`permission denied`) |

Damit ist ein großer oder GPU-Modellbetrieb nicht sinnvoll. Ein CPU-taugliches Setup:
`qwen2.5:3b` (~2 GB, 4–8 tok/s) oder `qwen2.5:1.5b` (~1 GB). Die Anleitung steht in
`docs/ANSWER-SYNTHESIS.md`; es wird nichts heruntergeladen ohne Freigabe.

## F2 — Review-Harness

`--kb.mode=answer-eval` (neu) schreibt:

- `answer-review.jsonl`: Frage, Produkt, Antwort, Zitate, Verifier-Ergebnis, Evidenz,
- `answer-review.md`: Bewertungsbogen mit leeren Spalten für Citation Precision,
  Unsupported Claims, Vollständigkeit und Notizen.

Der Modus verweigert den Lauf ohne erreichbaren Provider (Exit 2). Ein Lauf auf diesem
Host endet deshalb bewusst mit:

```
answer-eval: no answer provider is configured (kb.answer.provider=none)
answer-eval: start a local Ollama … kb_answer stays disabled until the review passes the gates.
```

Der deterministische Pfad bleibt unabhängig davon vollständig: sechs MCP-Tools,
Retrieval ohne LLM, `kb_answer` wird nur bei konfiguriertem, erreichbarem Provider
registriert (`KbToolCatalogContractTest`).

## F2/F3 — Qualitätsnachweis

| Gate | Ziel | Stand |
|---|---|---|
| Citation Precision | ≥ 90 % | **nicht gemessen** (kein Provider) |
| Unsupported Claims | ≤ 5 % | **nicht gemessen** |
| Abstention | verlässlich | Verifier/Service-Tests grün; reale Messung offen |
| Sicherheit | keine kritischen Fehler | Prompt-Injection-Markierung + Verifier-Tests grün; reale Provider-Prüfung offen |
| Reproduzierbarkeit | gleiche Fragen/Modell | Harness vorhanden |

Zusätzliche Tests dieser Runde: `AnswerServiceTest` (4: verified answer, erfundene Zahl →
Abstention, keine Evidenz → kein Provider-Call, unavailable → nicht ready) und
`OllamaAnswerProviderTest` (3: Request/Response, HTTP 500 → AnswerException, leerer
Endpoint → nicht verfügbar). Der Citation-Verifier allein bleibt ausdrücklich kein
Qualitätsnachweis.

## F3 — Freigabe

`kb_answer` bleibt **deaktiviert** (`kb.answer.provider=none`). Ohne die 50-Antworten-
Messung wäre eine Freigabe eine unbelegte Default-Änderung.

## Status: **PARTIAL / BLOCKED** — Architektur, Verifier und Harness PASS; reale
Provider-Evaluation BLOCKED (keine lokale Runtime, kein Docker-Zugriff).

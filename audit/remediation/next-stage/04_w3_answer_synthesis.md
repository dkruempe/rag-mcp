# 04 — W3 Optionale Answer Synthesis

## Architektur — PASS (deaktiviert)

Package `io.github.dkruempe.kb.answer`:

| Baustein | Aufgabe |
|---|---|
| `AnswerProvider` | austauschbares Interface (`id`, `available`, `generate`) |
| `OllamaAnswerProvider` | lokaler HTTP-Adapter, Timeout, Modell, `num_predict`; kein Cloud-Default, keine Secret-Ausgabe |
| `AnswerVerifier` | deterministisch: Zitat muss auflösen, jede Zahl/jeder Identifier muss im zitierten Chunk stehen |
| `AnswerService` | Retrieval → Provider → Verifier; bei Fehler/Abstention Rückfall auf Evidenz |
| `AnswerResult` | Antwort + Zitate + Verifikation + Evidenz oder explizite Abstention |

Konfiguration: `kb.answer.provider=none` (Default), `model`, `endpoint`,
`timeout-seconds`, `max-tokens`. Nur bei konfiguriertem, verfügbarem Provider
registriert `KbToolCatalog` das Tool `kb_answer`; der Default bleibt bei sechs
Tools. Ohne Provider ist `kb_answer` nicht vorhanden und der deterministische
Pfad exakt unverändert.

## Schutzmaßnahmen

- **Jede Aussage braucht ein Zitat.** Sätze ohne auflösbares `[doc:Lx-Ly]`
  werden abgelehnt.
- **Zahlen/Identifier** werden gegen den zitierten Chunk geprüft; erfundene
  Werte führen zur Abstention.
- **Prompt Injection:** Der Prompt markiert Evidenz explizit als Daten, verbietet
  Anweisungen aus Passagen und Tool-Aufrufe; die Evidenz wird begrenzt
  (max. 5 Chunks, 2000 Token je Chunk).
- **Timeout/Abbruch:** HttpClient-Timeout, `InterruptedException` setzt das
  Interrupt-Flag, jeder Providerfehler wird zur Abstention.
- **Keine stillen Antworten:** `INSUFFICIENT_EVIDENCE` und
  `verification.passed=false` werden als `insufficient=true` zurückgegeben.

## Tests — PASS

`AnswerVerifierTest` (7): gültige Antwort, fehlendes Zitat, nicht auflösendes
Zitat, erfundene Zahl, erfundener Identifier, `INSUFFICIENT_EVIDENCE`,
Prompt-Injection-Markierung. `KbToolCatalogContractTest`: `kb_answer` erscheint
nur mit verfügbarem Provider und liefert Verifikation + Evidenz.

## Reale Provider-Evaluation — BLOCKED

Es ist keine lokale Ollama-Instanz mit einem geeigneten Modell verfügbar. Ohne
diese Messung gibt es **keine** Citation-Precision-/Unsupported-Rate-Zahlen und
damit keine Freigabe als Default. `kb_answer` bleibt deaktiviert
(`provider=none`). Das ist die im Auftrag vorgesehene Konsequenz, keine
Attrappe.

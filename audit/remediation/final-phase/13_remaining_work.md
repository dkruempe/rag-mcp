# 13 — Verbleibende Arbeit

## Offene Findings

| ID | Nächster konkreter Schritt | Blockade |
|---|---|---|
| W1-2 | Db2-for-z/OS-Korpus erweitern (Admin/Commands ingestieren) oder dauerhaft „codes only“ lassen und die Entscheidung als ADR festhalten | Produkt-/Lizenzfreigabe |
| W1-1 | IBM-unscoped-Ziel 0,90/0,75: Produkt-Evidenz um Satz-/Feld-Evidenz ergänzen (z. B. Titel-/Heading-Term-DF) und auf Dev messen; Holdout erst nach dem Einfrieren erneut | keine technische; Messzeit |
| W2-3 | Gelabeltes Konfliktset (≥ 50 Paare) bauen, Precision/Recall der Wertkonflikte messen, Entitätsphrase ggf. auf vollständige Chunks statt Snippets stützen | Evaluationsset |
| W2-2 | Variante entwerfen, die den Kandidatensatz erweitert (anderes Feld/Tokenizer/Sprache), nicht nur die Reihenfolge; erst dann Default-Diskussion | keine |
| W3-3/W3-4 | Ollama mit `qwen2.5:3b` starten, `--kb.mode=answer-eval` (50 Fragen) laufen lassen, Review-Bogen unabhängig bewerten; `kb_answer` erst bei Citation Precision ≥ 0,90 und Unsupported ≤ 0,05 freigeben | lokale Runtime (Docker-Socket derzeit ohne Berechtigung) |
| W4-4 | Produktiven Full-Rescan im Wartungsfenster nach dem Runbook in `docs/PDF-QUALITY.md`; vorher Backup + isolierte Kopie | Wartungsfenster/Freigabe |
| W2-4 | Follow-ups um „mehr aus diesem Dokument“ (nicht nur Sektion) erweitern, falls der Reader das braucht | keine |

## Technische Schulden / Beobachtungen

- `EvidenceClusters` extrahiert Werte aus Snippets; die Genauigkeit hängt an der
  Snippet-Grenze. Eine Chunk-basierte Extraktion wäre präziser, kostet aber
  `kb_get_document`-Reads.
- `JobHistoryService` liest maximal 200 Admin-Jobs und 50 Batch-Instanzen; für sehr große
  Historien braucht es eine SQL-seitige Pagination.
- `BackupStatus` liest Manifest-JSON pro Aufruf; bei vielen Bundles lohnt ein Cache.
- Die `DashboardView`-Records sind additiv gewachsen; ältere Clients ignorieren die neuen
  Felder, ein Contract-Test für das JSON-Schema wäre sinnvoll.
- `ProductEvidence`-Cache ist pro Index-Generation; bei sehr vielen unterschiedlichen
  Query-Termen wird er geleert (kein LRU). Gemessen unkritisch, aber beobachtbar.

## Nicht ausgeführt (bewusst)

- Kein produktiver Rescan, keine Retention-Löschung, keine Credential-/Lizenzänderung.
- Kein Commit, kein Push, kein Worktree.

## Nächster Meilenstein

Die nächste Runde sollte (1) den Konflikt-Evaluationssatz bauen, (2) die
Produkt-Evidenz um Titel-/Heading-Terme erweitern und auf Dev messen, (3) den PDF-Rescan
im Wartungsfenster ausführen und (4) — sobald eine lokale Runtime freigegeben ist — die
50-Antworten-Messung durchführen. Erst danach ist eine `kb_answer`-Freigabe diskutierbar.

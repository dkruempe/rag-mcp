# 04 — Korpusqualität und z/OS (W1-2, W1-5)

## W1-2 — z/OS: Bestandsaufnahme und Kennzeichnung

**Bestand (Derby, ACTIVE):** Das Produkt `db2-zos` enthält genau ein Dokument:
„Db2 12 for z/OS: Codes“ (ID 113, 3.415 Chunks). Es fehlen Administration, SQL Reference,
Performance, Security, Installation usw. `db2-luw` hat 9 Dokumente / 17.251 Chunks;
`zos` 5 / 5.243, `cics` 8 / 7.887, `cobol` 2 / 3.904, `hlasm` 4 / 3.634.

**Umgesetzt:**

- Filterlabel `Db2 for z/OS (codes only)` in der UI/Filter-API.
- `kb_search` liefert bei effektivem Produkt `db2-zos` additiv
  `coverage: {scope: "codes_only", note: "…"}`.
- `docs/SEARCH.md` und `docs/CONFIGURATION.md` benennen die Grenze; keine
  Vollständigkeitsaussage.
- Test: `KbToolCatalogContractTest.db2ZosResponseIsMarkedCodesOnly`.

**Offen:** Anreicherung des Korpus ist eine Produkt-/Lizenzentscheidung und wurde nicht
vorgenommen. Der Status bleibt „Codes only“, bis Quellen freigegeben sind.

## W1-5 — Duplikate, Boilerplate und Review-Plan

`ops/DuplicateReport` erweitert den bestehenden Report um eine deterministische
Review-Planung:

| Regel (in Reihenfolge) | Aktion |
|---|---|
| Dokument ohne Chunks | `DISABLE` |
| gleicher Titel, unterschiedliche Produkte | `KEEP` (keine Duplikate) |
| gleicher Titel, unterschiedliche Versionen | `KEEP` (versionierte Doku) |
| identischer **raw content_hash** | ein `KEEP`, Rest `DROP` |
| sonst (auch gleicher First-Chunk-Hash) | `INVESTIGATE` |

Der Report nennt zusätzlich eine exakte Duplikatliste über **alle** Titel
(`findDuplicateContentGroups`, `document_outline`-unabhängig) und eine geschätzte
Wirkung (`-Dokumente`, `-Chunks`) vor dem nächsten `rebuild-index`. Ein First-Chunk-Hash
allein löst **nie** einen Drop aus: Boilerplate („About this information“) wiederholt sich
über verschiedene Seiten.

**Messung auf `kb-audit-home` (Dry-Run, keine Änderung):**

| Kennzahl | Wert |
|---|---:|
| Titelgruppen | 93 |
| Dokumente in Gruppen | 299 |
| identische First-Chunk-Paare | 2.927 (Boilerplate, kein Duplikatbeweis) |
| abweichende Paare | 216 |
| exakte Content-Hash-Gruppen | **1** |
| `DROP` | **1 Dokument / 7 Chunks** (JUnit „Overview“, IDs 6121/6123) |
| `DISABLE` | 0 |
| `INVESTIGATE` | 281 |

**Simulation auf isolierter Kopie** (`scripts/dedupe-simulate.sh`,
`/home/dominik/kb-dedupe-sim`, Quelldaten lesend):

1. Kopie ohne `raw/` (2,6 GB Derby+Modelle), `rebuild-index` → 97.313 Chunks.
2. Eval `questions-ibm` hybrid: **0,741 / 0,559** (p95 155 ms).
3. Review-Plan: 1 `DROP` (ID 6123), `DISABLE` der Kopie, `rebuild-index` → 97.306 Chunks.
4. Eval erneut: **0,741 / 0,559** (p95 218 ms).

Ergebnis: Ein exakter Duplikat-Drop ändert die Retrieval-Metriken nicht; der
First-Chunk-Boilerplate-Befund rechtfertigt keine Löschung. Kein Produktivbestand wurde
angefasst.

**Grenzen:** Near-Duplicate-Erkennung (inhaltlich ähnlich, anderer Hash) bleibt
`INVESTIGATE`; es gibt noch keinen Ähnlichkeits-Score. Der Report ist rein lesend.

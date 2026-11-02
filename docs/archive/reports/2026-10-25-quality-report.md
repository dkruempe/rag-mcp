---
status: archived
updated: 2026-10-26
supersedes: []
---

# Qualitätsbericht: Gold-Hygiene und Korpus-Duplikate

> **Historischer Stand – vor Parser-Fix/Re-Ingest.** Alle Zahlen in diesem Bericht
> beziehen sich auf den **alten Index mit 27 617 Chunks** (146/160, 0,913/0,802).
> Sie bleiben als Vorher-Stand gültig, sind aber **nicht** die aktuelle Baseline und
> dürfen nicht direkt mit späteren Läufen verglichen werden.
> **Aktuelle Baseline:** [PDF-QUALITY.md §10.4](../../PDF-QUALITY.md#104-ergebnis-nach-re-ingest-2026-10-25-aktuelle-baseline)
> (27 497 Chunks, 159/160, 0,994/0,870).

**Stand:** 2026-10-25
**Bezug:** [PLATFORM-PLAN.md](../plans/2026-10-25-platform.md) · [PDF-QUALITY.md](../../PDF-QUALITY.md) · [SEARCH.md](../../SEARCH.md)
**Status:** umgesetzt (Commit `6986619`); nur Gold-Labels, keine Frage, kein Index und keine Gewichte geändert
**Basis:** IBM 160, Hybrid, Top-10, damalige Derby-DB (27 617 Chunks, Stand vor Parser-Fix/Re-Ingest)

## 1. Ergebnis

| Metrik | vorher | nachher | Delta |
|---|---|---|---|
| Recall@10 | **0,88125** | **0,91250** | +0,03125 (+3,13 pp) |
| MRR@10 | **0,74536** | **0,80230** | +0,05693 |
| Recall@10 strict | 0,85625 | **0,88750** | +0,03125 |
| MRR@10 strict | 0,72834 | **0,78563** | +0,05729 |
| p50 | 70 ms | 67 ms | −3 ms |
| p95 | 187 ms | 137 ms | −50 ms |
| Gültige Fragen | 160/160 | 160/160 | unverändert |

- **19 Fragen** mit korrigierten Gold-Labels.
- **0 Fragen entfernt.** Jede Rest-Miss hat einen realen Abschnitt in der DB.
- **0 exakte Korpus-Duplikate** (weder `document.content_hash` noch `chunk_hash` über Dokumente).
- Latenz ist laufzeitabhängig; die Gold-Labels ändern weder Index noch Ranking-Gewichte. Die p95-Verbesserung ist deshalb kein Modellgewinn, sondern Messrauschen/Last.

Berichte:

- vorher: `data/eval/gold-hygiene-before/` (`eval-report.json`, `eval-report.md`, `eval-diagnostics.md`)
- nachher: `data/eval/gold-hygiene-after/`

Reproduktion (beide Läufe identisch, nur Ausgabeverzeichnis getauscht):

```bash
KB_HOME=./data java -jar target/kb.jar \
  --spring.config.additional-location=file:examples/ibm-manuals.yml \
  --kb.mode=eval --kb.eval.file=src/test/resources/eval/questions-ibm.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10 --kb.eval.diagnostics=true \
  --kb.eval.output-dir=data/eval/gold-hygiene-after
```

## 2. Änderungsprotokoll Gold-Labels

Frage-IDs und Fragetexte bleiben unverändert. `ext` = `external_id`, `re` = `title_regex`.

| Frage | Alt (Gold) | Neu (Gold) | Grund |
|---|---|---|---|
| `cobol-ident-initialize` | ext `cobol_language_reference.pdf`; „INITIALIZE statement“ | re `.*(Language Reference\|Programming Guide).*`; „INITIALIZE“ | Beide Handbücher enthalten den Abschnitt; PG-Top-1 heißt „Initializing a structure (INITIALIZE)“. |
| `cobol-ident-inspect` | ext LR; „INSPECT statement“ | re beide; „INSPECT statement“ | PG hat „Examples: INSPECT statement“; LR bleibt autoritativ. |
| `cobol-ident-json-parse` | ext LR; „JSON PARSE statement“ | re beide; „JSON PARSE statement“ | PG hat „Preventing data items … by the JSON PARSE statement“. |
| `cobol-nat-elementary-moves` | ext LR; „Elementary moves“ | re beide; „elementary“ | PG-Abschnitt „Assigning values to elementary data items (MOVE)“ ist dieselbe Thematik. |
| `cobol-nat-nested-if` | ext LR; „Nested IF statements“ | re beide; „nested IF statements“ | PG hat „Using nested IF statements“. Label korrigiert; Abschnitt bleibt außerhalb Top-10. |
| `cobol-nat-binary-search` | ext LR; „Binary search“ | re beide; „binary search“ | PG hat „Doing a binary search (SEARCH ALL)“ / „Example: binary search“. |
| `cobol-nat-declaratives` | ext LR; „DECLARATIVES and END DECLARATIVES“ | re beide; „declarative“ | Einzahl deckt LR „Declaratives“, „EXCEPTION/ERROR declarative“ und PG „Declaratives“ / „Coding ERROR declaratives“ ab. |
| `cobol-nat-changing-case` | ext PG; „Changing case (UPPER-CASE, LOWER-CASE)“ | re beide; „UPPER-CASE“ | PG-Abschnitt enthält den Begriff; LR dokumentiert `UPPER-CASE` als Intrinsic Function. |
| `cobol-nat-relational-comparison` | ext PG; „Arithmetic comparisons (relation conditions)“ | ext LR; „Numeric comparisons“ | Der PG-Abschnitt vergleicht Fest-/Gleitkomma-Arithmetik, nicht relationale Operanden. LR „General relation conditions > Numeric comparisons“ ist die exakte Antwort. |
| `cobol-de-comments` | ext LR; „Comments“ | ext LR; „Comment lines“ | „Comments“ traf zuerst das Preface „How to send your comments“ (0 Chunks). „Comment lines“ ist der Quelltext-Abschnitt (Spalte 7, `*`/`/` bzw. `*>`). |
| `cics-dpl` | ext `intercommunication_pdf.pdf`; „CICS distributed program link“ | re `.*(Developing CICS Applications\|Intercommunication Guide).*`; „distributed program link“ | Beide CICS-Handbücher dokumentieren DPL; Top-1 lag im Developing-Handbuch. |
| `cics-commarea-to-channels` | ext `application-programming_pdf.pdf`; „Migrating from COMMAREAs to channels“ | re `.*(Developing CICS Applications\|Introduction to CICS Transaction Server).*`; gleicher Heading | „9.22.5 Migrating from COMMAREAs to channels and containers“ existiert wortgleich im Intro-Handbuch. |
| `cics-return-immediate` | ext `application-programming_pdf.pdf`; „RETURN IMMEDIATE“ | ext gleich; „Send/receive mode“ | Der dedizierte Abschnitt „RETURN IMMEDIATE“ existiert im Outline, hat aber **0 Chunks**. Die Antwort steht im Elternabschnitt „Send/receive mode“ (4 Chunks). |
| `db2-perf-db2pd` | ext `db2_perf_tune_115.pdf`; „db2pd“ | re `.*(Performance Tuning\|Command Reference).*`; „db2pd“ | Command Reference enthält den autoritativen `db2pd`-Befehl; Performance Tuning ist Zweitquelle. |
| `db2-perf-db2look` | ext Performance Tuning; „db2look“ | re beide; „statistics and DDL extraction tool“ | Command Reference ist die primäre Befehlsreferenz. Der Heading-Filter beginnt bewusst nicht mit `db2look`, weil ziffernhaltige erste Wörter als Abschnittsnummer interpretiert werden (`db2look` → `Db2`). |
| `zos-lpa` | ext `zos_abcs_vol1.pdf`; „5.7.5 Link pack area“ | re `.*(ABCs of z/OS System Programming Volume 1\|z/OS Basics).*`; „Link pack area“ | Beide Handbücher haben denselben LPA-Abschnitt (Basics 16.3.3, ABCs 5.7.5). |
| `zos-zfs-sysplex-filesys` | ext `zos_abcs_vol9.pdf`; „8.26 Using the sysplex=filesys parameter“ | ext gleich; „Using the sysplex=filesys parameter“ | DB enthält 8.26 **und** 8.27 mit identischem Titel (Fortsetzung). Die Nummer erzwang Rang 2 gegen 8.27. |
| `zos-linkage-editor` | ext `zos_basics.pdf`; „10.3.8 How a load module is created“ | ext gleich; „10.3.7 How a linkage editor is used“ | 10.3.8 beschreibt die Erzeugung des Load Modules, nicht den Linkage Editor. 10.3.7 ist der gefragte Abschnitt. |
| `zos-bpxbatch-de` | ext `zos_abcs_vol9.pdf`; „6.96 The BPXBATCH utility“ | ext gleich; „BPXBATCH utility“ | Mehrere BPXBATCH-Abschnitte (6.96, 6.97, 6.98, 15.21); der breitere exakte Titel akzeptiert alle autoritativen Stellen. |

### Nicht geändert

- Fragen mit korrektem Gold, die nur knapp hinter Top-1 liegen (z. B. `cics-link-commarea-migrate`, `cobol-nat-group-moves`, `db2-cmd-reorg-table`, `zos-dataset-encryption`).
- Dokumentweite Fragen ohne `heading_contains` (`db2-sqlcode-803`, `cics-return`, `cics-commarea`, `zos-program-management`, `zos-program-object`): bereits Rang 1, keine Mehrdeutigkeit.
- Keine Retrieval-Gewichte, kein Index, keine Chunk-Größe und kein Fragewort wurde angepasst.

## 3. Verbleibende Misses nach der Bereinigung

Nachher (alter Index, Stand vor Parser-Fix): **146/160 Treffer**, 14 Misses. Alle haben einen existierenden, inhaltlich passenden Abschnitt; es wurde keine Frage entfernt.

| Frage | Ursache | Evidenz in der DB |
|---|---|---|
| `cics-getmain-shared` | Retrieval | „GETMAIN SHARED command“ existiert (1 Chunk), nicht in Top-10. |
| `cics-return-immediate` | leerer Spezialabschnitt | „RETURN IMMEDIATE“ 0 Chunks; Antwort im Elternabschnitt „Send/receive mode“ (4 Chunks), ebenfalls nicht Top-10. |
| `cobol-nat-nested-if` | Retrieval | „Nested IF statements“ (LR) / „Using nested IF statements“ (PG) existieren, nicht Top-10. |
| `cobol-nat-nested-programs` | Retrieval | „Calling nested COBOL programs“ (2 Chunks), nicht Top-10. |
| `cobol-nat-external-clause` | Retrieval | „Sharing data by using the EXTERNAL clause“ (1 Chunk), nicht Top-10. |
| `cobol-de-comments` | Retrieval | „Comment lines“ (1 Chunk), nicht Top-10; Label jetzt eindeutig. |
| `db2-sql-truncate` | Retrieval | „TRUNCATE“ (6 Chunks), nicht Top-10. |
| `db2-sql-savepoint` | Retrieval | „SAVEPOINT“ (4 Chunks), nicht Top-10. |
| `db2-sql-listagg` | Retrieval | „LISTAGG“ (4 Chunks), nicht Top-10. |
| `db2-cfg-applheapsz` | leerer Abschnitt | „applheapsz – Application heap size“ 0 Chunks; Parameter wird nur in „Configuration parameters summary“ / „appl_memory“ erwähnt. Gold bleibt korrekt, Question bleibt gültig. |
| `db2-ha-hadr` | Retrieval | „High availability disaster recovery (HADR)“ (7 Chunks), nicht Top-10. |
| `db2-sec-rcac-rules` | Retrieval | „Row and column access control (RCAC) rules“ (1 Chunk), nicht Top-10. |
| `zos-zfs-mount-de` | Retrieval | „9.31 Mounting zFS file systems“ (1 Chunk), nicht Top-10. |
| `zos-hardlink-de` | Retrieval | „9.3 Hard links“ (1 Chunk), nicht Top-10. |

**Keine Löschung:** Keine Frage ist unbeantwortbar. Die zwei Fälle mit leerem Spezialabschnitt (`cics-return-immediate`, `db2-cfg-applheapsz`) sind Chunking-/Retrieval-Baustellen, keine Gold-Fehler; ein Entfernen würde das Problem nur verdecken.

## 4. Exakte Duplikate im Korpus

Geprüft auf der aktuellen Derby-DB (`SA.document`, `SA.chunk`):

| Prüfung | Ergebnis |
|---|---|
| Dokumente | 112 |
| `document.content_hash` distinct | 112 |
| Dokumente mit identischem `content_hash` | **0** |
| Chunks | 27 617 |
| `chunk.chunk_hash` distinct | 27 614 |
| `chunk_hash`-Gruppen über **mehrere** Dokumente | **0** |
| `chunk_hash`-Gruppen innerhalb **eines** Dokuments | 3 Paare |

Die drei Intra-Dokument-Paare liegen alle in Dokument 101 („IBM Db2 V11.5: Built-In Routines and Views“), Abschnitt `SNAPDB` (Chunk-Ordinale 2362/2427, 2367/2432, 2371/2436). Es sind wiederholte Tabellen-/Beschreibungszeilen aus dem PDF, kein dokumentübergreifendes Duplikat.

**Ergebnis: keine exakten Korpus-Duplikate.** Die bisherige Aussage aus dem Plan wird bestätigt.

## 5. Near-Duplicates über Handbücher

- 195 Leaf-Heading-Titel kommen in mehr als einem Dokument vor; 128 davon haben Chunks in mindestens zwei Dokumenten.
- Der Großteil sind Boilerplate-/Rahmenseiten: `Page 1`, `Page 2`, `Front cover`, `Back cover`, `About this PDF`, `Related publications`, `IBM Redbooks`, `Online resources`.
- Der Rest sind generische API-/Handbuchkapitel (`Format`, `Parameters Descriptions`, `Returned Value`, `Examples`) und echte Themenüberschneidungen, z. B.:
  - `Link pack area` in z/OS Basics 16.3.3 und ABCs Volume 1 5.7.5,
  - `Distributed program link` in Developing CICS Applications und Intercommunication Guide,
  - `Migrating from COMMAREAs to channels` in Developing CICS Applications und Introduction to CICS.
- Keine dieser Stellen hat identische `chunk_hash`-Werte. Die Texte sind handbuchspezifisch (anderer Kontext, andere Beispiele, andere Seiten).

**Schlussfolgerung:** Near-Duplicates zwischen Handbüchern sind legitime, unterschiedliche Inhalte. Sie sind kein Grund, valide Handbücher zu löschen. Die Gold-Fixes akzeptieren solche parallelen autoritativen Stellen bewusst über `title_regex`, statt eines der Handbücher zu entfernen.

Residualer Boilerplate (z. B. `Page 1`/`Page 2`, Cover, Related publications) ist ein separater Cleanup-Kandidat für den Parser/Boilerplate-Filter. Er ist nicht Teil dieses Gold-/Duplikat-Schnitts und wurde hier nicht gelöscht.

## 6. Guardrails

- Dieser Schnitt ändert ausschließlich `src/test/resources/eval/questions-ibm.yaml` und diesen Bericht.
- Keine Produktionsdatei, kein Test, keine `application.yml`, kein Docker-/Gitea-Setup und keine andere Doku wurde durch diesen Schnitt angepasst.
- Keine destruktiven DB-Kommandos; die DB wurde ausschließlich lesend geprüft.
- Kein Commit.

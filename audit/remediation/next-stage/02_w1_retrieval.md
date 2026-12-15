# 02 — W1 Retrieval-Vertrauen

## W1-1 Unscoped-Pfad und Produktprior — PARTIAL

**Ausgangslage:** IBM 162 unscoped 0,728/0,546; scoped 0,969/0,852. 111 von 162
Fragen nennen kein Produkt.

**Umgesetzt:**
- Auto-Scope erkennt jetzt auch starke IBM-Signale (SQLCODE, SQLSTATE, SYSCAT,
  TABLESPACE, CSECT/DSECT, COMMAREA/DFH, JCL/RACF, …), nicht nur Produktnamen.
- Leerer geratener Scope fällt auf unscoped zurück, statt eine leere Seite zu
  liefern (`SearchService.execute`).
- Zwei evidenzbasierte, messbare Hebel wurden implementiert und gemessen:
  - `kb.search.unscoped-product-prior-*`: hebt den dominanten Produktanteil im
    Kandidatenkopf (kein Filter).
  - `kb.search.unscoped-heading-rerank`: wendet den IBM-Heading-Rerank unscoped
    an (mit IBM-Signal-Gate).

**Messungen (audit-home, identischer Fingerprint):**

| Variante | IBM 162 unscoped | Mixed 20 unscoped |
|---|---|---|
| Baseline | 0,747 / 0,565 | 0,900 / 0,800 |
| Produktprior 1,15 | 0,735 / 0,545 | – |
| Produktprior 1,10 / min 8 / margin 3 | 0,741 / 0,555 | – |
| Heading-Rerank alle unscoped | 0,858 / 0,713 | 0,900 / **0,729** |
| Heading-Rerank mit IBM-Signal-Gate | 0,747 / 0,569 | 0,900 / 0,800 |

**Ergebnis:** Der Kandidatenkopf ist kein verlässliches Produktsignal; beide
Hebel bleiben standardmäßig aus. Der breite Heading-Rerank verbessert IBM
deutlich, verschlechtert aber das Mixed-Set (MRR −0,071) und ist deshalb nicht
Default. Das Ziel 0,90/0,75 ist für die 111 produktneutralen Fragen mit diesen
Mitteln nicht erreichbar. Das ist eine gemessene Ursachenanalyse, keine
künstliche Optimierung.

**Nächster technischer Schritt:** ein Produktsignal aus echten Korpus-Statistiken
(Term-Dokumenthäufigkeit je Produkt), vorab auf einem eingefrorenen Holdout
gemessen. Nicht weitere Regexe.

## W1-2 Db2-Plattform und z/OS-Korpus — PARTIAL

- `effective_product`/`effective_version` und `platform_ambiguous` werden aus dem
  effektiven Scope berechnet; `product=db2` warnt bei gemischten Treffern.
- Datenlage: `db2-zos` enthält genau ein Dokument (Codes, 3.415 Chunks);
  `db2-luw` neun Dokumente. Eine z/OS-Frage außerhalb der Codes ist nicht
  beantwortbar.
- **Entscheidung:** `db2-zos` bleibt als „Codes only“ dokumentiert; die
  Plattformwarnung + der Plan (`db2_platform`) machen die Grenze sichtbar. Eine
  Anreicherung des Korpus ist eine Produkt-/Lizenzentscheidung und wurde nicht
  vorgenommen.

## W1-3 Deutsch — PASS

- `gesperrt → lock` (alter `locked`-Seed wird beim Start entfernt),
  `Sperre → lock`.
- Live: „Tabelle ist gesperrt“ unscoped liefert PostgreSQL `LOCK` (nicht mehr
  Home-Assistant) und `product_ambiguous=true`; mit `product=db2` den
  Db2-`LOCK TABLE`-Treffer.

## W1-4 Mehrprodukt — PARTIAL

- Der Planer erkennt ≥2 Produkte und erzeugt `sub_questions`; `kb_search` führt
  je Produkt eine gescopte Suche aus, führt `sub_questions_covered` und setzt
  `partial_evidence`, ohne eine Vollständigkeit zu behaupten.
- Live „Spring Batch → Db2“: zwei Teilfragen mit Evidenz, `partial_evidence`.
- Das Kern-Retrieval (ein Ranking) bleibt unverändert; eine echte gemeinsame
  Evidenzaggregation ist W2-2.

## W1-5 Duplikate und Boilerplate — PARTIAL

- Der Boilerplate-Filter deckt jetzt zusätzlich „About this information“,
  „Glossary“, „Related publications“, „How to send your comments“,
  „Safety/legal notices“ (nur IBM-Produkte).
- Der bestehende `--kb.mode=duplicate-report` bleibt der reproduzierbare,
  nicht-destruktive Befund (Gruppen, First-Chunk-Hash, identische/abweichende
  Paare).
- **Nicht ausgeführt:** Löschung/Bereinigung. Sie braucht einen Review des
  Reports, ein Backup und einen Rescan; der Produktivbestand wurde nicht
  angefasst. Der Filter wirkt erst nach `--kb.full-rescan=true`.

## W1-6 Holdout — PASS (mit Datenlücke)

- `src/main/resources/eval/holdout/questions-holdout.yaml`: 240 Fragen,
  15 je Produkt, wo der kuratierte Quellbestand reicht (Seed `20261214`,
  vom Optimizer nicht genutzt).
- `holdout.sha256` + `scripts/check-holdout.sh` + `HoldoutFreezeTest` schützen
  vor stillen Änderungen.
- Datenlücke: `db2` (6), `db2-zos` (3), `spring-boot` (6) haben weniger als 15
  kuratierte Fragen; das ist im Test und hier festgehalten, nicht kaschiert.

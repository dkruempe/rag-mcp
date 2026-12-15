# 00 – Executive Summary

**Datum:** 2026-12-13 · **Basis:** HEAD `2b92c9c`, Korpus 97.313 Chunks / 6.243 Dokumente
**Gesamtbewertung:** **7,7 / 10** (Bandbreite 7,4–7,9; Gewichtung in `08`)
**Vergleich:** Die bisherige 8,4/10 ist **nicht** vergleichbar (andere Dimensionen,
andere Gewichte, UI-fokussiert) und wird nicht übernommen.

---

## 1. Das Kurzurteil

RAG-MCP ist technisch deutlich besser als der Durchschnitt lokaler RAG-Werkzeuge. Der
Retrieval-Kern ist auf dem kuratierten IBM-Korpus exzellent (Recall@10 0,969,
MRR@10 0,852, p95 148 ms), die Belegtransparenz ist vorbildlich (Chunk-ID,
Zeilenbereich, PDF-Seite, Quellzeile), und die Engineering-Disziplin ist hoch
(1.904 Tests, PMD, Docs-Gates, MCP-Contract-Test, E2E).

Der Bruch liegt **nicht** im Kern, sondern auf dem Pfad, den ein Agent tatsächlich
nimmt:

- **Ohne Produktfilter** fällt IBM von 0,969/0,852 auf **0,728/0,546**. Der MCP-Default
  ist für Fragen ohne Produktnamen genau dieser ungefilterte Aufruf. Ein Agent, der die
  Tool-Beschreibung überliest, verliert ein Viertel des Recalls.
- **Mehrprodukt- und Plattformfragen** werden nicht als solche behandelt. „Spring Batch
  schreibt in eine Db2-Tabelle“ ist `answerable=false`; „Db2 für z/OS vs. Db2 LUW“ liefert
  die Klappentexte des Codes-Buchs; `product=db2` mischt z/OS und LUW, ohne im
  Auto-Scope-Fall (`filters.product=null`) zu warnen.
- **Answerability ist eine Term-Coverage-Heuristik.** Sie sagt „answerable“ mit 60 %,
  während der Top-Treffer das falsche Handbuch ist – sichtbar im Screenshot
  `shots/audit-german-unscoped.png`. Die Messung FPR 4,7 % / TPR 93,6 % ist außerdem
  gegen ein **veraltetes Negativset** erhoben: Mindestens 5 der 14 „False Positives“
  sind heute korrekte Antworten, weil PostgreSQL, Docker, Gradle, Kubernetes und
  TypeScript inzwischen im Korpus liegen.
- **Der MCP-Vertrag ist gut, aber nicht sauber.** `answerability_status` fehlt,
  Fehler kommen mal als `{code}`, mal als `{error}`, `section_ordinal=0..5` ist für
  Doc 102 „unknown“ trotz „valid range 0..373“, und eine Suche kostet mit Tool-Schema
  und Antwort leicht **6.000–7.000 Tokens**.
- **Der Betrieb ist belastbar, aber nicht disaster-ready.** Der Index ist READY und
  konsistent, aber es gibt **kein aktuelles, verifizierbares Vollbackup** (nur zwei
  Legacy-Bundles ohne Manifest, letzter Ingest 2026-12-08), und `/actuator/health`
  braucht unter Last 2,9–4,9 s bei einem Docker-Timeout von 5 s.

---

## 2. Die fünf größten Stärken

1. **Belegtes Retrieval statt Behauptung.** Jeder Treffer ist auflösbar; `kb_get_document`
   liefert den vollständigen Chunk, Nachbarn, `next_chunk_id`, `line_range_alignment`.
   Das ist besser als bei vielen kommerziellen Suchen.
2. **Messkultur.** Goldsets, Negativset, Corpus-Fingerprint, Corpus-Drift-Schutz,
   Tune/Validate-Split, Optimizer, Stage-Timings. Die Zahlen sind reproduzierbar.
3. **Robuster Einzelprozess.** Ein JVM, Derby/H2 als SoT, Lucene als abgeleiteter Index,
   atomarer Rebuild, Keyword-Fallback ohne Modell, ONNX-Guardrails, keine Cloud.
4. **Sauberer MCP-Kern.** Sechs Tools, vier Hints, stateless HTTP, strukturierte Fehler
   (überwiegend), Pagination, Deep-Links, Selbstbeschreibung (`score_kind`,
   `snippets_are_excerpts`, `chunk_kind`).
5. **Echte Agenten-Nutzung.** Der OpenCode-Harness dieser Sitzung nutzt dieselbe Software
   als `kb.intern` mit identischem Korpus-Fingerprint. Das ist kein Laborartefakt.

---

## 3. Die fünf größten Risiken

| # | Risiko | Wirkung | Beleg |
|---|---|---|---|
| 1 | **Ungefilterter Default** verliert 24 pp Recall | Agenten zitieren falsche oder fehlende Passagen, ohne es zu merken | `eval --ignore-product` |
| 2 | **Answerability-False-Positives** bei langen PDF-Chunks | „can answer this“ + falsches Handbuch; Vertrauensverlust | Screenshot, `db2`-Fall |
| 3 | **Veraltetes Negativset** | FPR/TPR sind keine belastbare Qualitätsaussage mehr; Produkte außerhalb IBM/Spring unvalidiert | `answerability.json`, 5 Gegenproben |
| 4 | **Kein aktuelles Vollbackup** | Datenverlust der Roh-PDFs/DB bei Hardwarefehler; `verify-backup` scheitert | `verify-backup`-Lauf |
| 5 | **Health/Shutdown unter Last** | Container-Healthcheck 5 s vs. 2,9–4,9 s; Graceful Shutdown kann Minuten dauern; SIGKILL-Risiko während ONNX | `health-under-load.py`, Dockerfile |

---

## 4. Wo der größte ungenutzte Mehrwert liegt

Nicht in einem Chat-UI. Der größte ungenutzte Mehrwert liegt in den **vorhandenen
strukturierten Belegen**:

- **Evidenz-Verdichtung:** mehrere Treffer zu einem Thema clustern, Widersprüche zwischen
  Produkten/Versionen markieren, die belegte Passage in den Kontext der Sektion stellen.
- **Deterministische Query-Planung:** Produkt/Plattform aus der Frage ableiten,
  mehrdeutige Begriffe („lock“, „table“) gegen den Korpus disambiguieren, Unterfragen
  aus mehreren Produkten getrennt beantworten.
- **Optionale, streng belegte Antwort Synthesis:** ein Provider-Interface, das nur
  Aussagen zulässt, die durch zurückgegebene Chunks gedeckt sind (`[doc:Lx-Ly]`), mit
  Verifikation und ohne Standard-LLM.

Das ist die Brücke von „Suchmaschine mit Zitaten“ zu „verlässlicher Evidenzschicht für
Agenten“ – ohne die ressourcenschonende Architektur aufzugeben.

---

## 5. Die drei Entwicklungen mit dem größten qualitativen Sprung

1. **Vertrauenswürdige Antwortbarkeit und Evidenzqualität.**
   Negativset erneuern und nach Produkten schichten; einen `support`-Wert (nicht
   Coverage) einführen; Plattform- und Mehrprodukt-Disambiguierung; den ungefilterten
   Pfad entweder verbessern oder im MCP klar als „scoped preferred“ führen.
   *Wirkung:* weniger falsche positive Aussagen, höhere Agenten-Zuverlässigkeit.
2. **Agentengerechter MCP-Vertrag und Token-Effizienz.**
   Ein Antwortformat statt Text + Structured Content; kompakte Tool-Schemas;
   `answerability_status`, `effective_product`, `platform_ambiguous` konsistent;
   stabile Fehlerhülle; echte Sektionsliste; `include_highlights=false` als Default;
   Response-Profile (`brief`/`full`).
   *Wirkung:* 40–60 % weniger Kontextverbrauch, weniger Fehlbedienung.
3. **Optionale, belegte Antwort-Synthesis + deterministische Query-Planung.**
   Drei Betriebsarten (Retrieval, Enhanced Retrieval, Answer Synthesis) mit
   austauschbarem Provider; jede Aussage muss auf einen Chunk zeigen; ohne Provider
   bleibt alles wie heute.
   *Wirkung:* der Name „RAG“ wird eingelöst, ohne die Local-First-Architektur zu brechen.

---

## 6. Was bewusst nicht gebaut werden sollte

- **Kein Multi-Tenant, keine Cluster, keine externe Vector-DB.** Das ist der Kern der
  Positionierung, nicht eine Lücke.
- **Kein verpflichtendes LLM.** Retrieval, Zitate und Answerability müssen ohne Provider
  funktionieren.
- **Kein Chat-UI als Standard.** Ein Chat ohne Belegprüfung ist genau das Problem, das
  dieses Produkt löst.
- **Kein UI-Frameworkwechsel, kein Redesign.** Die visuelle Sprache ist konsistent.
- **Keine OCR-Pipeline, kein vollständiges CMS, kein Auto-Ingest „alles“.** Fokus auf
  technische Dokumentation mit Textlayer.
- **Keine automatische Anwendung von Optimizer-Empfehlungen ohne Holdout.** Die
  gegenwärtigen Sets sind zu klein und zu stark auf die Fragen getunt.

---

## 7. Nächster konkreter Implementierungsauftrag

**Ein „Trust & Contract“-Auftrag, eine Welle, klar abgrenzbar:**

1. MCP-Vertrag konsolidieren: `answerability_status`, einheitliche Fehlerhülle,
   `effective_product`, `platform_ambiguous` auch bei Auto-Scope, echte Sektionsliste,
   `kb_list_sources` mit Produktfeld.
2. Antwortformat entschlacken: standardmäßig **nur** Structured Content (oder nur Text),
   `include_highlights=false`, `brief`-Profil; Messung des Tokenverbrauchs vor/nach.
3. Evaluationsvalidität herstellen: Negativset auf den heutigen Mehrprodukt-Korpus neu
   labeln, je mindestens 50 echte Off-Corpus- und 50 Near-Miss-Probes, FPR/TPR je
   Produkt berichten.
4. Betrieb absichern: tägliches Vollbackup + `verify-backup` im Doctor, Health-Probe
   entkoppeln (billiger `/live`-Endpoint), Shutdown-Timeout dokumentieren.
5. Ungefilterten Pfad messbar machen: `auto-scope` um Plattform-/Mehrprodukt-Fälle
   erweitern oder im Tool-Text unmissverständlich führen; Vorher/Nachher auf IBM 162
   unscoped.

**Akzeptanz:** IBM unscoped ≥ 0,90 Recall / ≥ 0,75 MRR; MCP-Antwort ≤ 50 % der heutigen
Zeichen bei gleicher Trefferzahl; `answerability_status` in jedem Suchresponse;
`verify-backup` grün auf einem aktuellen Bundle; Health p95 < 500 ms unter 8-Client-Last.

Details, Abhängigkeiten und Alternativen: [07_implementation_roadmap.md](07_implementation_roadmap.md).

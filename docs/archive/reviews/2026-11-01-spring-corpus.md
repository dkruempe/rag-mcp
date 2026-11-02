---
status: archived
updated: 2026-11-01
supersedes: []
---

# Review: Spring-MRR-Einbruch und Korpuswachstum (2026-11-01)

**Bezug:** [SEARCH.md](../../SEARCH.md) · [PLAN-SEARCH-QUALITY-2026-11-01.md](../../plans/2026-11-01-search-quality.md)
**Frage:** Warum steht Spring im aktuellen Lauf bei MRR 0,795, in der Doku aber bei 0,902?
**Antwort:** Der Korpus ist gewachsen (178 → 207 Dokumente). Der Code ist auf demselben
Index nachweislich neutral. Ein Teil des Abfalls ist Gold-Abdeckung, ein Teil ein echter
Navigationsseiten-Fehler.

## 1. Zahlen

| Stand | Dokumente | Chunks | Spring Recall/MRR | IBM Recall/MRR |
|---|---|---|---|---|
| `docs/SEARCH.md`, 2026-10-29 | 178 | 35 371 | 1,000 / **0,902** | 0,988 / 0,858 |
| Dev-Index, 2026-11-01 | **207** | **35 836** | 1,000 / **0,795** | 0,981 / 0,865 |
| A/B alter vs. neuer Code, gleicher Index | 207 | 35 836 | 0,795 = 0,795 | 0,981/0,865 = identisch |

`doctor` (2026-11-01): `Status: READY`, `documents: 207`, `chunks: 35 836`,
`embedding_coverage_ratio: 1.0`, `orphaned_embeddings: 0`.

## 2. Was sind die 29 neuen Dokumente?

Quellen laut Derby (`SA.SOURCE`, `SA.DOCUMENT`):

| Quelle | Dokumente | Chunks | Produkt |
|---|---:|---:|---|
| `spring-boot-docs` | 89 | 833 | `spring-boot` (Reference, `main`) |
| `spring-batch-docs` | 63 | 437 | `spring-batch` |
| **`spring-boot-howto`** | **28** | **220** | `spring-boot` (How-to, Tag `v4.0.9`) |
| **`spring-boot-appendix`** | **1** | **202** | `spring-boot` (App-Properties-HTML) |
| IBM (db2/cics/zos/cobol) | 24 | 33 084 | IBM |

Die 29 Dokumente sind genau die Differenz zur alten 178er-Baseline. Sie sind keine
Duplikate im Hash-Sinn (`content_hash` distinct), aber sie sind **parallele Quellen
desselben Handbuchs**: Reference (`main`), How-to (`v4.0.9`), App-Properties-Appendix.
Doppelte Titel gibt es u. a. für `Testing`, `Security`, `Messaging`, `Logging`,
`Configuring a Step`, `AOT Cache`.

## 3. Die 11 nicht-Erstplatzierten im Spring-Set

| Frage | Rang | Gold | Top-1 | Einordnung |
|---|---:|---|---|---|
| `lazy-init` | 3 | `features/spring-application.adoc` | Database Initialization (How-to) | falsche How-to-Seite |
| `actuator-exposure` | 3 | `actuator/endpoints.adoc` | Endpoints (Reference) | gleiche Seite, falscher Abschnitt |
| `profile-specific-files` | 3 | `features/external-config.adoc` | Profiles (Reference) | Nachbarseite, plausibel |
| `logging-to-file` | 2 | `features/logging.adoc` | Logging (Reference) | gleiche Seite, falscher Abschnitt |
| `custom-banner` | 2 | `features/spring-application.adoc` | **How-to Guides (Navigationsseite)** | **echter Fehler** |
| `application-arguments` | 5 | `features/spring-application.adoc` | Testing Spring Boot Applications | falsche Reference-Seite |
| `spring-nl-server-port` | 2 | `features/external-config.adoc` | Spring Boot Application (How-to) | How-to-Antwort, Gold reference-only |
| `de-placeholders` | 2 | `features/external-config.adoc` | Common Application Properties (Appendix) | Appendix statt Erklärung |
| `de-websockets` | 3 | `messaging/websockets.adoc` | Testing Spring Boot Applications | falsche Reference-Seite |
| `de-ssl-keystore` | 2 | `features/ssl.adoc` | Embedded Web Servers (How-to) | How-to-Antwort, Gold reference-only |
| `de-devtools-restart` | 5 | `using/devtools.adoc` | Spring Boot Application (How-to) | How-to-Antwort, Gold reference-only |

## 4. Befund

1. **Navigationsseiten sind ein echter Fehler.** `How-to Guides` (Dokument 428,
   `how-to/pages/index.adoc`) ist ein 5-Zeilen-Intro mit dem Satz „how do I do that…“.
   Es rankt für `custom-banner` auf **Rang 1** und verdrängt die Antwort. Das ist kein
   Gold-Problem: Eine Intro-/Indexseite beantwortet keine Sachfrage. Der IBM-Boilerplate-
   Filter greift für Spring nicht.
2. **How-to- und Appendix-Seiten sind teils legitime Antworten.** `spring-nl-server-port`
   und `de-ssl-keystore` werden von How-to-Seiten beantwortet. Das Gold akzeptiert nur
   Reference-Pfade. Das ist derselbe Fall wie COBOL Language Reference vs. Programming
   Guide und wurde dort über Gold-Hygiene gelöst.
3. **Appendix und falsche Reference-Seiten sind echte Ranking-Treffer.** `de-placeholders`
   gegen den 202-Chunk-App-Properties-Appendix und `de-websockets` gegen
   `Testing Spring Boot Applications` sind inhaltlich falsch. Hier hilft nur Ranking
   (Appendix dämpfen, Abschnittsvektor) oder ein engerer Gold-Begriff.
4. **Der Code ist neutral.** Ein A/B mit dem Jar vor und nach dem Review auf demselben
   Index liefert für alle fünf Sets exakt dieselben Recall/MRR-Werte. Die Differenz zur
   Doku ist Korpuswachstum, kein Regress.

## 5. Empfehlungen

| Priorität | Maßnahme | Wirkung | Aufwand |
|---|---|---|---|
| 1 | Navigations-/Indexseiten aus dem Suchindex nehmen (Chunker/Boilerplate, generisch für Spring) | `custom-banner` und ähnliche „How do I…“-Queries | 1–2 T + Rescan |
| 2 | Spring-Gold um autoritative How-to-Abschnitte erweitern (nur wo die How-to-Seite die Frage wirklich beantwortet) | 3 der 11 Misses | 0,5 T |
| 3 | Appendix (App-Properties) dämpfen oder als Nachschlagewerk behandeln | `de-placeholders` | 1 T + Messung |
| 4 | Source-/URI-Autorität (Reference vs. How-to) als Produktentscheidung | alle How-to-Konkurrenzfälle | 2–3 T + Messung |
| 5 | Baseline in `docs/SEARCH.md` aktuell halten | keine Verwirrung mehr | erledigt |

**Nicht empfohlen:** pauschal Reference über How-to stellen. Für Task-Fragen („Wie ändere
ich den Port?“) ist die How-to-Seite die bessere Antwort; eine globale Quellen-Priorität
würde diese Fälle verschlechtern.

## 6. Answer-Support-Rate bestätigt den Befund

`pi-report` über 99 LLM-gelabelte Zeilen (`data/eval/pi-sample-labeled.csv`,
`supported` = eine der Top-5-Passagen stützt die Antwort):

| Produkt | supported | labeled | Rate |
|---|---:|---:|---:|
| COBOL | 14 | 14 | **1,000** |
| CICS | 20 | 23 | 0,870 |
| Db2 LUW | 22 | 26 | 0,846 |
| z/OS | 13 | 16 | 0,813 |
| Spring Batch | 4 | 5 | 0,800 |
| **Spring Boot** | **5** | **15** | **0,333** |

Gesamt 78/99 = 0,788. Die Spring-Boot-Zeilen sind also nicht nur im MRR schwächer,
sondern auch inhaltlich: Nur jede dritte Spring-Boot-Antwort wird von den Top-5
gestützt. Das ist der stärkste Beleg dafür, den Spring-Korpus (Reference vs. How-to
vs. Appendix) vor weiteren Ranking-Experimenten zu bereinigen.

Caveat: Die Labels sind ein LLM-First-Pass (`pi-labels-llm.csv`, Kappa 0,788 gegen
einen zweiten Annotator), keine menschlich adjudizierte Ground Truth.

**Nach dem Cleanup** (gleiche 99 IDs, Hybrid, aktueller Korpus) gibt es zwei
Label-Stände:

| Stand | supported | Rate | Spring Boot |
|---|---:|---:|---:|
| LLM-Pass `pi-labels-llm-post.csv` | 79/99 | 0,798 | 7/9 = 0,778 |
| Menschlicher Einzel-Annotator A | **64/99** | **0,646** | **5/9 = 0,556** |
| Blinde Persona-B (Modell, unabhängig) | **60/99** | **0,606** | — |

A vs. B: beobachtete Übereinstimmung 0,919, **Cohen's kappa 0,828** (8
Widersprüche). Damit ist die Definition stabil genug für eine Arbeitsrate;
B ist aber ein Modell mit Persona, kein Mensch.

**Final adjudiziert:** 59/99 = **0,596**. Entscheidungen der acht
Widersprüche: `117570`, `22767`, `23967`, `34905`, `51460`, `87739` → 0
(Heading-only bzw. Nutzung statt Mechanismus); `26630` → 0 (kein
Exception-Abschnitt); `62243` → 1 (Heading definiert VSAM, Snippet nennt
Verwendung). Nach Produkt: Spring Boot 5/9 = 0,556, COBOL 0,667, Db2 LUW
0,667, CICS 0,565, z/OS 0,444, Spring Batch 0,800.

Der menschliche Stand ist strenger: 35 Zeilen sind `0`, u. a. falsches
Produkt/Abschnitt, nur-Topic, Pointer-only und fehlende Kernaussage. Gegen den
LLM-Pass beträgt die beobachtete Übereinstimmung 0,808, **Cohen's kappa 0,535**
(< 0,7). Der LLM-Pass überschätzt die Support-Rate damit um ~15 Prozentpunkte.
Die Selbstkonsistenz A=B (kappa 1,0) ist **kein** Inter-Annotator-Nachweis; eine
unabhängige zweite Person fehlt noch. Die 0,646 sind daher eine
Einzel-Annotator-Rate, keine validierte Ground Truth.

## 7. Umsetzung 2026-11-01

| Maßnahme | Ergebnis |
|---|---|
| `navigation-penalty=0.5` (Antora-Indexseiten) | Spring MRR 0,795 → **0,810** |
| `appendix-penalty=0.5` (App-Properties) | Spring MRR 0,795 → **0,820** |
| beide Penalties | Spring MRR **0,835** |
| Gold-Hygiene `profile-specific-files` → `features/profiles.adoc` / „Profile-specific Configuration Files“ | Spring MRR **0,856** |
| How-to-Quelle `v4.0.9` → `main` | 28 Docs / 221 Chunks neu, 2 Docs gelöscht; Korpus **205 Docs / 35 837 Chunks**; MRR unverändert 0,856 |

Beide Penalties sind jetzt Default `0.5`; `0` schaltet sie ab. IBM, Spring Batch und
Chunking bleiben unverändert (0,981/0,865, 1,000/0,964, 1,000/0,899).

**Rest-Misses (8):** `lazy-init` (How-to Database Initialization), `actuator-exposure`
(Rang 2 im richtigen Dokument), `logging-to-file` (Rang 2 im richtigen Dokument),
`application-arguments`, `spring-nl-server-port`, `de-websockets`, `de-ssl-keystore`,
`de-devtools-restart`. Das sind überwiegend Abschnitts-/How-to-Konkurrenz, keine
fehlenden Dokumente.

**Noch offen:** Die 99 neuen Labels sind ein LLM-Pass. Für eine belastbare Rate
fehlt die menschliche Adjudikation (zwei Annotatoren, Kappa ≥ 0,7); MRR und
Support sind nicht dasselbe.

**Deployment-Hinweis:** Die Versionsangleichung ist **DB-Zustand**, nicht Code.
In der Ziel-Instanz die Quelle `spring-boot-howto` im Admin-Editor von
`ref=v4.0.9` auf `ref=main` stellen (oder dieselbe Änderung in
`SA.SOURCE.CONFIG_JSON` vornehmen) und danach
`--kb.mode=batch --kb.source=spring-boot-howto --kb.full-rescan=true` plus
`--kb.mode=rebuild-index` laufen lassen. Ohne diesen Schritt bleibt dort die
How-to-Quelle auf `v4.0.9`; die Penalties und die Gold-Hygiene wirken trotzdem.

## 8. Reproduktion

```bash
KB_HOME=./data java -jar target/kb.jar --kb.mode=doctor
KB_HOME=./data java -jar target/kb.jar --kb.mode=eval \
  --kb.eval.file=src/main/resources/eval/questions.yaml \
  --kb.eval.mode=hybrid --kb.eval.top-k=10
```

Die Derby-Abfragen aus diesem Review (Quellen, Dokumente, Chunks) sind read-only und
liegen nicht im Repo; die Zahlen stehen oben.

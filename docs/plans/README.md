---
status: active
updated: 2026-12-18
supersedes: []
---

# Laufende Pläne

Hier steht nur Arbeit, die **offen** ist. Ist ein Plan erledigt, werden offene Reste
in den Backlog unten übernommen und die Datei nach
[../archive/plans/](../archive/plans/) verschoben (Status `archived`).

Naming: `YYYY-MM-DD-slug.md`. Ausnahme: `OPTIMIZATION-LOOP.md` ist ein Dauerläufer
ohne Enddatum.

Dated artifacts are kept in German as the original engineering log; they are not translated.

## Aktiv

| Datei | Ziel | Status | Exit-Kriterium |
|---|---|---|---|
| [2026-12-09-react-ui-migration.md](2026-12-09-react-ui-migration.md) | Vollständige React-Ablösung der HTML-Oberfläche | teilweise umgesetzt | alle UI-Routen React, Legacy-Renderer entfernt, Eval-Set-Editor |
| [2026-12-10-product-ranking-profiles.md](2026-12-10-product-ranking-profiles.md) | Ranking pro Produkt in der GUI bearbeiten (AND/OR, Fusion, Phasen-Schalter) | Welle 1–5 umgesetzt | DB-Profile, Hot-Reload, GUI, Eval-Messung, keine Default-Änderung |
| [2026-12-12-ranking-optimizer-assistant.md](2026-12-12-ranking-optimizer-assistant.md) | Lokaler Ranking-Optimierer mit Policy, Statistik-Graphen und manueller Freigabe | Welle 1–5 plus Nachtrag 2026-12-13 umgesetzt (Coverage/Preflight, Baseline-Gates, minScoreGain, Tune+Holdout-Feasibility, mobile Tabellen, E2E); Live-Messung/Baselines offen | Policy + Per-Request-Override, Läufe/Kandidaten, Charts, Apply nur nach Bestätigung |

| [OPTIMIZATION-LOOP.md](OPTIMIZATION-LOOP.md) | Suche messbar verbessern, ohne Default-Regression | Dauerläufer | kein Exit; Nordstern-Metriken in der Datei |
| [2026-10-28-search-hardening.md](2026-10-28-search-hardening.md) | Suche/MCP nach externer Bewertung härten | offen | Befunde abgearbeitet oder verworfen |
| [2026-10-29-mcp-trust.md](2026-10-29-mcp-trust.md) | MCP-Vertrauen und Quellen-Scoping (Runde 3) | offen | Pakete A/B umgesetzt oder verworfen |
| [2026-10-30-answerability.md](2026-10-30-answerability.md) | Answerability als Kostenentscheidung | teilweise entschieden | siehe [../decisions/2026-10-31-answerability.md](../decisions/2026-10-31-answerability.md) |
| [2026-10-31-german.md](2026-10-31-german.md) | Deutsches Retrieval verbessern | offen | MRR auf freien deutschen Fragen steigt ohne Latenzverlust |
| [2026-10-31-german-execution.md](2026-10-31-german-execution.md) | Umsetzung des Deutsch-Plans mit Latenz-Gates | offen | Phasen mit Gate erledigt |
| [2026-10-31-mcp-hardening.md](2026-10-31-mcp-hardening.md) | MCP nach Black-Box-Audit härten | offen | reproduzierte Befunde geschlossen |
| [2026-11-01-doc-authority.md](2026-11-01-doc-authority.md) | Dokument-Autorität (W7) | Flag umgesetzt, Default aus | Entscheidung Flag an/aus, mit Messung |
| [2026-11-01-search-quality.md](2026-11-01-search-quality.md) | Suchqualität nach Google-Review, acht Pakete | Umsetzung läuft | alle Pakete gemessen, angenommen oder verworfen |
| [2026-11-02-potenzialanalyse.md](2026-11-02-potenzialanalyse.md) | Potenziale nach Effekt priorisieren | vorgeschlagen | Top-Potenziale entschieden und in Pläne/Backlog überführt |
| [2026-11-03-search-performance-lowend.md](2026-11-03-search-performance-lowend.md) | Suchlatenz und Footprint auf schwachen Hosts senken | umgesetzt, Live-Rebuild offen | P1–P4 integriert, Eval rangneutral, fp16 Default |
| [2026-11-04-deep-mode-and-query-coalescing.md](2026-11-04-deep-mode-and-query-coalescing.md) | Dokumentierten `deep`-Modus liefern, Kaltpfad koaleszieren | umgesetzt | `deep` = Hybrid + Kaskade, `passage_reranked`; Koaleszenz getestet |
| [2026-11-05-answerability-strict.md](2026-11-05-answerability-strict.md) | Falsche `answerable=true`-Urteile per Exact-Entity-Gate senken | umgesetzt, Holdout/Shadow offen | FPR ≤ 5 % bei TPR ≥ 90 % auf Regressionsset; vier Sonden revalidiert |
| [2026-11-05-answerability-gate.md](2026-11-05-answerability-gate.md) | Falsche `answerable=true`-Urteile senken | vorgeschlagen | FPR ≤ 10 % bei TPR ≥ 90 % auf frischem Holdout |
| [2026-11-03-cobol-syntax-vector.md](2026-11-03-cobol-syntax-vector.md) | Vektordiagramme als SVG korrekt anzeigen (300-DPI-Fallback) | vorgeschlagen | SVG, alle Diagramme, Fixture-/SSIM-/IBM-Audit-Tests umgesetzt |
| [2026-11-05-pdf-table-quality.md](2026-11-05-pdf-table-quality.md) | PDF-Tabellen als echte HTML-Tabellen mit korrekten Spalten | umgesetzt, Dev-Re-Ingest fertig, Deployment offen | HTML-Quote ≥ 90 %, 2-col-Verpasste ≤ 150, Gitter-Fehlpositive 0 |
| [2026-11-06-evidence-provenance-and-table-verification.md](2026-11-06-evidence-provenance-and-table-verification.md) | Build-/Korpus-Provenienz, ehrliche Zitate, Tabellen messbar machen | P0/P1/P2/P4 umgesetzt, P3-Baseline gemessen, P5-Automatisierung offen | Build+Fingerprint belegbar, Zitat-Overlap sichtbar, Tabellen-Labels 40/40, Table-Evidence 2/7 |
| [2026-11-07-open-points-retrieval-layout-answerability.md](2026-11-07-open-points-retrieval-layout-answerability.md) | Tabellen-Retrieval, DISP-Lesereihenfolge und Answerability getrennt schließen | umgesetzt, Merge `55b2d58`, Live-Deployment blockiert (sudo) | blind DocTerm@10 31/36 (Holdout 12/12, **nicht tabellengebunden**, abgelöst durch 2026-11-08), DISP-Seite 271 getrennt, Paraphrase-TPR 91,7 %/FPR 1 %, Doku belegt |
| [2026-11-08-kb-health-stats-cache.md](2026-11-08-kb-health-stats-cache.md) | `kb_stats`/`kb_health` einmal berechnen und gecacht ausliefern | umgesetzt | erster Zugriff berechnet, Folgetreffer Cache; Index-Invalidierung + TTL; kein MCP-Refresh |
| [2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md) | Tabellen-Retrieval über eine korrekte Metrik und einen eigenen Retriever statt Boost reparieren | umgesetzt, W1/W2 | blind 34/36, natural 30/36, fresh12 12/12, headed 35/36; Regression-Gates grün; Boost bleibt 0.0 |
| [2026-12-01-github-publication.waves.md](2026-12-01-github-publication.waves.md) | Öffentliche GitHub-Bereitstellung: Apache-2.0, GitHub-CI, Sanitizing, englische lebende Doku | offen | alle elf Wellen grün, `docs check OK`, Anker-Resolver ohne neue tote Anker, Sprach-Check `0 findings`, `mvn test` grün |
| [2026-12-04-major-upgrades.md](2026-12-04-major-upgrades.md) | Major-Dependency-Upgrades kontrolliert einführen (kein Ignore), erster Zug: Spring Boot 4 | umgesetzt (Release v0.1.0, Eval-Delta 0) | Boot 4.x auf `main`: CI grün, Eval-Gate ohne Regress, Docker-Smoke, Release; Checkliste wiederverwendbar |
| [2026-12-05-static-analysis.md](2026-12-05-static-analysis.md) | Coding-Standards mit PMD prüfbar machen und als `verify`-Gate verankern | umgesetzt | `mvn verify` grün inkl. PMD, CI grün, Suppressionen begründet, Doku aktualisiert |
| [2026-12-13-mcp-eval-questions.md](2026-12-13-mcp-eval-questions.md) | MCP-Agent kann Eval-Fragen ergänzen; jedes Produkt optimierbar (≥10 Tune/≥10 Validate) | Welle 1–3 umgesetzt (MCP-Tools + Flags/Token, 12 Coverage-Sets, serialisierter Append, `.yml`-Parität); `mvn verify` exit 0 / 1897 Tests / 0 Failures / 12 skipped; `check-test-count` 1897; `mcp-contract` 6 Tools; Live-Audit 240/240 Ziele aufgelöst; Review LGTM (Runde 4); offen: Live-Messung/Baselines, 2 Low (Fehlertext „.yaml“ in 7 Strings, gebündelter `.yml`-Zweig ohne Fixture-Test) | MCP-Tools + Abdeckung + Coverage-Test |

## Backlog aus archivierten Plänen

| Punkt | Herkunft | Zustand |
|---|---|---|
| Usability P4-Rest: Modell-Manager, Leitplanken | [../archive/plans/2026-10-25-usability-roadmap.md](../archive/plans/2026-10-25-usability-roadmap.md) | offen, kein Plan |
| Strict-Gate-Fenster für Produktnamen + WP1-Folgeexperimente | [../archive/plans/2026-12-18-retrieval-quality-wp1.md](../archive/plans/2026-12-18-retrieval-quality-wp1.md) | offen: Proper-Entity-Fenster für Produktnamen im expliziten Scope auf Dev-Sets messen; danach E3 deutsche Glossar-Abdeckung/E4 Produkt-Evidenz nur mit frischem unabhängigem Holdout |
| Usability P5: Packaging via `jpackage` | ebenda | offen, kein Plan |
| Gitea-Registry-Push verifizieren | [../archive/plans/2026-10-25-platform.md](../archive/plans/2026-10-25-platform.md) | Workflow existiert, Push ungetestet |
| Admin-UI optional: OIDC/Reverse-Proxy, Management-Sidecar, Login-Rate-Limit, Filter in der Job-Historie | [../archive/plans/2026-10-26-admin-ui.md](../archive/plans/2026-10-26-admin-ui.md) | offen, optional |
| 82 verpasste Zweispalten-Tabellenläufe (Tabellenerkennung, nicht DISP) | [2026-11-07-open-points-retrieval-layout-answerability.md](2026-11-07-open-points-retrieval-layout-answerability.md) | offen, Parser-Backlog |
| `ADMIN_CMD`-Tabelle bleibt `PROSE` (Frage `table-retrieval-08`) | [2026-11-08-table-retrieval-root-cause.md](2026-11-08-table-retrieval-root-cause.md) | offen, Full-Rescan nötig |

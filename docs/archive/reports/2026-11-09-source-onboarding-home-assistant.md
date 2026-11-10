---
status: archived
updated: 2026-11-09
supersedes: []
---

# Quellen-Onboarding und Home Assistant — Bericht

## Ergebnis

- **PUBLIC_WEB** ist umgesetzt: Sitemap-basierte Discovery, Origin-/Scheme-Allowlist,
  same-origin Redirects, Body-Caps sowie Löschschutz bei Truncation und leerer Auswahl.
- **Mehrfach-Globs** pro Quelle werden von Git- und Verzeichnis-Connector ausgewertet;
  die Singular-Felder bleiben rückwärtskompatibel.
- **Markdown** ist gehärtet: Front-Matter und Liquid-Template-Reste erzeugen kein
  Template-Rauschen mehr im Index.
- **Home Assistant** ist als Quelle `home-assistant-docs` mit Beispielkonfiguration,
  Produkt-Scope und provisorischem Eval-Set dokumentiert. Die HA-Allowlist ist nach dem
  Gate aktiviert.

## Nachweise

- `mvn -B -ntp test` -> exit 0, `Tests run: 1565, Failures: 0, Errors: 0, Skipped: 11`,
  BUILD SUCCESS.
- `scripts/check-docs.sh` -> exit 0, `docs check OK`.
- HA-Smoke gegen das echte Repository: Shallow Clone von
  `home-assistant/home-assistant.io` (Branch `current`) am 2026-11-09,
  `preflight --kb.source=home-assistant-docs` ->
  `candidates=1 inspected=1 ok=1 errors=0 chunks=71 sections=60 tokens=13927`.
- `git ls-tree -r --name-only HEAD -- source` validierte 14/14 `external_id`s des
  Eval-Sets.

## Review

- Reviewer: PASS, nur Low-Befunde.
- Security: PASS, keine verbleibenden High-/Medium-Befunde in den geänderten Dateien.
- Vorbestehende Confluence-Befunde sind als Backlog erfasst.

## Offene Punkte

- `(kind, name)`-Identität vs. `findByName`: Namens-Lookup ignoriert `kind`.
- Confluence-Connector: same-origin Redirects, Body-Cap, Retry-Clamp (vorbestehend,
  Security).
- Dashboard/MCP: `baseUri` mit Token redigieren (vorbestehend, Security).
- Markdown: CRLF-Frontmatter, Listeneinrückung, Inline-Endtags.
- PUBLIC_WEB: `docs/**` matcht die `docs/`-Indexseite nicht.
- HA-Voll-Ingest und Eval-Baseline stehen noch aus.

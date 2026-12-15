# 07 — Metrikvergleich vorher/nachher

**Korpus unverändert:** 6.243 Dokumente / 97.313 Chunks, Fingerprint
`97313:6243:24178:a20a203e…ff464a`. Zahlen über verschiedene Korpora sind nicht
vergleichbar.

## Vertrag und Kosten

| Metrik | Vorher | Nachher | Delta |
|---|---:|---:|---:|
| `tools/list` | 13.145 Zeichen | 5.917 | −55 % |
| `kb_search top_k=8` | 13.091 Zeichen | 6.444 | −51 % |
| Fehlerhülle | `{code}` oder `{error}` | einheitlich `error`+`code`+`message`+`details` | konsistent |
| `answerability_status` | fehlte | in jedem Search-Response | additiv |
| Sektionen | falsches `0..n-1` | echte `available_section_ordinals` | korrekt |

## Retrieval

| Set | Vorher | Nachher | Bewertung |
|---|---|---|---|
| IBM 162 scoped | 0,969 / 0,852 | 0,969 / 0,852 | unverändert (Bestandsschutz) |
| IBM 162 unscoped | 0,728 / 0,546 | 0,747 / 0,565 | +0,019 / +0,019 |
| IBM unscoped, Heading-Rerank broad | – | 0,858 / 0,713 | +0,130 / +0,167, aber Mixed −0,071 MRR |
| Mixed 20 unscoped | 0,900 / 0,800 | 0,900 / 0,800 | unverändert (Default) |
| de-freeform | 0,971 / 0,707 | nicht erneut gemessen | Testabdeckung für Alias |

**Ziel 0,90/0,75 unscoped:** nicht erreicht. Die gemessene Ursache ist die
Produktneutralität von 111/162 Fragen; der Kandidatenkopf ist kein verlässliches
Produktsignal. Die einzige Variante, die IBM deutlich hebt, kostet Mixed-MRR.
Beide Hebel sind implementiert, messbar und standardmäßig aus.

## Answerability

| Metrik | Vorher | Nachher |
|---|---:|---:|
| Probes | 300 (23 veraltet) | 303, 0 Anchor-Treffer |
| FPR (strict) | 4,67 % (ungültig) | **2,31 %** (CI 1,12–4,69 %) |
| TPR (strict) | 93,63 % | **93,63 %** (CI 88,67–96,5 %) |
| Support@1 / @5 | nicht berichtet | 0,926 / 0,936 |
| Stratifizierung | keine | `byKind`, `byLang`, `byProduct` |

## Betrieb

| Metrik | Vorher | Nachher |
|---|---:|---:|
| `/actuator/health` unter Last | 2,9–4,9 s | nicht mehr als Container-Probe; `/live` p95 15,2 ms |
| Doctor-Textlint | 163 s (Default) | standardmäßig aus |
| Backup | kein verifiziertes Vollbackup | 2,1 GB, Verify OK, Restore READY |
| Überlast | unbegrenzt | 429 + `Retry-After` bei 8+32 |
| Graceful Shutdown | mehrere Minuten möglich | 20 s Timeout, SIGTERM < 1 s im Test |

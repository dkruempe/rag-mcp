---
status: proposed
updated: 2026-11-03
supersedes: []
---

# Plan: Vektordiagramme aus PDFs als SVG anzeigen

**Stand:** 2026-11-03  
**Bezug:** [Potenzialanalyse](2026-11-02-potenzialanalyse.md) · [USAGE.md](../USAGE.md) · [ARCHITECTURE.md](../ARCHITECTURE.md)  
**Entscheidungen:** 300 DPI Raster-Fallback · Bild inline · **SVG primär** · **alle Vektordiagramme**, nicht nur COBOL-Syntax.

> **Status 2026-11-03:** Detektor + 300-DPI-Raster-Fallback umgesetzt und
> gemerged (`2e13fcd`). SVG-Produktion mit Batik läuft im Worktree
> `svg-diagram-production`.

## 1. Ziel

Das COMPUTE-Syntaxdiagramm (Enterprise COBOL Language Reference, Seite 359) und
vergleichbare Vektordiagramme sollen im Reader **originalgetreu** erscheinen:
Rahmen, Linien, Pfeile, Text und relative Positionen. Kein Fließtext, keine
interpretierte Näherung.

Primär wird **SVG** ausgeliefert; ein **300-DPI-PNG** dient als Fallback, wenn
SVG-Erzeugung oder Browser-Darstellung scheitert. Das Bild wird **inline** unter
dem zugehörigen Textblock angezeigt.

## 2. Befund

### 2.1 Heute

- `PdfLayoutExtractor` erkennt klein gesetzte Syntaxzeilen als
  `PdfBlockKind.SYNTAX`; `ChunkBodyRenderer` rendert daraus
  `<pre class="code-block syntax-block">`.
- Das ist ein **Textblock**. Vektorlinien, Rahmen und Pfeile fehlen.
- Der Seiten-Viewer zeigt die Originalseite korrekt, ist aber ein separater Pfad.
- `document_asset` enthält nur Raster-XObjects und AsciiDoc-Bilder.

### 2.2 Verifizierte Evidenz (Dokument 98, Seite 359)

```text
Chunk 756736, kind=PROSE, page 358-359
presentation: <pre class="code-block syntax-block">, KEIN <img>/<figure>
document_asset doc 98 / page 359: 0
document_asset doc 98 / pdf/*:   23  (nur Raster-XObjects)
```

`PDFGraphicsStreamEngine` findet **61 Vektorpfade** auf Seite 359:

- Rahmen (Detektor, verbindlich): `x≈82,5–559,5`, `y≈514,5–744,5` in
  PDF-User-Space (Ursprung unten links). Die frühere Angabe `y≈57,7–288,0`
  gehörte zum unteren CONTINUE-Abschnitt, nicht zu COMPUTE. Der Spike nennt für
  den vollen Rahmen `79,92–560,16 × 515,52–747,36`; die Detektor-BBox ist die
  Produktionsreferenz (Differenz < 3 pt).
- horizontale/vertikale Rahmenlinien, 3,8 pt
- Pfeilspitzen als ca. 15×15-pt-Pfade
- weitere Diagrammlinien, z. B. `x=314,1 y=436,1 w=170,2`

Die Tokenzeilen stehen in 8 pt (`COMPUTE`, `ROUNDED`, `EQUAL`, `SIZE ERROR`,
`ON`, `NOT`, `END-COMPUTE`); der Fließtext in 10 pt.

### 2.3 Ursache

1. PDFBox trennt Text und Vektorgrafik; `PdfBlock` hat keine BBox/Pfadinfo.
2. `ChunkBodyRenderer` kann aus Text keine Pfeile/Rahmen erzeugen.
3. `document_asset` wird für solche Pfade nicht befüllt.
4. Die `syntax-block`-Darstellung verhindert nur das Vermischen mit Prosa.

### 2.4 Spike-Ergebnis (2026-11-03)

| Fall | BBox | SVG (sanitized) | Pfade | `<text>` | SSIM vs. 300 DPI |
|---|---|---:|---:|---:|---:|
| COBOL p359 COMPUTE | 478,80×230,40 pt | 242.671 B | 363 | 0 | **0,99935** |
| Db2 p742 `fullselect` | 384,96×190,08 pt | 259.496 B | 395 | 0 | **0,99779** |
| COMPUTE full frame | 480,24×231,84 pt | 234.623 B | 353 | 0 | **0,99970** |

- deterministisch: zweimaliger Lauf ergab identische SHA-256,
- keine `<script>`, `<foreignObject>`, externen `href`, `on*`, `<style>`,
  eingebetteten Fonts oder `<image>`,
- DOCTYPE und Default-`font-family`/`font-size` am Root werden entfernt,
- eingecheckte Rasterbilder in einem Diagramm → 300-DPI-PNG-Fallback,
- XXE-Probe (`file:///etc/passwd`) leakte nichts.

## 3. Entscheidungen

| Frage | Entscheidung |
|---|---|
| Auflösung Raster-Fallback | **300 DPI** |
| Darstellung | **inline** unter dem Textblock |
| Primärformat | **SVG** (Vektor, skalierbar) |
| Raster-Fallback | **PNG 300 DPI**, wenn SVG fehlschlägt oder zu groß ist |
| Umfang | **alle Vektordiagramme**, nicht nur `SYNTAX` |
| SVG-Einbettung | `<img src="/document/{id}/asset?path=...svg">`, **kein** Inline-`<svg>` im DOM |
| Textblock | bleibt als Fallback/Screenreader-Text erhalten |

## 4. Architektur

```
PdfLayoutExtractor / PdfGraphicsStreamEngine
  ├─ Textzeilen + Text-BBox
  └─ Vektorpfade + Pfad-BBox
        ↓
VectorDiagramDetector
  (Cluster: Pfade + Text, Filter für Tabellen/Seitenrahmen)
        ↓
VectorDiagram (page, bbox, paths, textLines, ordinal)
        ↓
SvgDiagramExporter (primär)          RasterDiagramRenderer (Fallback)
  Batik SVGGraphics2D oder eigener      PDFRenderer 300 DPI + Crop
  PDF→SVG-Serializer
        ↓                                   ↓
BlobStore + document_asset: pdf/diagram/page-<n>/<ordinal>.svg  (oder .png)
        ↓
chunk.presentation: <picture>...<img class="diagram-figure">
        ↓
Reader / Suche
```

### 4.1 Erkennung „alle Vektordiagramme“

Nicht jede Linie ist ein Diagramm. Kriterien:

- mindestens **3 Vektorpfade** und **2 Textzeilen** im Cluster,
- BBox mindestens **80×40 pt**, höchstens 90 % der Seitenfläche,
- Cluster über Y-Abstand und Überlappung; mehrere Diagramme pro Seite,
- Ausschluss:
  - Seitenrahmen/Kopf-/Fußlinien (volle Seitenbreite, nahe Seitenrand),
  - Tabellengitter (viele achsenparallele Rechtecke in regelmäßigem Raster),
  - einzelne Trennlinien und Icons,
- optionaler Produkt-/Dokumentfilter, damit nicht jedes Spring-Diagramm
  unnötig gerendert wird,
- Sanity-Check: mindestens ein Pfad mit nicht-gerader Geometrie (Kurve,
  Pfeil, Polylinie) oder ≥ 5 Pfade; sonst kein Diagramm.

Die Erkennung läuft **beim Ingest** und ist rein additiv; Retrieval-Text bleibt
unverändert.

### 4.2 SVG-Erzeugung

Zwei Kandidaten, per Spike zu entscheiden:

1. **Batik `SVGGraphics2D`** als `Graphics2D`-Ziel für
   `PDFRenderer.renderPageToGraphics(page, graphics)`. Vorteil: PDFBox zeichnet
   Pfade/Text, Batik serialisiert SVG. Nachteil: neue Dependency
   (`org.apache.xmlgraphics:batik-svggen`/`batik-dom`), Glyphen können als
   Pfade oder Text erscheinen, Clipping/Transparenz muss geprüft werden.
2. **Eigener PDF→SVG-Serializer** auf Basis von `PDFGraphicsStreamEngine`.
   Vorteil: keine neue Dependency, volle Kontrolle. Nachteil: Fonts,
   Transformationen, Clipping, Dash/Miter, Textpositionierung — deutlich mehr
   Aufwand und Risiko.

**Entscheidung nach Spike (2026-11-03): Batik.** Seite 359 (COMPUTE) und ein
Db2-`fullselect`-Diagramm lieferten mit Batik `SVGGraphics2D` + PDFBox
`PDFRenderer.renderPageToGraphics` **SSIM 0,99935 bzw. 0,99779** gegen den
300-DPI-PDF-Crop. Rahmen, Linien, Pfeile, Kurven und Text bleiben erhalten.
Text erscheint als gefüllte Glyph-`<path>`-Elemente (keine `<text>`, keine
Font-Einbettung); der Textblock bleibt der barrierefreie/suchbare Fallback.

Wichtig: Ein `clip` vor `renderPageToGraphics` ist nicht zuverlässig
(PDFBOX-4583). Stattdessen werden `fill`/`draw`/`drawImage` in einem
`SVGGraphics2D`-Wrapper auf die Diagramm-BBox gepruned. Rohzeichnung der ganzen
Seite war 1,14–1,26 MB; nach Pruning 237–268 KB bei identischer SSIM.

Produktions-Dependency: `org.apache.xmlgraphics:batik-svggen:1.19`
(Apache-2.0) plus Transitives, ca. 1,42 MiB entpackt. `batik-transcoder` und
`batik-codec` werden nur für Tests/Spike gebraucht, nicht für die Produktion.
Ein eigener `PDFGraphicsStreamEngine`-Serializer wird **nicht** gebaut: er
müsste PageDrawer-CTM, Clipping, Stroke/Dash, Alpha, Glyph-Outlines und Bilder
duplizieren (5–10 Tage) ohne messbaren Qualitätsgewinn.

SVG-Anforderungen:

- `viewBox` aus der Diagramm-BBox, keine absolute Seitenkoordinate,
- keine Skripte, keine externen URLs, keine Event-Handler,
- keine eingebetteten Schriften mit Lizenzrisiko; Text als Pfade oder mit
  sicheren Standardfonts,
- Größenlimit (z. B. 2 MB SVG), sonst Raster-Fallback,
- deterministische Ausgabe (keine Zeitstempel/IDs).

### 4.3 Raster-Fallback (300 DPI)

`PDFRenderer.renderImageWithDPI(page, 300, ImageType.RGB)`, Crop auf BBox,
PNG. Wird verwendet, wenn:

- SVG-Export fehlschlägt oder das SVG-Limit überschreitet,
- ein Browser/Client kein SVG im `<img>` darstellt,
- der Test eine zu große Abweichung zeigt.

Im HTML als `<picture>`:

```html
<figure class="diagram-figure">
  <picture>
    <source srcset="/document/98/asset?path=pdf/diagram/page-359/0.svg"
            type="image/svg+xml">
    <img src="/document/98/asset?path=pdf/diagram/page-359/0.png"
         alt="COMPUTE syntax diagram" loading="lazy" decoding="async">
  </picture>
</figure>
```

### 4.4 Speicherung

- `document_asset` wiederverwenden (kein Schema-Upgrade):
  `logical_path=pdf/diagram/page-<n>/<ordinal>.svg` bzw. `.png`.
- Dedupe über SHA-256; `BlobStore`.
- Caps: max. 12 Diagramme/Seite, max. 2 MB SVG, max. 4 MB PNG, max. 512 MB
  pro Dokument. Wird ein Cap erreicht, wird einmal pro Dokument gewarnt, nicht
  still verworfen. Grund: allein die COBOL Language Reference liefert 479
  Diagramme; 4/Seite und 50 MB würden einen großen Teil verschlucken.
- Alte Daten bleiben ohne Asset; Reader fällt auf den Textblock zurück.
- Full-Rescan nötig (`--kb.full-rescan=true`), kein `rebuild-index`.

### 4.5 Sicherheit

- SVG wird **nicht inline** in den DOM injiziert, sondern als `image/svg+xml`
  über `<img>` geladen; Skripte in SVG werden im Bildkontext nicht ausgeführt.
- Zusätzlich sanitizen: `<script>`, `<foreignObject>`, `onload`, externe
  `href`/`xlink:href` entfernen.
- Auslieferung nur über `document_asset`-Lookup; kein Dateipfad aus dem Request.
- `Content-Type: image/svg+xml` bzw. `image/png`, `X-Content-Type-Options:
  nosniff`, `Content-Security-Policy` unverändert.
- Kein Remote-Fetch beim Rendern.

## 5. Teststrategie

Ja, ein genauer Unit-Test ist Pflicht. Aber nicht nur ein Gesamtbild-Hash:
SVG-Erzeugung ist strukturell, Raster-Fallback ist pixelbasiert.

### 5.1 Synthetisches Fixture-PDF (deterministisch)

PDFBox erzeugt:

- Rahmen (4 Linien),
- zwei Pfeilspitzen (Dreiecke/Polylinien),
- Textzeilen `COMPUTE`, `ROUNDED`, `SIZE ERROR`, `END-COMPUTE` bei 8 pt,
- Fließtext bei 10 pt,
- eine zweite Seite mit zwei Diagrammen und einer Tabelle.

### 5.2 Unit-Tests

1. **Detector**
   - findet genau die erwarteten Diagramm-Cluster,
   - BBox enthält Rahmen + Tokenzeilen (±2 pt),
   - Tabelle und Seitenrahmen werden nicht als Diagramm erkannt,
   - zwei Diagramme auf einer Seite erhalten Ordinal 0/1.

2. **SVG-Exporter**
   - SVG ist wohlgeformt, `viewBox` stimmt,
   - enthält Pfade/Linien für Rahmen und Pfeile,
   - keine `<script>`, `on*`, externen URLs,
   - Größe unter Limit,
   - deterministisch (zweimal exportiert → gleiche Bytes).

3. **Raster-Fallback**
   - PNG-Größe = `bbox × 300 / 72`,
   - Rahmen/Pfeil-Pixel dunkel, Außenbereich weiß,
   - Nicht-weißer Anteil im erwarteten Band.

4. **Visueller Vergleich**
   - SVG mit Batik zu PNG rastern,
   - mit PDFRenderer-300-DPI-Crop vergleichen,
   - **SSIM ≥ 0,98** oder perzeptueller Hash; kein Byte-Hash.

5. **Ingest/Asset**
   - genau eine `document_asset`-Zeile pro Diagramm,
   - `chunk.presentation` enthält `<picture>`/`<img>`,
   - `chunk.text()` und `chunk_hash` unverändert,
   - Fallback bei fehlendem Asset.

6. **Web**
   - `GET /document/{id}` enthält `<figure class="diagram-figure">`,
   - Asset-Endpunkt liefert `image/svg+xml` bzw. `image/png`,
   - Pfad-Traversal wird abgelehnt,
   - `<img>`-Kontext, kein Inline-SVG.

### 5.3 Golden-Image-Test

- Synthetisches Fixture, Referenz-PNG unter
  `src/test/resources/fixtures/diagrams/`.
- Vergleich per SSIM ≥ 0,98 (Toleranz für Anti-Aliasing).
- Diff-Bild bei Fehlschlag unter `target/`.
- Keine plattformabhängigen IBM-Fonts im Golden-Test.

### 5.4 Echter-IBM-PDF-Audit (opt-in)

`CobolSyntaxDiagramAuditTest` mit `-Dkb.audit.pdf=true`:

- Dokument 98, Seite 359, Detektor-BBox `x≈82,5–559,5`, `y≈514,5–744,5`
  (PDF-User-Space) ±3 pt,
- ≥1 Diagramm-Cluster, ≥5 Tokenzeilen,
- SVG enthält Rahmen/Pfeil-Pfade,
- SVG→PNG vs. PDF-300-DPI-Crop: SSIM ≥ 0,98,
- Test skippt ohne `data/ibm`.

### 5.5 Regressionsgate

- `mvn -B -ntp test` grün.
- IBM-162 und Chunking-29 innerhalb 0,02 Recall/MRR.
- Kein Text-/Hash-Delta.
- Ingest-Overhead < 10 % (SVG-Export ist teurer als Raster; nur
  Diagramm-Cluster).
- Reader-p95 +≤ 50 ms; SVG/PNG lazy.

## 6. Umsetzungsschritte

| Schritt | Inhalt | Aufwand |
|---|---|---|
| 1 | Vektorpfad-Sammlung + Cluster-Detektor + Fixture | 2–3 T |
| 2 | SVG-Spike (Batik vs. eigener Serializer), Seite 359 + Spring-Diagramm | 1–2 T |
| 3 | SVG-Exporter produktiv + Sanitizing + Limits | 2–3 T |
| 4 | 300-DPI-Raster-Fallback + `<picture>` | 1 T |
| 5 | Ingest-/Asset-Verdrahtung + Reader/CSS | 1–2 T |
| 6 | Unit-/Golden-/E2E-/Audit-Tests | 2–3 T |
| 7 | Messung, Eval-Gate, Doku | 1 T |

Gesamt: **ca. 8–12 Personentage** (Batik-Entscheidung reduziert den
Serializer-Aufwand; SVG + alle Diagramme + Sicherheit bleiben).

## 7. Abnahmekriterien

- Seite 359 zeigt das COMPUTE-Diagramm inline mit Rahmen und Pfeilen.
- SVG ist wohlgeformt, skriptfrei, ohne externe Referenzen; Raster-Fallback
  funktioniert.
- Textblock bleibt als Fallback und für Screenreader.
- `chunk.text()`/`chunk_hash` unverändert; IBM-162/Chunking-29 im Gate.
- Fixture-, Golden- und IBM-Audit-Test grün.
- Kein Asset außerhalb von `document_asset`; kein Pfad-Traversal.
- Ingest-Overhead < 10 %; Reader-p95 +≤ 50 ms.

## 8. Risiken

| Risiko | Wirkung | Gegenmaßnahme |
|---|---|---|
| SVG-Export verliert Clipping/Fonts | falsche Grafik | Spike, SSIM-Vergleich, Raster-Fallback |
| SVG wird sehr groß | Ladezeit | Limit 2 MB, Pfadkomprimierung, Fallback |
| Batik-Dependency | Build/Lizenz | **entschieden:** `batik-svggen:1.19`, Apache-2.0, ~1,42 MiB; Test-Deps nur für SSIM |
| Alle Vektordiagramme → viele Assets | Speicher/Ingest | Caps, Cluster-Filter, Produkt-Allowlist |
| Tabelle wird als Diagramm erkannt | falsche Bilder | Tabellengitter-Filter + Fixture |
| SVG-Sicherheit | XSS | `<img>`-Kontext + Sanitizing + CSP |
| Alte Daten ohne Asset | kein Bild | Text-Fallback; Full-Rescan dokumentiert |

## 9. Offene Punkte

1. **Entschieden:** Batik `SVGGraphics2D` + BBox-Pruning + Sanitizer; kein
   eigener Serializer.
2. Sollen SVG und PNG **immer** gespeichert werden oder PNG nur bei Bedarf?
   (Vorschlag: SVG primär, PNG lazy/bei Fallback.)
3. Welche Diagrammtypen sollen ausgeschlossen werden (Screenshots, Logos,
   dekorative Rahmen)? (Vorschlag: nur Cluster mit Text + ≥3 Pfaden.)
4. Soll der Reader zusätzlich einen „Im PDF öffnen“-Link auf die Seite setzen?
   (Vorschlag: ja, als Zoom-Fallback.)

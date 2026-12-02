package io.github.dkruempe.kb.index;

import java.util.Set;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.VectorSimilarityFunction;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.embed.VectorCodec;

final class LuceneDocumentFactory {

    private LuceneDocumentFactory() {
    }

    static Document toDocument(IndexedChunk chunk) {
        return toDocument(chunk, false);
    }

    /**
     * @param halfPrecisionHeadingVector store the heading vector as float16
     *        (half the bytes) instead of float32. The reader detects the width
     *        from the stored length, so both encodings can coexist in one index.
     */
    static Document toDocument(IndexedChunk chunk, boolean halfPrecisionHeadingVector) {
        Document doc = new Document();
        doc.add(new StringField(LuceneFields.ID, Long.toString(chunk.chunkId()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.DOC_ID, Long.toString(chunk.docId()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.URI, safe(chunk.uri()), Field.Store.YES));
        String body = safe(chunk.body());
        doc.add(new TextField(LuceneFields.TITLE, safe(chunk.title()), Field.Store.YES));
        doc.add(new TextField(LuceneFields.HEADING_PATH, safe(chunk.headingPath()), Field.Store.YES));
        doc.add(new TextField(LuceneFields.BODY, body, Field.Store.YES));
        doc.add(new TextField(LuceneFields.BODY_STEMMED, body, Field.Store.NO));
        doc.add(new StringField(LuceneFields.PRODUCT, lower(chunk.product()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.PRODUCT_VERSION, safe(chunk.productVersion()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.SOURCE_KIND, safe(chunk.sourceKind()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.LICENSE_TAG, safe(chunk.licenseTag()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.LANG, lower(chunk.lang()), Field.Store.YES));
        doc.add(new StoredField(LuceneFields.ORDINAL, chunk.ordinal()));
        if (chunk.kind() != null) {
            // Lower-case so MCP/UI clients can compare "prose"/"code"/"table"/"list".
            doc.add(new StringField(LuceneFields.CHUNK_KIND, lower(chunk.kind().name()),
                    Field.Store.YES));
        }
        if (chunk.sectionOrdinal() != null) {
            // Absent field means "no section", which must stay distinguishable
            // from section ordinal 0.
            doc.add(new StoredField(LuceneFields.SECTION_ORDINAL, chunk.sectionOrdinal()));
        }
        doc.add(new StoredField(LuceneFields.LINE_START, chunk.lineStart()));
        doc.add(new StoredField(LuceneFields.LINE_END, chunk.lineEnd()));
        if (chunk.pageFrom() != null) {
            doc.add(new StoredField(LuceneFields.PAGE_FROM, chunk.pageFrom()));
        }
        if (chunk.pageTo() != null) {
            doc.add(new StoredField(LuceneFields.PAGE_TO, chunk.pageTo()));
        }
        if (chunk.sourceLineStart() != null) {
            doc.add(new StoredField(LuceneFields.SOURCE_LINE_START, chunk.sourceLineStart()));
        }
        if (chunk.sourceLineEnd() != null) {
            doc.add(new StoredField(LuceneFields.SOURCE_LINE_END, chunk.sourceLineEnd()));
        }

        // Newlines keep line-anchored catalog rows ("-917 BIND PACKAGE ...") at
        // the start of the body recognizable as rows, not as prose.
        Set<String> identifiers = IdentifierExtractor.extract(
                safe(chunk.title()) + "\n" + safe(chunk.headingPath()) + "\n" + body);
        for (String identifier : identifiers) {
            doc.add(new StringField(LuceneFields.IDENTIFIERS, identifier, Field.Store.NO));
        }
        boolean vectorWorthy = hasVectorWorthyText(body);
        if (chunk.hasVector() && vectorWorthy) {
            doc.add(new KnnFloatVectorField(LuceneFields.VECTOR, chunk.vector(),
                    VectorSimilarityFunction.COSINE));
        }
        if (chunk.hasHeadingVector() && vectorWorthy) {
            // Stored, not indexed: heading similarity is computed exactly for
            // the ~100 fused candidates at query time. A KNN field would only
            // return the global top-K and silently miss candidates whose
            // heading is not in that cut (the per-document comparison is what
            // matters for "right document, wrong section").
            doc.add(new StoredField(LuceneFields.HEADING_VECTOR, halfPrecisionHeadingVector
                    ? VectorCodec.encodeHalf(chunk.headingVector())
                    : VectorCodec.encode(chunk.headingVector())));
        }
        return doc;
    }

    /**
     * Very short PDF layout artefacts ("©", "5.6", dates) get an embedding that
     * is close to every query. They are still searchable through BM25, but they
     * must not enter the KNN branch: one such chunk at vector rank 1 is enough
     * to displace a correct BM25 hit in RRF.
     */
    static boolean hasVectorWorthyText(String text) {
        if (text == null) {
            return false;
        }
        int letters = 0;
        for (int i = 0; i < text.length(); i++) {
            if (Character.isLetter(text.charAt(i)) && ++letters >= 2) {
                return true;
            }
        }
        return false;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT);
    }
}

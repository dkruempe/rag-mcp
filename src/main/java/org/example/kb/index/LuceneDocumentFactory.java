package org.example.kb.index;

import java.util.Set;

import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.KnnFloatVectorField;
import org.apache.lucene.document.StoredField;
import org.apache.lucene.document.StringField;
import org.apache.lucene.document.TextField;
import org.apache.lucene.index.VectorSimilarityFunction;
import org.example.kb.domain.IndexedChunk;
import org.example.kb.embed.VectorCodec;

final class LuceneDocumentFactory {

    private LuceneDocumentFactory() {
    }

    static Document toDocument(IndexedChunk chunk) {
        Document doc = new Document();
        doc.add(new StringField(LuceneFields.ID, Long.toString(chunk.chunkId()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.DOC_ID, Long.toString(chunk.docId()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.URI, safe(chunk.uri()), Field.Store.YES));
        doc.add(new TextField(LuceneFields.TITLE, safe(chunk.title()), Field.Store.YES));
        doc.add(new TextField(LuceneFields.HEADING_PATH, safe(chunk.headingPath()), Field.Store.YES));
        doc.add(new TextField(LuceneFields.BODY, safe(chunk.body()), Field.Store.YES));
        doc.add(new TextField(LuceneFields.BODY_STEMMED, safe(chunk.body()), Field.Store.NO));
        doc.add(new StringField(LuceneFields.PRODUCT, lower(chunk.product()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.PRODUCT_VERSION, safe(chunk.productVersion()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.SOURCE_KIND, safe(chunk.sourceKind()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.LICENSE_TAG, safe(chunk.licenseTag()), Field.Store.YES));
        doc.add(new StringField(LuceneFields.LANG, lower(chunk.lang()), Field.Store.YES));
        doc.add(new StoredField(LuceneFields.ORDINAL, chunk.ordinal()));
        doc.add(new StoredField(LuceneFields.LINE_START, chunk.lineStart()));
        doc.add(new StoredField(LuceneFields.LINE_END, chunk.lineEnd()));
        if (chunk.pageFrom() != null) {
            doc.add(new StoredField(LuceneFields.PAGE_FROM, chunk.pageFrom()));
        }
        if (chunk.pageTo() != null) {
            doc.add(new StoredField(LuceneFields.PAGE_TO, chunk.pageTo()));
        }

        Set<String> identifiers = IdentifierExtractor.extract(
                safe(chunk.title()) + " " + safe(chunk.headingPath()) + " " + safe(chunk.body()));
        for (String identifier : identifiers) {
            doc.add(new StringField(LuceneFields.IDENTIFIERS, identifier, Field.Store.NO));
        }
        if (chunk.hasVector()) {
            doc.add(new KnnFloatVectorField(LuceneFields.VECTOR, chunk.vector(),
                    VectorSimilarityFunction.COSINE));
        }
        if (chunk.hasHeadingVector()) {
            // Stored, not indexed: heading similarity is computed exactly for
            // the ~100 fused candidates at query time. A KNN field would only
            // return the global top-K and silently miss candidates whose
            // heading is not in that cut (the per-document comparison is what
            // matters for "right document, wrong section").
            doc.add(new StoredField(LuceneFields.HEADING_VECTOR,
                    VectorCodec.encode(chunk.headingVector())));
        }
        return doc;
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }

    private static String lower(String value) {
        return value == null ? "" : value.toLowerCase(java.util.Locale.ROOT);
    }
}

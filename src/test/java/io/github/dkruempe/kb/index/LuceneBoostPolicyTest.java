package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.search.EffectiveProductProfile;
import org.apache.lucene.document.Document;
import org.apache.lucene.document.Field;
import org.apache.lucene.document.StringField;
import org.junit.jupiter.api.Test;

class LuceneBoostPolicyTest {

    @Test
    void productProfileTableBoostBypassesTheGlobalAllowlistButHonoursItsQueryGate() {
        KbProperties properties = new KbProperties();
        properties.getSearch().setTableBoostProducts(List.of("other"));
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        profile.setTableBoost(1.0);
        profile.setTableBoostQueryTerms(List.of("intercom"));
        EffectiveProductProfile effective = new EffectiveProductProfile("custom", null, "custom",
                profile);
        Document document = tableDocument("custom");
        LuceneBoostPolicy policy = new LuceneBoostPolicy(properties);

        Map<Long, Double> matching = new HashMap<>(Map.of(1L, 1.0));
        policy.apply(matching, id -> document, "What is INTERCOM?", effective);
        assertThat(matching.get(1L)).isEqualTo(2.0);

        Map<Long, Double> nonMatching = new HashMap<>(Map.of(1L, 1.0));
        policy.apply(nonMatching, id -> document, "unrelated question", effective);
        assertThat(nonMatching.get(1L)).isEqualTo(1.0);
    }

    @Test
    void productProfileCanDisableAGlobalBoost() {
        KbProperties properties = new KbProperties();
        properties.getSearch().setDocAuthorityBoost(0.5);
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        profile.setDocAuthorityBoost(0.0);
        EffectiveProductProfile effective = new EffectiveProductProfile("custom", null, "custom",
                profile);
        Document document = tableDocument("custom");
        LuceneBoostPolicy policy = new LuceneBoostPolicy(properties);

        Map<Long, Double> global = new HashMap<>(Map.of(1L, 1.0));
        policy.apply(global, id -> document, "query");
        Map<Long, Double> overridden = new HashMap<>(Map.of(1L, 1.0));
        policy.apply(overridden, id -> document, "query", effective);

        assertThat(overridden.get(1L)).isLessThan(global.get(1L));
    }

    private static Document tableDocument(String product) {
        Document document = new Document();
        document.add(new StringField(LuceneFields.CHUNK_KIND, "table", Field.Store.NO));
        document.add(new StringField(LuceneFields.PRODUCT, product, Field.Store.NO));
        document.add(new StringField(LuceneFields.TITLE, "Db2 Reference", Field.Store.NO));
        document.add(new StringField(LuceneFields.URI, "/manual/table.html", Field.Store.NO));
        return document;
    }
}

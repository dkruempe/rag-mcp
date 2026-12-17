package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import io.github.dkruempe.kb.domain.SearchHit;
import org.junit.jupiter.api.Test;

class EvidenceClustersTest {

    @Test
    void equalValuesForTheSameEntityAreNotAConflict() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes for a key."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes per column.")), "maximum length");

        assertThat(clusters).flatExtracting(EvidenceClusters.Cluster::conflicts).isEmpty();
    }

    @Test
    void aDifferentValueForTheSameEntityIsReportedWithoutAPick() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes for a key."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 32767 bytes for a key.")), "maximum length");

        List<EvidenceClusters.Conflict> conflicts = clusters.stream()
                .flatMap(cluster -> cluster.conflicts().stream()).toList();
        assertThat(conflicts).anySatisfy(conflict -> {
            assertThat(conflict.type()).isEqualTo("value");
            assertThat(conflict.entity()).isEqualTo("length");
            assertThat(conflict.with()).containsExactly("2:-");
            assertThat(conflict.otherValues()).containsEntry("2:-", "32767 b");
            assertThat(conflict.reason()).isEqualTo("same entity, different value");
        });
        assertThat(conflicts).noneMatch(conflict -> conflict.type().equals("metadata"));
    }

    @Test
    void aVersionDifferenceIsClassifiedAsVersionedNotAsContradiction() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.1", "Limits",
                        "The maximum length is 255 bytes for a key."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 32767 bytes for a key.")), "maximum length");

        assertThat(clusters.stream().flatMap(cluster -> cluster.conflicts().stream()))
                .anySatisfy(conflict -> {
                    assertThat(conflict.type()).isEqualTo("version");
                    assertThat(conflict.context()).contains("11.1");
                });
    }

    @Test
    void aProductDifferenceIsClassifiedAsProductScoped() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes for a key."),
                hit(2L, 2L, "db2-zos", "12.1", "Limits",
                        "The maximum length is 32767 bytes for a key.")), "maximum length");

        assertThat(clusters.stream().flatMap(cluster -> cluster.conflicts().stream()))
                .anySatisfy(conflict -> {
                    assertThat(conflict.type()).isEqualTo("product");
                    assertThat(conflict.reason()).isEqualTo("same claim, different product scope");
                });
    }

    @Test
    void differentEntitiesWithDifferentValuesAreNotAConflict() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The default timeout is 30 seconds.")), "length timeout");

        assertThat(clusters).flatExtracting(EvidenceClusters.Cluster::conflicts)
                .noneMatch(conflict -> conflict.type().equals("value"));
    }

    @Test
    void clustersExposeSupportAndAlsoInOrder() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(10L, 1L, "cics", "5.6", "Transactions",
                        "INTERCOM starts the queue manager."),
                hit(11L, 1L, "cics", "5.6", "Transactions",
                        "The INTERCOM transaction is documented here.")), "INTERCOM");

        assertThat(clusters).hasSize(1);
        EvidenceClusters.Cluster cluster = clusters.get(0);
        assertThat(cluster.chunkIds()).containsExactly(10L, 11L);
        assertThat(cluster.alsoIn()).containsExactly(11L);
        assertThat(cluster.support()).isEqualTo(1.0);
        assertThat(cluster.bestCitation()).isEqualTo("[1:L1-L20]");
    }

    @Test
    void aClusterWithoutTheClaimDoesNotChangeTheConflictType() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes for a key."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 32767 bytes for a key."),
                hit(3L, 3L, "db2-zos", "12.1", "Limits",
                        "The IBM Db2 for z/OS manual documents these limits.")), "maximum length");

        assertThat(clusters.stream().flatMap(cluster -> cluster.conflicts().stream()))
                .filteredOn(conflict -> "value".equals(conflict.entity()) == false
                        && conflict.value() != null)
                .anySatisfy(conflict -> {
                    assertThat(conflict.type()).isEqualTo("value");
                    assertThat(conflict.entity()).isEqualTo("length");
                });
    }

    @Test
    void claimsKeepTheEntityPhraseThatIntroducesTheValue() {
        List<EvidenceClusters.Claim> claims = EvidenceClusters.claims(List.of(
                hit(1L, 1L, "cics", "5.6", "Config",
                        "The default port number is 5000 for the listener.")));

        assertThat(claims).anySatisfy(claim -> {
            assertThat(claim.entity()).contains("port");
            assertThat(claim.value()).isEqualTo("5000");
        });
    }

    private static SearchHit hit(long chunkId, long docId, String product, String version,
            String heading, String snippet) {
        return new SearchHit(chunkId, docId, "Manual", "uri", product, version, "PDF_DIR",
                "IBM_COPYRIGHT", "en", "Manual > " + heading, 1.0, snippet, 1, 20);
    }

    @Test
    void percentageClaimsAreExtractedAndConflictsAreReported() {
        List<EvidenceClusters.Claim> claims = EvidenceClusters.claims(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Config",
                        "CPU usage is limited to 50% per connection.")));
        assertThat(claims).anySatisfy(claim ->
                assertThat(claim.value()).isEqualTo("50%"));

        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Config",
                        "CPU usage is limited to 50% per connection."),
                hit(2L, 2L, "db2-luw", "11.5", "Config",
                        "CPU usage is limited to 80% per connection.")), "cpu usage limit");
        assertThat(clusters.stream().flatMap(cluster -> cluster.conflicts().stream()))
                .anySatisfy(conflict -> {
                    assertThat(conflict.value()).isNotNull();
                    assertThat(conflict.type()).isEqualTo("value");
                });
    }

    @Test
    void sameLeafHeadingUnderDifferentProductPrefixesIsCompared() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Db2 LUW > Limits",
                        "The maximum length is 255 bytes for a key."),
                hit(2L, 2L, "db2-zos", "12.1", "Db2 z/OS > Limits",
                        "The maximum length is 32767 bytes for a key.")), "maximum length");
        assertThat(clusters.stream().flatMap(cluster -> cluster.conflicts().stream()))
                .anySatisfy(conflict -> {
                    assertThat(conflict.type()).isEqualTo("metadata");
                    assertThat(conflict.reason()).contains("same heading");
                });
    }

    @Test
    void lexicalSupportMatchesWholeWordsAndIncludesTitle() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Support",
                        "This paragraph describes support only."),
                hit(2L, 2L, "db2-luw", "11.5", "Config",
                        "The listener uses the following port."),
                new SearchHit(3L, 3L, "Port Guide", "uri", "db2-luw", "11.5", "PDF_DIR",
                        "IBM_COPYRIGHT", "en", "Manual > Reference", 1.0,
                        "Unrelated sentence.", 1, 20)),
                "port");

        assertThat(clusters.stream()
                .filter(cluster -> cluster.docId() == 1L)
                .findFirst().orElseThrow().support()).isZero();
        assertThat(clusters.stream()
                .filter(cluster -> cluster.docId() == 2L)
                .findFirst().orElseThrow().support()).isEqualTo(1.0);
        assertThat(clusters.stream()
                .filter(cluster -> cluster.docId() == 3L)
                .findFirst().orElseThrow().support()).isEqualTo(1.0);
    }

    @Test
    void equivalentUnitSpellingsFoldWhileBinaryUnitsStayDistinct() {
        assertThat(EvidenceClusters.normalizeValue("500 ms"))
                .isEqualTo(EvidenceClusters.normalizeValue("500 milliseconds"));
        assertThat(EvidenceClusters.normalizeValue("30 seconds"))
                .isEqualTo(EvidenceClusters.normalizeValue("30 sec"));
        assertThat(EvidenceClusters.normalizeValue("2 minutes"))
                .isEqualTo(EvidenceClusters.normalizeValue("2 min"));
        assertThat(EvidenceClusters.normalizeValue("255 bytes"))
                .isEqualTo(EvidenceClusters.normalizeValue("255 b"));
        assertThat(EvidenceClusters.normalizeValue("64 KB"))
                .isEqualTo(EvidenceClusters.normalizeValue("64 kb"));
        assertThat(EvidenceClusters.normalizeValue("64 KiB"))
                .isNotEqualTo(EvidenceClusters.normalizeValue("64 KB"));
        assertThat(EvidenceClusters.normalizeValue("64 K"))
                .isNotEqualTo(EvidenceClusters.normalizeValue("64 KB"));
    }

    @Test
    void equivalentMillisecondClaimsAreNotAConflict() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The lock timeout is 500 milliseconds."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The lock timeout is 500 ms.")), "lock timeout");

        assertThat(clusters).flatExtracting(EvidenceClusters.Cluster::conflicts).isEmpty();
    }

    @Test
    void genericLeafHeadingsDoNotCreateMetadataConflicts() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Overview",
                        "General introduction to Db2."),
                hit(2L, 2L, "db2-zos", "12.1", "Overview",
                        "General introduction to Db2 for z/OS.")), "introduction");

        assertThat(clusters).flatExtracting(EvidenceClusters.Cluster::conflicts).isEmpty();

        List<EvidenceClusters.Cluster> limits = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes."),
                hit(2L, 2L, "db2-zos", "12.1", "Limits",
                        "The maximum length is 32767 bytes.")), "maximum length");
        assertThat(limits.stream().flatMap(cluster -> cluster.conflicts().stream()))
                .anyMatch(conflict -> conflict.type().equals("metadata"));
    }

    @Test
    void sameScopeValueConflictDetectionExcludesScopedDifferences() {
        List<SearchHit> sameScope = List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 32767 bytes."));
        assertThat(EvidenceClusters.hasUnresolvedSameScopeValueConflict(sameScope,
                "maximum length")).isTrue();

        List<SearchHit> crossProduct = List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes."),
                hit(2L, 2L, "db2-zos", "12.1", "Limits",
                        "The maximum length is 32767 bytes."));
        assertThat(EvidenceClusters.hasUnresolvedSameScopeValueConflict(crossProduct,
                "maximum length")).isFalse();
    }

    @Test
    void conflictTypeUsesOnlyDifferingPeers() {
        List<EvidenceClusters.Cluster> clusters = EvidenceClusters.build(List.of(
                hit(1L, 1L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 255 bytes for a key."),
                hit(2L, 2L, "db2-luw", "11.5", "Limits",
                        "The maximum length is 32767 bytes for a key."),
                hit(3L, 3L, "db2-zos", "12.1", "Limits",
                        "The maximum length is 255 bytes for a key.")), "maximum length");
        EvidenceClusters.Cluster first = clusters.stream()
                .filter(cluster -> cluster.docId() == 1L).findFirst().orElseThrow();
        assertThat(first.conflicts()).anySatisfy(conflict ->
                assertThat(conflict.type()).isEqualTo("value"));
    }
}

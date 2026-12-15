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
}

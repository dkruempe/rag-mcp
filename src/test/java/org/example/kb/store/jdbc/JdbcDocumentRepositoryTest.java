package org.example.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import javax.sql.DataSource;

import org.example.kb.config.DatabaseBootstrap;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JdbcDocumentRepositoryTest {

    @Test
    void persistsHttpValidatorsOnContentReplace() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.IBM_DOCS, "ibm-db2", "https://www.ibm.com/docs/en/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        long id = documents.createPending(new DocumentRecord(0L, sourceId, "/docs/topic",
                "https://www.ibm.com/docs/topic", "Topic", "db2", "11.5", "en", "text/html",
                "IBM_COPYRIGHT", "old-hash", null, null, null, 1L, DocumentStatus.PENDING,
                now, now));

        documents.replaceContent(id, "Topic", "db2", "11.5", "en", "text/html", "new-hash",
                "\"v2\"", "Fri, 23 Oct 2026 07:28:00 GMT", "raw/new", 2L, now.plusSeconds(60));

        DocumentRecord stored = documents.findById(id).orElseThrow();
        assertThat(stored.contentHash().trim()).isEqualTo("new-hash");
        assertThat(stored.etag()).isEqualTo("\"v2\"");
        assertThat(stored.lastModified()).isEqualTo("Fri, 23 Oct 2026 07:28:00 GMT");
        assertThat(stored.rev()).isEqualTo(2L);
        assertThat(stored.status()).isEqualTo(DocumentStatus.ACTIVE);
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-document-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}

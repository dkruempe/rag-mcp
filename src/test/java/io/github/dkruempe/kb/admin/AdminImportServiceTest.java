package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.mock.web.MockMultipartFile;

class AdminImportServiceTest {

    @TempDir
    Path home;

    @Test
    void storesValidatesAndMarksBundlePending() throws Exception {
        AdminImportService service = service();
        AdminImportService.Bundle bundle = service.store(upload(validZip()), "admin");

        assertThat(bundle.status()).isEqualTo("READY");
        assertThat(bundle.manifest().schemaVersion()).isEqualTo(3L);
        assertThat(bundle.manifest().dbProduct()).isEqualTo("derby");
        assertThat(service.list()).extracting(AdminImportService.Bundle::status)
                .containsExactly("READY");

        service.markPending(bundle.id(), "admin");

        assertThat(service.pendingId()).isEqualTo(bundle.id());
        assertThat(service.list().get(0).status()).isEqualTo("PENDING");
        assertThat(Files.readString(home.resolve("import/pending.json")))
                .contains("incoming/" + bundle.id() + ".zip");
        assertThatThrownBy(() -> service.delete(bundle.id(), "admin"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsInvalidManifestAndOversizedUpload() throws Exception {
        AdminImportService service = service();
        assertThatThrownBy(() -> service.store(upload(zip(Map.of(
                "derby/kb/service.properties", "x",
                "derby/kb/seg0/a", "x"))), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("manifest");

        KbProperties tiny = new KbProperties();
        tiny.setHome(home.toString());
        tiny.getAdmin().setImportMaxBytes(10);
        AdminImportService limited = new AdminImportService(tiny, new AdminAudit());
        assertThatThrownBy(() -> limited.store(upload(validZip()), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("larger");
    }

    @Test
    void rejectsImportWhenTargetIsH2() throws Exception {
        KbProperties h2 = new KbProperties();
        h2.setHome(home.toString());
        h2.getDb().setUrl("jdbc:h2:mem:import-test;DB_CLOSE_DELAY=-1");
        AdminImportService service = new AdminImportService(h2, new AdminAudit());

        assertThat(service.targetSupportsDerbyImport()).isFalse();
        assertThat(service.targetDatabaseLabel()).isEqualTo("H2");
        assertThatThrownBy(() -> service.store(upload(validZip()), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Derby only");
    }

    @Test
    void deletesNonPendingBundle() throws Exception {
        AdminImportService service = service();
        AdminImportService.Bundle bundle = service.store(upload(validZip()), "admin");

        service.delete(bundle.id(), "admin");

        assertThat(service.list()).isEmpty();
    }

    private AdminImportService service() {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        properties.getAdmin().setImportMaxBytes(1024 * 1024);
        return new AdminImportService(properties, new AdminAudit());
    }

    private static MockMultipartFile upload(byte[] content) {
        return new MockMultipartFile("file", "kb-backup.zip", "application/zip", content);
    }

    private static byte[] validZip() throws IOException {
        return zip(Map.of(
                "derby/kb/service.properties", "x",
                "derby/kb/seg0/a", "x",
                "manifest.json",
                "{\"format\":\"kb-backup/v1\",\"schemaVersion\":3,"
                        + "\"dbProduct\":\"derby\",\"dbPath\":\"derby/kb\","
                        + "\"counts\":{\"documents\":1,\"chunks\":1,\"embeddings\":1}}"));
    }

    private static byte[] zip(Map<String, String> entries) throws IOException {
        var out = new java.io.ByteArrayOutputStream();
        try (ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> entry : entries.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return out.toByteArray();
    }
}

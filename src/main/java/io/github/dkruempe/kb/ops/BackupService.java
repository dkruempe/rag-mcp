package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import io.github.dkruempe.kb.config.DatabaseProduct;
import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

@Service
public class BackupService {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss").withZone(ZoneOffset.UTC);

    private final JdbcTemplate jdbc;
    private final KbProperties properties;

    public BackupService(JdbcTemplate jdbc, KbProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    public String backup(String requestedDirectory) throws IOException {
        Path target;
        if (requestedDirectory == null || requestedDirectory.isBlank()) {
            target = Path.of(properties.getHome()).toAbsolutePath().normalize()
                    .resolve("backup").resolve("kb-" + STAMP.format(java.time.Instant.now()));
        } else {
            target = Path.of(requestedDirectory).toAbsolutePath().normalize();
        }
        Files.createDirectories(target);
        if (isH2()) {
            // H2 writes a ZIP archive to exactly this file. The target directory
            // itself is returned for parity with the Derby backup layout.
            Path archive = target.resolve("kb.zip").toAbsolutePath().normalize();
            jdbc.execute("BACKUP TO '" + escapeLiteral(archive.toString()) + "'");
        } else {
            jdbc.update("CALL SYSCS_UTIL.SYSCS_BACKUP_DATABASE(?)", target.toString());
        }
        return target.toString();
    }

    private boolean isH2() {
        Boolean h2 = jdbc.execute((ConnectionCallback<Boolean>) DatabaseProduct::isH2);
        return Boolean.TRUE.equals(h2);
    }

    /** SQL string literals escape single quotes by doubling them. */
    private static String escapeLiteral(String value) {
        return value.replace("'", "''");
    }
}

package org.example.kb.ops;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;

import org.example.kb.config.KbProperties;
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
        jdbc.update("CALL SYSCS_UTIL.SYSCS_BACKUP_DATABASE(?)", target.toString());
        return target.toString();
    }
}

package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

/** Resolves the eval set name exactly like the admin EVAL job. */
@Component
public class EvalFileResolver {

    private final KbProperties properties;

    public EvalFileResolver(KbProperties properties) {
        this.properties = properties;
    }

    public Path resolve(String file) {
        String name = file == null || file.isBlank() ? "questions.yaml" : file.strip();
        if (name.contains("/") || name.contains("\\") || name.contains("..")) {
            throw new IllegalArgumentException("Invalid eval name");
        }
        Path home = Path.of(properties.getHome()).toAbsolutePath().normalize()
                .resolve("eval").resolve(name);
        if (Files.isRegularFile(home)) {
            return home;
        }
        Path dev = Path.of("src/test/resources/eval").resolve(name).toAbsolutePath().normalize();
        if (Files.isRegularFile(dev)) {
            return dev;
        }
        ClassPathResource bundled = new ClassPathResource("eval/" + name);
        if (bundled.exists()) {
            try (var input = bundled.getInputStream()) {
                Files.createDirectories(home.getParent());
                Files.copy(input, home, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return home;
            } catch (IOException e) {
                throw new IllegalArgumentException("Cannot prepare eval set: " + name, e);
            }
        }
        throw new IllegalArgumentException("Unknown eval set: " + name);
    }
}

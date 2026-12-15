package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Comparator;
import java.util.List;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * Reads and writes YAML evaluation sets under {@code KB_HOME/eval}. The file is
 * validated by the existing {@link EvalSetLoader} before it replaces the
 * previous version. Bundled classpath sets stay read-only.
 */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminEvalSetService {

    private static final Pattern SAFE_NAME = Pattern.compile("[A-Za-z0-9._-]+\\.ya?ml");
    private static final int MAX_BYTES = 2 * 1024 * 1024;

    public record EvalSet(String name, String content) {
    }

    private final Path root;
    private final EvalSetLoader loader = new EvalSetLoader();

    public AdminEvalSetService(KbProperties properties) {
        this.root = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("eval");
    }

    /** Runtime-local eval directory ({@code KB_HOME/eval}); may not exist yet. */
    public Path directory() {
        return root;
    }

    public List<EvalSet> list() throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (var stream = Files.list(root)) {
            return stream.filter(Files::isRegularFile)
                    .filter(path -> SAFE_NAME.matcher(path.getFileName().toString()).matches())
                    .sorted(Comparator.comparing(path -> path.getFileName().toString()))
                    .map(path -> {
                        try {
                            return new EvalSet(path.getFileName().toString(),
                                    Files.readString(path));
                        } catch (IOException e) {
                            return new EvalSet(path.getFileName().toString(), "");
                        }
                    })
                    .toList();
        }
    }

    public synchronized EvalSet save(String name, String content) throws IOException {
        if (name == null || !SAFE_NAME.matcher(name.strip()).matches()) {
            throw new IllegalArgumentException("Eval set name must match [A-Za-z0-9._-]+.yaml");
        }
        if (content == null || content.isBlank()) {
            throw new IllegalArgumentException("Eval set content must not be empty");
        }
        if (content.getBytes(java.nio.charset.StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Eval set is larger than 2 MiB");
        }
        Files.createDirectories(root);
        Path target = resolveSafe(name);
        Path temp = Files.createTempFile(root, ".eval-", ".yaml");
        try {
            Files.writeString(temp, content);
            loader.load(temp);
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } catch (java.nio.file.AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException(
                    e.getMessage() == null ? "Invalid eval set" : e.getMessage(), e);
        } finally {
            Files.deleteIfExists(temp);
        }
        return new EvalSet(target.getFileName().toString(), Files.readString(target));
    }

    /**
     * Appends one already-indented question block to a home set under the
     * service lock, so concurrent admin-UI saves and agent appends serialize.
     * A missing file starts a fresh set; an existing file must parse and must
     * not already contain {@code id}.
     *
     * @throws IllegalArgumentException when the name, the existing content or
     *     the duplicate id is invalid
     */
    public synchronized EvalSet append(String name, String id, String block) throws IOException {
        if (name == null || !SAFE_NAME.matcher(name.strip()).matches()) {
            throw new IllegalArgumentException("Eval set name must match [A-Za-z0-9._-]+.yaml");
        }
        if (block == null || block.isBlank()) {
            throw new IllegalArgumentException("Eval set content must not be empty");
        }
        Files.createDirectories(root);
        Path target = resolveSafe(name);
        String content;
        if (Files.isRegularFile(target)) {
            EvalQuestionSet existing;
            try {
                existing = loader.load(target);
            } catch (RuntimeException e) {
                throw new IllegalArgumentException(
                        e.getMessage() == null ? "Invalid eval set" : e.getMessage(), e);
            }
            boolean duplicate = id != null && existing.questions().stream()
                    .anyMatch(question -> question.id().equals(id));
            if (duplicate) {
                throw new IllegalArgumentException(
                        "Question id already exists in " + target.getFileName() + ": " + id);
            }
            content = Files.readString(target);
        } else {
            content = "version: 1\nquestions:\n";
        }
        return save(target.getFileName().toString(), appendBlock(content, block));
    }

    private static String appendBlock(String content, String block) {
        StringBuilder out = new StringBuilder(content);
        if (!content.endsWith("\n")) {
            out.append('\n');
        }
        out.append(block);
        return out.toString();
    }

    public void delete(String name) throws IOException {
        if (name == null || !SAFE_NAME.matcher(name.strip()).matches()) {
            throw new IllegalArgumentException("Invalid eval set name");
        }
        Path target = resolveSafe(name);
        if (!Files.deleteIfExists(target)) {
            throw new IllegalArgumentException("Eval set not found: " + name);
        }
    }

    private Path resolveSafe(String name) {
        String clean = name == null ? "" : name.strip();
        if (!SAFE_NAME.matcher(clean).matches() || clean.contains("..")) {
            throw new IllegalArgumentException("Invalid eval set name");
        }
        Path base = root.toAbsolutePath().normalize();
        Path target = base.resolve(clean).normalize();
        if (!target.startsWith(base) || target.equals(base)
                || !base.equals(target.getParent())) {
            throw new IllegalArgumentException("Invalid eval set path");
        }
        return target;
    }
}

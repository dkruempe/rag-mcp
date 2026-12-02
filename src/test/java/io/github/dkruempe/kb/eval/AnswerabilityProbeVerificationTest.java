package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * Opt-in label verification against a live index. Every probe's
 * {@code anchor_terms} must be absent from the titles, heading paths, snippets
 * and full chunk texts of its top-5 hits. This does not consult the
 * answerability gate, so a gate bug cannot certify a label.
 *
 * <pre>
 * KB_HOME=/path/to/data mvn -Dtest=AnswerabilityProbeVerificationTest \
 *     -Dkb.verify.probes=true test
 * </pre>
 */
@EnabledIfSystemProperty(named = "kb.verify.probes", matches = "true")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class AnswerabilityProbeVerificationTest {

    private static final String DEFAULT_HOME = System.getProperty("user.dir") + "/data";

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        String home = System.getProperty("kb.verify.home", DEFAULT_HOME);
        registry.add("kb.home", () -> home);
        registry.add("kb.mode", () -> "serve");
        registry.add("kb.mcp.transport", () -> "none");
        registry.add("kb.rerank.enabled", () -> "false");
        registry.add("kb.embedding.warmup", () -> "false");
    }

    @Autowired
    private SearchService searchService;

    @Autowired
    private ChunkRepository chunks;

    @Test
    void everyAnchorIsAbsentFromTheTopFive() {
        Path file = Path.of(System.getProperty("kb.verify.probes.file",
                "src/main/resources/eval/answerability-negatives.yaml"));
        AnswerabilityProbeSet set = new AnswerabilityProbeLoader().load(file);
        List<String> rejected = new ArrayList<>();
        for (AnswerabilityProbe probe : set.probes()) {
            SearchResult result = searchService.search(new SearchRequest(
                    probe.question(), 5, "auto", probe.product(), null, null, 300));
            String haystack = haystack(result.hits());
            for (String anchor : probe.anchorTerms()) {
                if (contains(haystack, anchor)) {
                    rejected.add(probe.id() + " | " + anchor + " | " + probe.question()
                            + " | top: " + topTitle(result));
                }
            }
        }
        if (!rejected.isEmpty()) {
            System.out.println("REJECTED " + rejected.size() + " anchor matches:");
            rejected.forEach(System.out::println);
        }
        System.out.println("VERIFIED " + set.probes().size() + " probes, "
                + rejected.size() + " anchor matches");
        assertThat(rejected).isEmpty();
    }

    private String haystack(List<SearchHit> hits) {
        StringBuilder text = new StringBuilder();
        for (SearchHit hit : hits) {
            text.append(hit.title()).append('\n')
                    .append(hit.headingPath()).append('\n')
                    .append(hit.snippet()).append('\n');
            chunks.findById(hit.chunkId()).map(ChunkRecord::text).ifPresent(body ->
                    text.append(body).append('\n'));
        }
        return text.toString().toLowerCase(Locale.ROOT);
    }

    private static String topTitle(SearchResult result) {
        return result.hits().isEmpty() ? "-" : result.hits().get(0).title();
    }

    static boolean contains(String text, String anchor) {
        String needle = anchor.toLowerCase(Locale.ROOT).strip();
        if (needle.isEmpty()) {
            return false;
        }
        String haystack = text.toLowerCase(Locale.ROOT);
        String normalized = haystack.replaceAll("[\\s\\u00a0]+", " ");
        if (boundaryContains(normalized, needle)) {
            return true;
        }
        // identifiers may be split differently in the passage: "mvc.view.prefix"
        // and "mvc view prefix" are the same anchor. Boundaries still apply, so
        // "REPLACE KEEP" cannot hide inside "REPLACE KEEPD".
        return boundaryContains(normalized.replaceAll("[._#-]+", " "),
                needle.replaceAll("[._#-]+", " "));
    }

    static boolean boundaryContains(String text, String needle) {
        if (needle.isBlank()) {
            return false;
        }
        return Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(needle)
                + "(?![\\p{L}\\p{N}])").matcher(text).find();
    }
}

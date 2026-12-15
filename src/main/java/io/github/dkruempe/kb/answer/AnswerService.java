package io.github.dkruempe.kb.answer;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.SearchService;
import org.springframework.stereotype.Service;

/**
 * Optional synthesis over the deterministic retrieval result. With
 * {@code provider=none} the service is unavailable and no {@code kb_answer}
 * tool is registered; with a provider, every sentence still has to pass the
 * deterministic verifier or the result is an explicit abstention.
 */
@Service
public class AnswerService {

    private static final Pattern CITATION = Pattern.compile("\\[\\d+:L\\d+-L\\d+\\]");

    private final SearchService searchService;
    private final DocumentService documents;
    private final AnswerProvider provider;
    private final String model;

    @org.springframework.beans.factory.annotation.Autowired
    public AnswerService(SearchService searchService, DocumentService documents,
            KbProperties properties) {
        this(searchService, documents, provider(properties),
                properties.getAnswer().getModel() == null ? ""
                        : properties.getAnswer().getModel().strip());
    }

    /** Test seam: a deterministic provider without Spring or HTTP. */
    AnswerService(SearchService searchService, DocumentService documents,
            AnswerProvider provider, String model) {
        this.searchService = searchService;
        this.documents = documents;
        this.provider = provider;
        this.model = model == null ? "" : model.strip();
    }

    private static AnswerProvider provider(KbProperties properties) {
        KbProperties.Answer answer = properties.getAnswer();
        String configured = answer.getProvider() == null ? "none" : answer.getProvider().strip();
        return "ollama".equalsIgnoreCase(configured)
                ? new OllamaAnswerProvider(properties) : null;
    }

    /** Only a configured, available provider may expose the tool. */
    public boolean available() {
        return provider != null && provider.available();
    }

    public String providerId() {
        return provider == null ? "none" : provider.id();
    }

    public AnswerResult answer(String question, int topK, String product) {
        long start = System.nanoTime();
        if (!available()) {
            return AnswerResult.insufficient("none", model, 0, List.of(), null,
                    "no answer provider is configured");
        }
        SearchResult result = searchService.search(new SearchRequest(
                question, Math.max(1, Math.min(10, topK)), "auto", product,
                null, null, 300));
        List<Evidence> evidence = new ArrayList<>();
        for (SearchHit hit : result.hits()) {
            if (evidence.size() >= 5) {
                break;
            }
            String text = chunkText(hit);
            if (text != null && !text.isBlank()) {
                evidence.add(new Evidence(hit.chunkId(), hit.docId(), hit.title(),
                        hit.citation(), text));
            }
        }
        if (evidence.isEmpty()) {
            return AnswerResult.insufficient(provider.id(), model, millis(start), evidence,
                    null, "the query returned no usable evidence");
        }
        if (!result.answerable()) {
            // The deterministic gate is the authority on whether the evidence
            // can answer the question. A generator must not turn a refusal into
            // a confident-looking answer merely because the citations resolve.
            return AnswerResult.insufficient(provider.id(), model, millis(start), evidence,
                    null, "the retrieval gate judged the evidence insufficient ("
                            + result.answerabilityReason() + ")");
        }
        AnswerDraft draft;
        try {
            draft = provider.generate(new AnswerRequest(question, evidence, 800));
        } catch (AnswerException e) {
            return AnswerResult.insufficient(provider.id(), model, millis(start), evidence,
                    null, "provider unavailable: " + e.getMessage());
        } catch (RuntimeException e) {
            return AnswerResult.insufficient(provider.id(), model, millis(start), evidence,
                    null, "provider error");
        }
        AnswerVerifier.Verification verification = AnswerVerifier.verify(draft, evidence);
        if (!verification.passed()) {
            return AnswerResult.insufficient(provider.id(), model, millis(start), evidence,
                    verification, "the generated text did not pass citation verification");
        }
        List<String> citations = new ArrayList<>();
        Matcher matcher = CITATION.matcher(draft.text());
        while (matcher.find()) {
            citations.add(matcher.group());
        }
        return new AnswerResult(true, false, draft.text().strip(),
                citations.stream().distinct().toList(), verification, provider.id(), model,
                millis(start), evidence);
    }

    private String chunkText(SearchHit hit) {
        return documents.readForTool(hit.docId(), null, hit.chunkId(), null, null, 2000, false)
                .map(read -> read.focusChunk() == null ? null : read.focusChunk().text())
                .orElse(null);
    }

    private static long millis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}

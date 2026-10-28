package org.example.kb.embed;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.IndexedChunk;
import org.example.kb.store.EmbeddingRepository;
import org.example.kb.util.Hashes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Cache-first embedding service. Identical chunk hashes share one vector across
 * documents and products; the Derby {@code embedding} table survives Lucene
 * rebuilds, so re-indexing never re-runs inference for unchanged text.
 */
@Service
public class EmbeddingService {

    /**
     * Heading vectors live in the same cache table as body vectors. The suffix
     * keeps the two vector spaces apart without a schema change (§7.5 option A).
     */
    static final String HEADING_MODEL_SUFFIX = "#heading";

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final EmbeddingModel model;
    private final EmbeddingRepository repository;
    private final boolean headingContext;
    private volatile boolean queryFailureLogged;

    public EmbeddingService(EmbeddingModel model, EmbeddingRepository repository) {
        this(model, repository, false);
    }

    public EmbeddingService(EmbeddingModel model, EmbeddingRepository repository,
            boolean headingContext) {
        this.model = model;
        this.repository = repository;
        this.headingContext = headingContext;
    }

    @org.springframework.beans.factory.annotation.Autowired
    public EmbeddingService(EmbeddingModel model, EmbeddingRepository repository,
            KbProperties properties) {
        this(model, repository, properties != null && properties.getEmbedding() != null
                && properties.getEmbedding().isHeadingContext());
    }

    public boolean available() {
        return model.available();
    }

    public String modelId() {
        return model.modelId();
    }

    public int dimension() {
        return model.dimension();
    }

    public long cachedCount() {
        return repository.count(bodyModelId());
    }

    /** Active chunks whose body vector is already in the cache for this model. */
    public long coveredCount() {
        return available() ? repository.countCovered(bodyModelId()) : 0L;
    }

    /** Query embedding; empty means keyword-only fallback. */
    public Optional<float[]> queryVector(String query) {
        if (!available()) {
            return Optional.empty();
        }
        try {
            return Optional.of(model.embedQuery(query));
        } catch (RuntimeException e) {
            if (!queryFailureLogged) {
                queryFailureLogged = true;
                log.warn("Query embedding failed, falling back to keyword: {}", e.getMessage());
            }
            return Optional.empty();
        }
    }

    /**
     * Attaches both the body and the heading vector. Body lookup stays
     * chunk-hash based; heading lookup deduplicates on the heading text so a
     * 30k-chunk corpus only embeds a few thousand distinct heading paths.
     */
    public List<IndexedChunk> prepareForIndexing(List<IndexedChunk> chunks) {
        return withHeadingVectors(withVectors(chunks));
    }

    /**
     * Attaches heading vectors from the cache, embedding only headings that are
     * missing. The heading vector is a passage embedding of the heading path;
     * the search index uses it to re-rank IBM candidates within a document.
     */
    public List<IndexedChunk> withHeadingVectors(List<IndexedChunk> chunks) {
        if (chunks.isEmpty() || !available()) {
            return chunks;
        }
        String headingModel = headingModelId();
        Map<String, float[]> byHash = new HashMap<>();
        Map<String, String> missingTexts = new LinkedHashMap<>();
        List<String> missingHashes = new ArrayList<>();

        for (IndexedChunk chunk : chunks) {
            if (chunk.hasHeadingVector()) {
                continue;
            }
            String heading = headingText(chunk);
            if (heading.isBlank()) {
                continue;
            }
            String hash = headingHash(heading);
            float[] cached = byHash.get(hash);
            if (cached == null) {
                cached = repository.find(hash, headingModel).orElse(null);
            }
            if (cached != null) {
                byHash.put(hash, cached);
            } else if (!missingTexts.containsKey(hash)) {
                missingTexts.put(hash, heading);
                missingHashes.add(hash);
            }
        }

        if (!missingHashes.isEmpty()) {
            List<float[]> vectors;
            try {
                vectors = model.embedPassages(new ArrayList<>(missingTexts.values()));
            } catch (RuntimeException e) {
                log.error("Heading embedding failed, indexing without heading vectors: {}",
                        e.getMessage(), e);
                return chunks;
            }
            if (vectors.size() != missingHashes.size()) {
                throw new IllegalStateException("Embedding model returned " + vectors.size()
                        + " heading vectors for " + missingHashes.size() + " headings");
            }
            for (int i = 0; i < missingHashes.size(); i++) {
                String hash = missingHashes.get(i);
                float[] vector = vectors.get(i);
                repository.save(hash, headingModel, vector);
                byHash.put(hash, vector);
            }
            log.debug("Embedded {} new headings ({} cached)", missingHashes.size(), byHash.size());
        }

        List<IndexedChunk> result = new ArrayList<>(chunks.size());
        for (IndexedChunk chunk : chunks) {
            String heading = headingText(chunk);
            float[] vector = heading.isBlank() ? null : byHash.get(headingHash(heading));
            result.add(vector == null ? chunk : chunk.withHeadingVector(vector));
        }
        return result;
    }

    /**
     * Cache key for body vectors. The suffix keeps the experimental
     * heading-context variant separate from the body-only vectors.
     */
    public String bodyModelId() {
        return headingContext ? model.modelId() + "#ctx" : model.modelId();
    }

    private String passageText(IndexedChunk chunk) {
        if (!headingContext || chunk.headingPath() == null || chunk.headingPath().isBlank()) {
            return chunk.body();
        }
        return chunk.headingPath() + "\n" + chunk.body();
    }

    public String headingModelId() {
        String id = model.modelId() + HEADING_MODEL_SUFFIX;
        if (id.length() > 64) {
            throw new IllegalStateException("Heading embedding cache key '" + id
                    + "' exceeds the embedding.model column (64 characters)");
        }
        return id;
    }

    private static String headingText(IndexedChunk chunk) {
        String heading = chunk.headingPath();
        if (heading == null || heading.isBlank()) {
            heading = chunk.title();
        }
        // The full path is deliberate: the manual title and chapter context
        // make a natural-language question match the right section. Per-document
        // normalisation in the search index removes the cross-document bias that
        // the repeated title would otherwise introduce.
        return heading == null ? "" : heading.strip().replaceAll("\\s+", " ");
    }

    private static String headingHash(String heading) {
        return Hashes.sha256Hex(heading);
    }

    /**
     * Attaches vectors to chunks, reading the cache first and embedding only
     * hashes that are missing. Chunks without a hash are returned unchanged.
     */
    public List<IndexedChunk> withVectors(List<IndexedChunk> chunks) {
        if (chunks.isEmpty() || !available()) {
            return chunks;
        }
        String bodyModel = bodyModelId();
        Map<String, float[]> byHash = new HashMap<>();
        Map<String, String> missingTexts = new LinkedHashMap<>();
        List<String> missingHashes = new ArrayList<>();

        for (IndexedChunk chunk : chunks) {
            if (chunk.hasVector() || chunk.chunkHash() == null || chunk.chunkHash().isBlank()) {
                continue;
            }
            float[] cached = byHash.get(chunk.chunkHash());
            if (cached == null) {
                cached = repository.find(chunk.chunkHash(), bodyModel).orElse(null);
            }
            if (cached != null) {
                byHash.put(chunk.chunkHash(), cached);
            } else if (!missingTexts.containsKey(chunk.chunkHash())) {
                missingTexts.put(chunk.chunkHash(), passageText(chunk));
                missingHashes.add(chunk.chunkHash());
            }
        }

        if (!missingHashes.isEmpty()) {
            if (missingHashes.size() >= 100) {
                log.info("Embedding {} chunks with {} (this may take a while)",
                        missingHashes.size(), model.modelId());
            }
            List<float[]> vectors;
            try {
                vectors = model.embedPassages(new ArrayList<>(missingTexts.values()));
            } catch (RuntimeException e) {
                log.error("Embedding failed, indexing without vectors: {}", e.getMessage(), e);
                return chunks;
            }
            if (vectors.size() != missingHashes.size()) {
                throw new IllegalStateException("Embedding model returned " + vectors.size()
                        + " vectors for " + missingHashes.size() + " passages");
            }
            for (int i = 0; i < missingHashes.size(); i++) {
                String hash = missingHashes.get(i);
                float[] vector = vectors.get(i);
                repository.save(hash, bodyModel, vector);
                byHash.put(hash, vector);
            }
            log.debug("Embedded {} new chunks ({} cached)", missingHashes.size(), byHash.size());
        }

        List<IndexedChunk> result = new ArrayList<>(chunks.size());
        for (IndexedChunk chunk : chunks) {
            float[] vector = chunk.chunkHash() == null ? null : byHash.get(chunk.chunkHash());
            result.add(vector == null ? chunk : chunk.withVector(vector));
        }
        return result;
    }
}

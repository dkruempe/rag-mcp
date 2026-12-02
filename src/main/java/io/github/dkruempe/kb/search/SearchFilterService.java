package io.github.dkruempe.kb.search;

import java.time.Duration;
import java.util.List;
import java.util.function.LongSupplier;

import io.github.dkruempe.kb.store.DocumentRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Supplies the search page filter dropdowns with distinct values from the
 * database, merged with the built-in product/language defaults.
 *
 * <p>The snapshot is cached for {@value #CACHE_TTL_SECONDS} seconds so typing in
 * the search box does not query Derby on every request. Any repository failure
 * falls back to the defaults instead of breaking the read-only search page, and
 * the failure itself is not cached.</p>
 */
@Service
public class SearchFilterService {

    static final long CACHE_TTL_SECONDS = 60;
    private static final long CACHE_TTL_NANOS = Duration.ofSeconds(CACHE_TTL_SECONDS).toNanos();

    private final DocumentRepository documents;
    private final LongSupplier nanoClock;

    private volatile SearchFilterOptions cached;
    private volatile long cachedAtNanos;

    // Explicit: this class also declares a test-only constructor, so Spring cannot
    // rely on the single-constructor convention.
    @Autowired
    public SearchFilterService(DocumentRepository documents) {
        this(documents, System::nanoTime);
    }

    private SearchFilterService(DocumentRepository documents, LongSupplier nanoClock) {
        this.documents = documents;
        this.nanoClock = nanoClock;
    }

    /** Visible for tests: builds a service driven by a controllable monotonic clock. */
    static SearchFilterService withClock(DocumentRepository documents, LongSupplier nanoClock) {
        return new SearchFilterService(documents, nanoClock);
    }

    /**
     * Returns the current filter snapshot, loading it from the database when the
     * cache is empty or older than {@link #CACHE_TTL_SECONDS} seconds.
     */
    public SearchFilterOptions options() {
        long now = nanoClock.getAsLong();
        SearchFilterOptions snapshot = cached;
        if (snapshot != null && now - cachedAtNanos < CACHE_TTL_NANOS) {
            return snapshot;
        }
        SearchFilterOptions loaded;
        try {
            loaded = load();
        } catch (RuntimeException e) {
            // The search page must stay usable even when the database is busy.
            return SearchFilterOptions.defaults();
        }
        cached = loaded;
        cachedAtNanos = now;
        return loaded;
    }

    private SearchFilterOptions load() {
        List<String> products = documents.findDistinctProducts();
        List<String> languages = documents.findDistinctLanguages();
        List<String> licenseTags = documents.findDistinctLicenseTags();
        return SearchFilterOptions.merge(products, languages, licenseTags);
    }
}

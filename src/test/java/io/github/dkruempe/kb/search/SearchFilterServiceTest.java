package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.github.dkruempe.kb.search.SearchFilterOptions.FilterOption;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class SearchFilterServiceTest {

    private DocumentRepository documents;
    private AtomicLong clock;

    @BeforeEach
    void setUp() {
        documents = mock(DocumentRepository.class);
        clock = new AtomicLong(1_000_000_000L);
    }

    @Test
    void returnsBuiltInDefaultsWhenTheDatabaseIsEmpty() {
        when(documents.findDistinctProducts()).thenReturn(List.of());
        when(documents.findDistinctLanguages()).thenReturn(List.of());
        when(documents.findDistinctLicenseTags()).thenReturn(List.of());

        SearchFilterOptions options = service().options();

        assertThat(options.products()).extracting(FilterOption::value).containsExactly(
                "cics", "clean-code", "cobol", "db2-luw", "db2-zos", "docker", "gradle",
                "hlasm", "home-assistant", "internal", "junit", "kubernetes", "maven",
                "postgresql", "spring-batch", "spring-boot", "typescript", "zos");
        assertThat(options.languages()).extracting(FilterOption::value)
                .containsExactly("de", "en");
        assertThat(options.licenseTags()).isEmpty();
        assertThat(options.products()).contains(
                new FilterOption("spring-batch", "Spring Batch"),
                new FilterOption("spring-boot", "Spring Boot"),
                new FilterOption("db2-luw", "Db2 LUW"),
                new FilterOption("db2-zos", "Db2 for z/OS (codes only)"),
                new FilterOption("hlasm", "HLASM"),
                new FilterOption("zos", "z/OS"),
                new FilterOption("home-assistant", "Home Assistant"),
                new FilterOption("internal", "Internal"));
        assertThat(options.languages()).contains(
                new FilterOption("en", "English"),
                new FilterOption("de", "Deutsch"));
    }

    @Test
    void mergesDatabaseValuesWithDefaultsCaseInsensitively() {
        when(documents.findDistinctProducts())
                .thenReturn(List.of("ACME", "DB2", "cobol", "  ", "", "spring-batch"));
        when(documents.findDistinctLanguages()).thenReturn(List.of("fr", "en"));
        when(documents.findDistinctLicenseTags()).thenReturn(List.of("MIT", "APACHE2"));

        SearchFilterOptions options = service().options();

        // Sorted case-insensitively; stored "DB2" is still a legacy value and
        // does not duplicate the split platform defaults.
        assertThat(options.products()).extracting(FilterOption::value).containsExactly(
                "ACME", "cics", "clean-code", "cobol", "DB2", "db2-luw", "db2-zos",
                "docker", "gradle", "hlasm", "home-assistant", "internal", "junit",
                "kubernetes", "maven", "postgresql", "spring-batch", "spring-boot",
                "typescript", "zos");
        assertThat(options.products()).contains(
                new FilterOption("ACME", "ACME"),
                new FilterOption("cobol", "COBOL"),
                new FilterOption("DB2", "Db2"));
        assertThat(options.languages()).extracting(FilterOption::value)
                .containsExactly("de", "en", "fr");
        assertThat(options.languages()).contains(new FilterOption("fr", "fr"));
        // License tags come from the database only, sorted case-insensitively.
        assertThat(options.licenseTags()).extracting(FilterOption::value)
                .containsExactly("APACHE2", "MIT");
    }

    @Test
    void cachesTheSnapshotForSixtySeconds() {
        when(documents.findDistinctProducts()).thenReturn(List.of("cics"));
        when(documents.findDistinctLanguages()).thenReturn(List.of("en"));
        when(documents.findDistinctLicenseTags()).thenReturn(List.of("PUBLIC_WEB"));
        SearchFilterService service = service();

        service.options();
        service.options();

        verify(documents, times(1)).findDistinctProducts();
        verify(documents, times(1)).findDistinctLicenseTags();

        clock.addAndGet(59_000_000_000L);
        service.options();
        verify(documents, times(1)).findDistinctProducts();

        clock.addAndGet(2_000_000_000L);
        service.options();
        verify(documents, times(2)).findDistinctProducts();
        verify(documents, times(2)).findDistinctLicenseTags();
    }

    @Test
    void fallsBackToDefaultsAndRetriesWhenTheRepositoryFails() {
        when(documents.findDistinctProducts())
                .thenThrow(new IllegalStateException("database <locked>"))
                .thenReturn(List.of("acme"));
        when(documents.findDistinctLanguages()).thenReturn(List.of("en"));
        when(documents.findDistinctLicenseTags()).thenReturn(List.of());
        SearchFilterService service = service();

        SearchFilterOptions fallback = service.options();

        assertThat(fallback.products()).extracting(FilterOption::value).contains("spring-batch");
        assertThat(fallback.products()).extracting(FilterOption::value).doesNotContain("acme");

        // A failure is not cached, so the next request reloads without waiting 60s.
        SearchFilterOptions recovered = service.options();
        assertThat(recovered.products()).extracting(FilterOption::value).contains("acme");
        verify(documents, times(2)).findDistinctProducts();
    }

    private SearchFilterService service() {
        return SearchFilterService.withClock(documents, clock::get);
    }
}

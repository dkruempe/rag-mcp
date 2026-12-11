package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.search.EffectiveProductProfile;
import io.github.dkruempe.kb.search.RankingProfileChangedEvent;
import io.github.dkruempe.kb.search.RankingProfileResolver;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.RankingProfileConflictException;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

class AdminRankingServiceTest {

    private final KbProperties properties = new KbProperties();
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final RankingProfileRepository profiles = mock(RankingProfileRepository.class);
    private final RankingProfileResolver resolver = mock(RankingProfileResolver.class);
    private final AdminEvalService evals = mock(AdminEvalService.class);
    private final ApplicationEventPublisher publisher = mock(ApplicationEventPublisher.class);
    private final AdminAudit audit = mock(AdminAudit.class);
    private final RankingProfileCodec codec = new RankingProfileCodec();
    private AdminRankingService service;

    @BeforeEach
    void setUp() throws Exception {
        when(documents.findDistinctProducts()).thenReturn(List.of());
        when(documents.countSummaries(any(), any(), any(), any())).thenReturn(0L);
        when(evals.productCoverage()).thenReturn(List.of());
        when(profiles.findAll()).thenReturn(List.of());
        when(resolver.resolve(anyString())).thenAnswer(invocation -> {
            String product = invocation.getArgument(0);
            return new EffectiveProductProfile(product, null, null,
                    new KbProperties.ProductProfile());
        });
        service = new AdminRankingService(properties, documents, profiles, codec, resolver,
                evals, publisher, audit);
    }

    @Test
    void normalizesTheProductAndPublishesAfterTheWrite() {
        when(profiles.upsert(anyString(), anyString(), anyLong(), anyString()))
                .thenReturn(new RankingProfileRecord("maven", "{}", 1,
                        Instant.parse("2026-12-11T00:00:00Z"), "admin"));

        service.save(new AdminRankingService.SaveRequest("  Maven ", """
                {"version":1,"bm25Operator":"OR"}
                """, 0L), "admin");

        verify(profiles).upsert("maven", "{\"version\":1,\"bm25Operator\":\"OR\"}", 0L,
                "admin");
        verify(publisher).publishEvent(new RankingProfileChangedEvent("maven"));
        verify(audit).record("admin", "ranking.save", "maven", "SAVED");
    }

    @Test
    void rejectsTableBoostAndBranchTogether() {
        assertThatThrownBy(() -> service.save(new AdminRankingService.SaveRequest("maven", """
                {"version":1,"tableBoost":1.0,"tableBranchEnabled":true}
                """, 0L), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tableBoost");
        verify(profiles, never()).upsert(anyString(), anyString(), anyLong(), anyString());
        verify(publisher, never()).publishEvent(any());
    }

    @Test
    void rejectsInvalidJsonAndDoesNotPublish() {
        assertThatThrownBy(() -> service.save(new AdminRankingService.SaveRequest("maven",
                "{\"version\":1,\"unknown\":true}", 0L), "admin"))
                .isInstanceOf(IllegalArgumentException.class);
        verify(profiles, never()).upsert(anyString(), anyString(), anyLong(), anyString());
        verify(publisher, never()).publishEvent(any());
    }

    @Test
    void resetDeletesAndPublishes() {
        when(profiles.delete("maven")).thenReturn(true);

        service.reset(" Maven ", "ops");

        verify(profiles).delete("maven");
        verify(publisher).publishEvent(new RankingProfileChangedEvent("maven"));
        verify(audit).record("ops", "ranking.reset", "maven", "RESET");
    }

    @Test
    void exposesPersistedRowsAndParseErrors() {
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        profile.setBm25Operator("OR");
        when(resolver.resolve("maven")).thenReturn(new EffectiveProductProfile("maven", null,
                "maven", profile));
        when(profiles.findAll()).thenReturn(List.of(
                new RankingProfileRecord("maven", "{\"version\":1,\"bm25Operator\":\"OR\"}", 3,
                        Instant.parse("2026-12-11T00:00:00Z"), "admin"),
                new RankingProfileRecord("broken", "{\"version\":1,\"unknown\":true}", 1,
                        Instant.parse("2026-12-11T00:00:00Z"), "admin")));

        AdminRankingService.RankingView view = service.view();

        assertThat(view.products()).filteredOn(row -> row.product().equals("maven"))
                .singleElement().satisfies(row -> {
                    assertThat(row.fromDatabase()).isTrue();
                    assertThat(row.rev()).isEqualTo(3);
                    assertThat(row.override().bm25Operator()).isEqualTo("OR");
                });
        assertThat(view.parseErrors()).hasSize(1);
    }
}

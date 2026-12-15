package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.config.RankingProfilePayload;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.search.EffectiveProductProfile;
import io.github.dkruempe.kb.search.RankingProfileChangedEvent;
import io.github.dkruempe.kb.search.RankingProfileResolver;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

/** Validated admin view and mutations for per-product ranking profiles. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminRankingService {

    private static final int MAX_PRODUCT_LENGTH = 64;

    public record ProductView(String product, String label, long documents, int questions,
            List<String> sets, boolean fromYaml, boolean fromDatabase, long rev,
            Instant updatedAt, String updatedBy, RankingProfilePayload override,
            RankingProfilePayload effective) {
    }

    public record RankingView(List<ProductView> products, List<String> parseErrors,
            String coverageError) {
    }

    public record SaveRequest(String product, String profileJson, long expectedRev) {
    }

    private final KbProperties properties;
    private final DocumentRepository documents;
    private final RankingProfileRepository profiles;
    private final RankingProfileCodec codec;
    private final RankingProfileResolver resolver;
    private final AdminEvalService evals;
    private final ApplicationEventPublisher publisher;
    private final AdminAudit audit;

    public AdminRankingService(KbProperties properties, DocumentRepository documents,
            RankingProfileRepository profiles, RankingProfileCodec codec,
            RankingProfileResolver resolver, AdminEvalService evals,
            ApplicationEventPublisher publisher, AdminAudit audit) {
        this.properties = properties;
        this.documents = documents;
        this.profiles = profiles;
        this.codec = codec;
        this.resolver = resolver;
        this.evals = evals;
        this.publisher = publisher;
        this.audit = audit;
    }

    public RankingView view() {
        Map<String, AdminEvalService.ProductCoverage> coverage = new TreeMap<>();
        String coverageError = null;
        try {
            for (AdminEvalService.ProductCoverage row : evals.productCoverage()) {
                if (!row.unscoped()) {
                    coverage.put(row.product(), row);
                }
            }
        } catch (IOException | RuntimeException e) {
            coverageError = "Evaluation coverage unavailable";
        }
        Map<String, RankingProfileRecord> rows = new TreeMap<>();
        Map<String, String> errors = new TreeMap<>();
        for (RankingProfileRecord row : profiles.findAll()) {
            rows.put(row.product(), row);
            try {
                codec.parse(row.profileJson());
            } catch (RuntimeException e) {
                errors.put(row.product(), e.getMessage());
            }
        }
        Set<String> products = new TreeSet<>(documents.findDistinctProducts());
        products.addAll(properties.getProducts().keySet());
        products.addAll(rows.keySet());
        products.addAll(coverage.keySet());

        List<ProductView> result = new ArrayList<>();
        for (String product : products) {
            EffectiveProductProfile effective = resolver.resolve(product);
            RankingProfileRecord row = rows.get(product);
            RankingProfilePayload override = null;
            if (row != null && !errors.containsKey(product)) {
                override = codec.parse(row.profileJson());
            }
            AdminEvalService.ProductCoverage eval = coverage.get(product);
            result.add(new ProductView(product, effective.profile().getLabel(),
                    documents.countSummaries(null, List.of(product), null, DocumentStatus.ACTIVE),
                    eval == null ? 0 : eval.questions(), eval == null ? List.of() : eval.sets(),
                    effective.fromYaml(), effective.fromDatabase(),
                    row == null ? 0 : row.rev(), row == null ? null : row.updatedAt(),
                    row == null ? null : row.updatedBy(), override,
                    RankingProfilePayload.from(effective.profile())));
        }
        return new RankingView(List.copyOf(result), List.copyOf(errors.values()), coverageError);
    }

    public RankingView save(SaveRequest request, String user) {
        String product = productKey(request.product());
        RankingProfilePayload payload = codec.parse(request.profileJson());
        validateEffective(product, payload);
        String stored = codec.write(payload);
        profiles.upsert(product, stored, request.expectedRev(), userOrAdmin(user));
        // The repository call returns after commit; the resolver reloads on this event.
        publisher.publishEvent(new RankingProfileChangedEvent(product));
        audit.record(userOrAdmin(user), "ranking.save", product, "SAVED");
        return view();
    }

    public RankingView reset(String product, String user) {
        String key = productKey(product);
        profiles.delete(key);
        publisher.publishEvent(new RankingProfileChangedEvent(key));
        audit.record(userOrAdmin(user), "ranking.reset", key, "RESET");
        return view();
    }

    private void validateEffective(String product, RankingProfilePayload payload) {
        KbProperties.ProductProfile merged = null;
        KbProperties.ProductProfile yaml = null;
        if (properties.getProducts() != null) {
            yaml = properties.getProducts().get(product);
        }
        merged = yaml == null ? new KbProperties.ProductProfile() : yaml.copy();
        payload.mergeInto(merged);
        boolean branchEnabled = payload.tableBranchEnabled() != null
                ? payload.tableBranchEnabled()
                : properties.getSearch().isTableBranchEnabled();
        double tableBoost = payload.tableBoost() != null
                ? payload.tableBoost()
                : properties.getSearch().getTableBoost();
        if (branchEnabled && tableBoost > 0.0) {
            throw new IllegalArgumentException(
                    "tableBoost and an enabled table branch cannot be combined");
        }
    }

    private static String productKey(String product) {
        if (product == null || product.isBlank()) {
            throw new IllegalArgumentException("Product is required");
        }
        String key = product.strip().toLowerCase(Locale.ROOT);
        if (key.length() > MAX_PRODUCT_LENGTH) {
            throw new IllegalArgumentException(
                    "Product must be at most " + MAX_PRODUCT_LENGTH + " characters");
        }
        for (int i = 0; i < key.length(); i++) {
            if (Character.isISOControl(key.charAt(i))) {
                throw new IllegalArgumentException("Product must not contain control characters");
            }
        }
        return key;
    }

    private static String userOrAdmin(String user) {
        return user == null || user.isBlank() ? "admin" : user;
    }
}

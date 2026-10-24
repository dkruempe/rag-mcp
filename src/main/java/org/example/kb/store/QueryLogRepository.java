package org.example.kb.store;

public interface QueryLogRepository {

    void log(String queryText, String mode, Long topDocId, int hitCount, int latencyMs);

    long count();
}

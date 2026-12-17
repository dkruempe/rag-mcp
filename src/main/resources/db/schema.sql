-- Shared Derby/H2 schema for the local knowledge base. Executed once by DatabaseBootstrap.
-- Conventions: identity keys, CLOB for text, SHA-256 hex in CHAR(64), UTC timestamps.

CREATE TABLE source (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  kind          VARCHAR(32)  NOT NULL,      -- PUBLIC_WEB | CONFLUENCE | PDF_DIR | HTML_DIR | GIT_REPO
  name          VARCHAR(200) NOT NULL,
  base_uri      VARCHAR(1000),
  license_tag   VARCHAR(32)  NOT NULL,
  config_json   CLOB,
  enabled       BOOLEAN NOT NULL DEFAULT TRUE,
  last_sync_at  TIMESTAMP,
  CONSTRAINT uq_source UNIQUE (kind, name)
);

CREATE TABLE document (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  source_id     BIGINT NOT NULL REFERENCES source(id),
  external_id   VARCHAR(512) NOT NULL,
  uri           VARCHAR(1000) NOT NULL,
  title         VARCHAR(1000) NOT NULL,
  product       VARCHAR(64),
  product_ver   VARCHAR(64),
  lang          VARCHAR(8)   NOT NULL,
  mime          VARCHAR(200),
  license_tag   VARCHAR(32)  NOT NULL,
  content_hash  CHAR(64)     NOT NULL,
  etag          VARCHAR(256),
  last_modified VARCHAR(64),
  raw_path      VARCHAR(1000),
  page_count    INT,
  rev           BIGINT       NOT NULL,
  status        VARCHAR(16)  NOT NULL,
  fetched_at    TIMESTAMP    NOT NULL,
  updated_at    TIMESTAMP    NOT NULL,
  CONSTRAINT uq_document UNIQUE (source_id, external_id)
);
CREATE INDEX ix_document_rev     ON document (rev);
CREATE INDEX ix_document_product ON document (product, product_ver);
CREATE INDEX ix_document_status  ON document (status);
CREATE SEQUENCE document_rev_seq AS BIGINT START WITH 1 INCREMENT BY 1;

CREATE TABLE section (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  doc_id        BIGINT NOT NULL REFERENCES document(id),
  parent_id     BIGINT,
  ordinal       INT NOT NULL,
  level         INT NOT NULL,
  heading_path  VARCHAR(2000) NOT NULL,
  anchor        VARCHAR(512),
  page_from     INT,
  page_to       INT,
  CONSTRAINT uq_section UNIQUE (doc_id, ordinal)
);

CREATE TABLE chunk (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  doc_id        BIGINT NOT NULL REFERENCES document(id),
  section_id    BIGINT REFERENCES section(id),
  ordinal       INT NOT NULL,
  text          CLOB NOT NULL,
  token_count   INT NOT NULL,
  chunk_hash    CHAR(64) NOT NULL,
  kind          VARCHAR(16) NOT NULL,
  line_start    INT NOT NULL,
  line_end      INT NOT NULL,
  page_from     INT,
  page_to       INT,
  source_line_start INT,
  source_line_end   INT,
  presentation  CLOB,
  CONSTRAINT uq_chunk UNIQUE (doc_id, ordinal)
);
CREATE INDEX ix_chunk_hash ON chunk (chunk_hash);

-- Local assets referenced by a text source (for example AsciiDoc images).
-- The blob path is content-addressed under $KB_HOME/raw and is never resolved
-- from a request parameter directly.
CREATE TABLE document_asset (
  doc_id        BIGINT NOT NULL REFERENCES document(id),
  logical_path  VARCHAR(1000) NOT NULL,
  blob_path     VARCHAR(1000) NOT NULL,
  mime          VARCHAR(100) NOT NULL,
  size          BIGINT NOT NULL,
  description   VARCHAR(4000),
  CONSTRAINT pk_document_asset PRIMARY KEY (doc_id, logical_path)
);

CREATE TABLE embedding (
  chunk_hash    CHAR(64) NOT NULL,
  model         VARCHAR(64) NOT NULL,
  dim           INT NOT NULL,
  vector        BLOB NOT NULL,
  created_at    TIMESTAMP NOT NULL,
  CONSTRAINT uq_embedding PRIMARY KEY (chunk_hash, model)
);

CREATE TABLE index_state (
  id            INT NOT NULL PRIMARY KEY,
  derby_rev     BIGINT NOT NULL,
  lucene_gen    BIGINT NOT NULL,
  chunk_count   BIGINT NOT NULL,
  updated_at    TIMESTAMP NOT NULL
);

-- Answerability decision columns (v4, additive) let the log answer "which gate
-- decided what, for which product". NULL on rows written before the migration.
CREATE TABLE query_log (
  id                  BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  ts                  TIMESTAMP NOT NULL,
  query_text          VARCHAR(2000) NOT NULL,
  mode                VARCHAR(16) NOT NULL,
  top_doc_id          BIGINT,
  hit_count           INT,
  latency_ms          INT,
  product             VARCHAR(64),
  answerable          BOOLEAN,
  confidence          DOUBLE,
  answerability_method VARCHAR(64),
  top_chunk_id        BIGINT,
  expanded_query      VARCHAR(2000),
  top_score           DOUBLE,
  result_mode         VARCHAR(16),
  resolve_ms          INT,
  embedding_ms        INT,
  lucene_ms           INT,
  passage_rerank_ms   INT,
  cross_encoder_ms    INT,
  answerability_ms    INT,
  cache_hit           BOOLEAN,
  coalesced           BOOLEAN,
  attempts            INT
);
CREATE INDEX ix_query_log_ts ON query_log (ts);

CREATE TABLE term_alias (
  term_de       VARCHAR(200) NOT NULL,
  term_en       VARCHAR(200) NOT NULL,
  product       VARCHAR(64),
  CONSTRAINT uq_term_alias UNIQUE (term_de, term_en, product)
);

-- Skipped documents stay visible instead of silently remaining PENDING.
CREATE TABLE skipped_item (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  doc_id        BIGINT,
  source_id     BIGINT,
  external_id   VARCHAR(512),
  reason        VARCHAR(2000) NOT NULL,
  failed_at     TIMESTAMP NOT NULL,
  retry_count   INT NOT NULL DEFAULT 0,
  resolved      BOOLEAN NOT NULL DEFAULT FALSE
);

-- Web-triggered admin job history. Spring Batch remains authoritative for ingest details.
CREATE TABLE admin_job (
  id              VARCHAR(36) NOT NULL PRIMARY KEY,
  type            VARCHAR(32) NOT NULL,
  status          VARCHAR(16) NOT NULL,
  params_json     VARCHAR(4000),
  message         VARCHAR(1000),
  created_by      VARCHAR(200),
  created_at      TIMESTAMP NOT NULL,
  started_at      TIMESTAMP,
  finished_at     TIMESTAMP,
  execution_id    BIGINT,
  processed       BIGINT NOT NULL DEFAULT 0,
  total           BIGINT NOT NULL DEFAULT 0,
  unit            VARCHAR(32),
  rate_per_second DOUBLE NOT NULL DEFAULT 0,
  eta_seconds     BIGINT,
  detail          VARCHAR(2000)
);

-- Persistent metric/status snapshots (v6). One snapshot run writes all of its
-- metrics with the same captured_at; source/scope keep future adapters (junit,
-- homeassistant, per-source metrics) in the same model without new tables.
CREATE TABLE metric_snapshot (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  captured_at   TIMESTAMP NOT NULL,
  scope         VARCHAR(64) NOT NULL,
  source        VARCHAR(64) NOT NULL,
  metric        VARCHAR(128) NOT NULL,
  "value"       DOUBLE,
  text_value    VARCHAR(2000),
  unit          VARCHAR(32),
  attributes    CLOB
);
CREATE INDEX ix_metric_snapshot_lookup ON metric_snapshot (source, metric, captured_at);

-- Admin-managed per-product ranking profiles (v9). profile_json is a sparse
-- override; missing fields inherit the YAML/global defaults.
CREATE TABLE ranking_profile (
  product       VARCHAR(64) NOT NULL PRIMARY KEY,
  profile_json  CLOB NOT NULL,
  rev           BIGINT NOT NULL,
  updated_at    TIMESTAMP NOT NULL,
  updated_by    VARCHAR(128) NOT NULL
);
CREATE INDEX ix_ranking_profile_updated ON ranking_profile (updated_at);

-- Optimizer policies, runs and candidate history (v10).
CREATE TABLE optimizer_policy (
  name          VARCHAR(128) NOT NULL PRIMARY KEY,
  policy_json   CLOB NOT NULL,
  rev           BIGINT NOT NULL,
  updated_at    TIMESTAMP NOT NULL,
  updated_by    VARCHAR(128) NOT NULL
);

CREATE TABLE optimizer_run (
  id                         VARCHAR(36) NOT NULL PRIMARY KEY,
  product                    VARCHAR(64) NOT NULL,
  eval_file                  VARCHAR(256) NOT NULL,
  policy_json                CLOB NOT NULL,
  baseline_json              CLOB,
  baseline_ranking_rev       BIGINT NOT NULL DEFAULT 0,
  baseline_profile_json      CLOB,
  yaml_profile_hash          VARCHAR(64),
  status                     VARCHAR(16) NOT NULL,
  job_id                     VARCHAR(36),
  corpus_fingerprint         VARCHAR(1024),
  created_by                 VARCHAR(128) NOT NULL,
  created_at                 TIMESTAMP NOT NULL,
  started_at                 TIMESTAMP,
  finished_at                TIMESTAMP,
  recommendation_candidate_id BIGINT,
  applied_candidate_id       BIGINT,
  applied_at                 TIMESTAMP,
  applied_by                 VARCHAR(128),
  applied_rev                BIGINT,
  applied_fingerprint        VARCHAR(1024),
  discarded_at               TIMESTAMP,
  rev                        BIGINT NOT NULL DEFAULT 0
);
CREATE INDEX ix_optimizer_run_product ON optimizer_run (product, created_at);

CREATE TABLE optimizer_candidate (
  id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
  run_id        VARCHAR(36) NOT NULL,
  seq           INT NOT NULL,
  stage         VARCHAR(16) NOT NULL,
  profile_json  CLOB NOT NULL,
  metrics_json  CLOB,
  feasible      BOOLEAN NOT NULL DEFAULT FALSE,
  score         DOUBLE NOT NULL DEFAULT 0,
  note          VARCHAR(2000),
  captured_at   TIMESTAMP NOT NULL
);
CREATE INDEX ix_optimizer_candidate_run ON optimizer_candidate (run_id, seq);

-- Persisted PDF bookmarks (schema v11). Ordinal is document order, level is the
-- nesting depth; page is the 1-based resolved target page, null when unresolved.
CREATE TABLE document_outline (
  doc_id        BIGINT NOT NULL REFERENCES document(id),
  ordinal       INT NOT NULL,
  level         INT NOT NULL,
  title         VARCHAR(512) NOT NULL,
  page          INT,
  CONSTRAINT pk_document_outline PRIMARY KEY (doc_id, ordinal)
);

-- Applied schema version. DatabaseBootstrap migrates older databases and fails fast on newer ones.
CREATE TABLE schema_version (
  version       INT NOT NULL PRIMARY KEY,
  applied_at    TIMESTAMP NOT NULL,
  description   VARCHAR(500)
);

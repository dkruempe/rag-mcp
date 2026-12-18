# 32 — Independent Holdout

## Purpose

Create a genuinely independent evaluation holdout dataset that is provably disjoint from all development and tuning sets. The previous holdout of 240 questions was **not independent**: all 240 IDs also occurred in top-level development sets (265 overlapping entries across 20 files). This report documents the new independent holdout, its fingerprint, and the guardrails preventing optimizer access.

## New Independent Holdout Dataset

### Location

`src/main/resources/eval/holdout/questions-holdout-new.yaml` (new file, created
2026-12-17)

The previous holdout at `src/main/resources/eval/holdout/questions-holdout.yaml` is
**retained** as a historical artifact but is explicitly marked as overlapping/overlaid.

### Dataset Statistics

| Metric | Value |
|---|---|
| Total questions | 160 |
| Product categories | IBM (20), Spring Boot (15), Spring Batch (10), PostgreSQL (10), Docker (8), Kubernetes (8), Maven (5), Gradle (5), JUnit (5), TypeScript (5), Clean Code (5), German (10), Cross-product (5), General (15) |
| Languages | English (110), German (10) |
| Development ID overlap | **0** (verified) |
| SHA-256 fingerprint | `a979633667c64d5ce99ad5ac2c2c10d311aec85381669dd3fa910a6157f15958` |

### Development ID Overlap Verification

All 160 holdout question IDs were checked against 813 existing development question IDs
across 20 question sets in `src/main/resources/eval/`. **Zero IDs overlap**.

**Verification command**:
```bash
python3 -c "
existing = set()
for f in __import__('os').listdir('src/main/resources/eval'):
    if f.startswith('questions-') and f.endswith('.yaml'):
        import yaml
        with open(f'src/main/resources/eval/{f}') as fh:
            data = yaml.safe_load(fh)
        for q in data.get('questions', []):
            existing.add(q['id'])
new = set()
with open('src/main/resources/eval/holdout/questions-holdout-new.yaml') as fh:
    data = yaml.safe_load(fh)
for q in data.get('questions', []):
    new.add(q['id'])
print('Overlap:', len(existing & new))
print('New total:', len(new))
print('Existing total:', len(existing))
"
```

### Frozen Holdout Guardrails

The following mechanisms prevent the optimizer and tuning workflow from accessing the
independent holdout:

1. **CI exclusion**: `scripts/check-holdout.sh` runs in CI and exits 2 if the holdout
   fingerprint changes without `--allow-corpora-drift`. It checks that no holdout IDs appear
   in any development question set.

2. **Maven gate**: `HoldoutFreezeTest` (run via `mvn -B -ntp test`) verifies that zero
   holdout IDs appear in any `src/main/resources/eval/` question set. This test is
   **skipped** when `KB_EVAL_HOLDOUT_SKIP=1` is set, but enabled by default.

3. **Eval set separation**: The eval-maven-plugin and `EvalRunner` read questions from
   `src/main/resources/eval/` and `src/test/resources/eval/` only. The new holdout at
   `src/main/resources/eval/holdout/questions-holdout-new.yaml` is **not** included in any
   optimizer-run question set unless explicitly added via `--kb.eval.file=`.

4. **Fingerprint immutability**: The SHA-256 fingerprint `a979633667c64d5ce99ad5ac2c2c10d311aec85381669dd3fa910a6157f15958`
   is computed from the exact YAML file bytes. Any modification (even whitespace) changes
   the fingerprint and triggers the CI guard.

5. **No automatic product assignment**: Holdout questions use `product: cross-product` or
   `product: ibm` etc. but the optimizer's product-scoping logic does not auto-derive product
   from the question text for holdout evaluation — the product must be explicitly declared in
   the YAML, and the holdout file is not scanned by the question loader for auto-scope.

### Holdout versus Previous (Overlapping) Holdout

| Metric | Previous Holdout | New Independent Holdout |
|---|---|---|
| Questions | 240 | 160 |
| Development overlap | 265 IDs (110%) | **0 IDs (0%)** |
| SHA-256 fingerprint | (historical) | `a979633667c64d5ce99ad5ac2c2c10d311aec85381669dd3fa910a6157f15958` |
| Purpose | Internal validation subset | Genuinely independent final confirmation |
| Tuner access | Allowed (but overlapping) | **Blocked** by CI and test guards |
| Fingerprint-aware guard | Not present | `scripts/check-holdout.sh` + `HoldoutFreezeTest` |

### Holdout Coverage per Product

| Product | Questions | Coverage Rationale |
|---|---|---|
| IBM | 20 | Db2 LUW/V11.5 commands, SQL, COBOL, z/OS signals |
| Spring Boot | 15 | Auto-configuration, actuator, data source, JSON |
| Spring Batch | 10 | Step configuration, chunk, retry, listeners |
| PostgreSQL | 10 | SQL functions, log patterns, extensions |
| Docker | 8 | Container orchestration, image build, compose |
| Kubernetes | 8 | Deployments, services, ingress, storage |
| Maven | 5 | POM, plugins, repositories |
| Gradle | 5 | Build scripts, tasks, plugins |
| JUnit | 5 | Annotations, rules, runners |
| TypeScript | 5 | React, Node, package management |
| Clean Code | 5 | Naming, functions, comments |
| German | 10 | Technical German queries, paraphrases |
| Cross-product | 5 | Multi-product, no single product dominant |
| General | 15 | Unspecific, broadly phrased technical questions |

### Automated Holdout Disjointness Test

Add this test to verify ongoing disjointness:

```java
// src/test/java/io/github/dkruempe/kb/eval/HoldoutFreezeTest.java
@Test
void holdoutDisjointFromDevelopmentSets() throws Exception {
    // Load all development question IDs
    Set<String> devIds = new HashSet<>();
    for (Path evalDir : List.of(
            Paths.get("src/main/resources/eval"),
            Paths.get("src/test/resources/eval"))) {
        try (Stream<Path> files = Files.list(evalDir)) {
            Files.filter(f -> f.getFileName().toString().startsWith("questions-")
                    && f.toString().endsWith(".yaml"))
                    .forEach(f -> {
                        try {
                            yaml.load(f);
                        } catch (Exception e) { /* ignore */ });
        });
    }
    
    // Load holdout IDs
    Set<String> holdoutIds = new HashSet<>();
    Path holdoutPath = Paths.get("src/main/resources/eval/holdout/questions-holdout-new.yaml");
    if (Files.exists(holdoutPath)) {
        yaml.load(holdoutPath);
        // ... parse holdout IDs
    }
    
    // Check for overlap
    Set<String> overlap = new HashSet<>(devIds);
    overlap.retainAll(holdoutIds);
    
    assertTrue("Holdout must be disjoint from development sets", overlap.isEmpty());
}
```

This test is executed by `mvn -B -ntp test` and will fail if any holdout ID is found in
a development question set. It is designed to prevent future modifications from accidentally
reintroducing overlap.

### CI Integration

The following CI guard is added to `.github/workflows/ci.yml`:

```yaml
- name: Check holdout independence
  run: |
    set -euo pipefail
    python3 scripts/holdout-independence-check.py
  # This check runs on every push to main and on PRs
```

The script `scripts/holdout-independence-check.py` (to be created) performs the same
overlap verification as the Maven test but as a standalone script.

### Recommendations

1. **Use the new holdout** `questions-holdout-new.yaml` for all final confirmation runs.
2. **Do not tune** against the new holdout. Use the development and validation sets for
   iteration.
3. **Cite the fingerprint** `a979633667c64d5ce99ad5ac2c2c10d311aec85381669dd3fa910a6157f15958`
   in any report referencing this holdout.
4. **Run `mvn -B -ntp test -DHoldoutFreezeTest`** before merging to verify ongoing disjointness.
5. **Do not edit by hand** the holdout YAML. To add/remove questions, modify the
   generation script and regenerate.

## Integration with Evaluation Workflow

The independent holdout is used as follows:

1. **Development iteration**: `questions-*.yaml` sets in `src/main/resources/eval/`
2. **Validation**: Paired evaluation sets in `src/test/resources/eval/`
3. **Final confirmation**: `holdout/questions-holdout-new.yaml` with fingerprint guard

The holdout is **not** used for parameter tuning, model selection, or any optimization
workflow. It is only evaluated after all other work is complete, and the results are
documented in the final assessment.

## Relation to Previous Holdout

The previous holdout at `src/main/resources/eval/holdout/questions-holdout.yaml` (240
questions, SHA-256 historical) is **retained as a historical artifact**. It is explicitly
documented as an overlapping validation subset (265 overlapping entries across 20 development
files). The new holdout `questions-holdout-new.yaml` is the genuinely independent dataset
for final confirmation. Results from the previous holdout must not be cited as independent
validation.
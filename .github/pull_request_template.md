## Summary

<!-- What changes, and why? Link the issue or plan if there is one. -->

## What changed

<!-- Bullet points, one per logical change. -->

## Verification

<!-- Evidence, not claims: the command and its summary line. -->

```text
$ mvn -B -ntp verify
$ scripts/check-docs.sh && scripts/check-anchors.sh && scripts/check-eval-fixtures.sh
```

## Checklist

- [ ] `mvn -B -ntp verify` is green
- [ ] `scripts/check-docs.sh`, `scripts/check-anchors.sh` and
      `scripts/check-eval-fixtures.sh` are green (if Markdown or eval sets changed)
- [ ] No `data/`, model files, logs, crash dumps or third-party copyrighted text in the diff
- [ ] `CHANGELOG.md` updated for user-visible changes
- [ ] Ranking or retrieval changes include a measurement against the gold set
- [ ] Nothing from `.gitea/` or the `deploy` branch is part of this change

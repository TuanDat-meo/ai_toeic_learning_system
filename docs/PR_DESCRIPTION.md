# PR: Vocabulary, Question Bank, and Mock Test Administration

## Summary

Add admin workflows for managing vocabulary, the TOEIC question bank, and mock
tests, with student-facing vocabulary learning and content lifecycle support.

## Changes

- Add vocabulary administration, merge/restore operations, part-of-speech
  normalization, extraction, learning progress, and import cleanup.
- Add Question Bank administration, aggregation, duplicate handling, vocabulary
  links, and review workflows.
- Add mock-test composition and lifecycle APIs, plus administration UI.
- Extend Reading and Listening content lifecycle and related UI/API types.
- Add Flyway migrations V116–V122 and corresponding U-files under
  `backend/src/main/resources/db/rollback/`.
- Add backend integration/unit tests and frontend tests for the new workflows.

## Validation

- Backend CI command: `mvn --batch-mode --no-transfer-progress verify`
  (run locally with the repository Maven Wrapper because system Maven is not
  installed), targeting only `toeic_ai_learning_test` on PostgreSQL 16.16 with
  the `vector` extension: **456 tests, 0 failures, 0 errors, 0 skipped**.
- Frontend CI commands: `npm ci`, `npm run lint`, `npm run build`: **passed**.
  ESLint reports warnings but no errors.
- `npm ci` also reported 12 dependency advisories (7 moderate, 3 high,
  2 critical); the workflow has no dependency-audit job, and dependency
  remediation is not included in this PR.
- Additional frontend tests: `npm test`: **85 passed, 0 failed, 0 skipped**.
- Gitleaks history scan: **passed**, 453 commits scanned, no leaks found.
- Branch flow policy for `feature/vocabulary-phrase-dictionary` to `develop`:
  **passed**. The commit subject was checked against the repository policy.
- No standalone CI job validates a fresh, empty-database Flyway migration chain.

## Migration and rollback risks

- Migrations V119–V122 are consecutive and have no duplicate versions. Their
  U-files are outside `db/migration`.
- Flyway migration is forward-only for reliable data recovery: the U-files do
  not restore the original V118 data state. Use a verified database dump or
  snapshot for recovery; do not rely on U-files as a data rollback.
- Apply the migrations to a reviewed backup/copy first. Do not apply them to
  production or the development database as part of this PR.

## Known follow-ups before release

- The mock-test question response currently exposes correct answers and
  explanations before submission, and submission accepts client-provided score
  fields.
- Student Grammar reads can expose DRAFT topics and raw question answer data.
- Confirm whether imported vocabulary sets and words must be physically deleted
  or retained as soft-deleted records to preserve learner progress.
- Complete the real-data mock-test API workflow and audit-failure rollback
  integration tests before release.

## Impact to `develop`

This PR changes backend authorization and content APIs, adds schema migrations,
and introduces frontend administration workflows. Review migration behavior,
role access, and the known answer-exposure issues before merging. It is not a
production-release approval.

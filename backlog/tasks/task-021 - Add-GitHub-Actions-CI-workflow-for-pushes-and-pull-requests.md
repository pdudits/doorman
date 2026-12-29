---
id: TASK-021
title: Add GitHub Actions CI workflow for pushes and pull requests
status: Done
assignee:
  - '@pdudits'
created_date: '2026-12-29T15:06:20Z'
updated_date: '2026-12-29T16:09:58Z'
field_updated_at:
  status: '2026-12-29T15:06:43.013Z'
  assignee: '2026-12-29T15:06:31.928Z'
  content: '2026-12-29T16:09:58.389Z'
labels:
  - ci
  - github-actions
  - testing
dependencies: []
modified_files:
  - .github/workflows/ci.yml
  - README.md
priority: high
type: chore
ordinal: 20000
workflow_history:
  - at: '2026-12-29T15:06:20Z'
    status: To Do
  - at: '2026-12-29T15:06:31Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T15:06:42Z'
    checked: {ac: [1, 2, 3, 4, 5, 6], dod: [1, 2, 3]}
  - at: '2026-12-29T15:06:43Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
The repository has no CI workflow, so builds/tests only run locally. Add a GitHub Actions workflow that runs the full Maven verification (unit tests, all integration/E2E tests using the k3s Testcontainers backend, and the blackbox deployed-Doorman test) for pushes to the default branch and pull requests.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 Workflow file .github/workflows/ci.yml triggers on push to main and master and on pull_request
- [x] #2 Uses JDK 21 and caches Maven dependencies
- [x] #3 Runs full mvn verify -Pk3s suite (unit + all IT/E2E classes)
- [x] #4 Runs blackbox mvn verify -Pblackbox -Pk3s suite
- [x] #5 No repository secrets required; minimal read-only permissions
- [x] #6 Workflow YAML is syntactically valid and README documents CI
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered, or rejected with explanation
- [x] #2 Code is compiling and unit test verifies its relevant functionality
- [x] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Add .github/workflows/ci.yml with push (main/master) and pull_request triggers, concurrency, minimal permissions, JDK 21 + Maven cache.
2. Run full verify with k3s backend and blackbox deployed-Doorman suite as separate jobs.
3. Document CI in README and validate YAML locally.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Added .github/workflows/ci.yml with push (main/master) and pull_request triggers, concurrency cancellation, contents: read permissions, JDK 21 Temurin + Maven cache, and two jobs: verify-k3s (mvn -B verify -Pk3s) and blackbox-k3s (mvn -B verify -Pblackbox -Pk3s). Documented CI badge and workflow behavior in README. YAML validated locally.

CI initially failed on GitHub ubuntu-latest Docker Engine 29 because Testcontainers 1.21.3 negotiated Docker API 1.32. Upgraded org.testcontainers:k3s to 1.21.4 (9c45db6), then hardened k3s Testcontainers startup timeout/attempts and updated actions to checkout@v5/setup-java@v5 (64b82d2). Final CI run 52558833716 is green: Unit and integration tests (k3s) 8m02s, Blackbox deployed Doorman E2E (k3s) 2m06s.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Added GitHub Actions CI workflow triggering on pushes to main/master and pull requests, with JDK 21, Maven cache, minimal read-only permissions, concurrency cancellation, full k3s verify suite job, and blackbox deployed-Doorman E2E job. Added CI badge and docs to README. Workflow YAML validated locally.
<!-- SECTION:FINAL_SUMMARY:END -->

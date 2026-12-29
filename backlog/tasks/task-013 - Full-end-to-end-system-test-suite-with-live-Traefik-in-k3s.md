---
id: TASK-013
title: Full end-to-end system test suite with live Traefik in k3s
status: Done
assignee: []
created_date: '2026-03-13T23:37:00Z'
updated_date: '2026-12-29T16:09:58Z'
field_updated_at:
  content: '2026-12-29T16:09:58.560Z'
  status: '2026-12-29T16:09:58.617Z'
labels:
  - system-test
  - e2e
  - traefik
  - k3s
milestone: m-0
dependencies: []
priority: high
ordinal: 5000
workflow_history:
  - at: '2026-12-29T16:09:58Z'
    checked: {ac: [1, 2, 3, 4, 5], dod: [1, 2, 3, 4, 5]}
  - at: '2026-12-29T16:09:58Z'
    from: To Do
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Run all Doorman components in-process against a real k3s Testcontainers cluster with Traefik as ingress controller. Validates the complete flow end-to-end: idle scraping → scale-down → endpoint registration → request holding → scale-up → 307 redirect → client follows redirect to real service.

**Key technical constraints:**
- k3s ships Traefik by default; ports need to be exposed from the container for tests to reach it
- Traefik Prometheus metrics are not enabled by default; requires HelmChartConfig in kube-system
- Doorman proxy runs in the test JVM (outside k3s); Traefik must be able to route to it via Docker host IP

**Also includes two prerequisite fixes/features before E2E tests can be written:**
- Fix state machine gap: ScaledDown → Running direct transition on manual scale-up
- New feature: reset idle timer when a new deployment rollout is detected
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 All E2E scenarios in subtasks pass reliably in CI
- [x] #2 Traefik routes real HTTP traffic through to backend services in k3s
- [x] #3 Doorman proxy (in-process) successfully receives traffic from Traefik via Docker host IP
- [x] #4 Idle detection works with real Traefik Prometheus metrics
- [x] #5 All happy-path and edge-case E2E scenarios implemented and green
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered
- [x] #2 or rejected with explanation
- [x] #3 Code is compiling and unit test verifies its relevant functionality
- [x] #4 An integration test is written
- [x] #5 or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
All eight subtasks are complete. Full regression on podman-kind passed: DOCKER_HOST=unix://<podman socket> mvn verify -Ppodman-kind — 152 unit tests and 21 IT tests across 12 IT classes green (including TraefikSmokeIT, DoormanHarnessIT, HappyPathE2EIT, RestartWhileDownE2EIT, EdgeCasesE2EIT, ScaleUpTimeoutE2EIT). Remaining parent criterion #1 mentions CI; no CI workflow exists yet, so parent left open pending CI setup.

GitHub Actions CI is now configured and green: run 52558833716 passed both full verify -Pk3s (8m02s) and blackbox -Pblackbox -Pk3s (2m06s) on push to main.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
All E2E subtasks completed and green in CI. Full Maven verify -Pk3s (unit + 21 IT tests across 12 classes) and blackbox deployed-Doorman E2E both pass on GitHub Actions (run 52558833716) as well as locally on Docker/Podman backends.
<!-- SECTION:FINAL_SUMMARY:END -->

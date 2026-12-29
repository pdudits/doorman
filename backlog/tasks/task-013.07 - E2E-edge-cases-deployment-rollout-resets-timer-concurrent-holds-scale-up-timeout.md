---
id: TASK-013.07
title: >-
  E2E edge cases: deployment rollout resets timer, concurrent holds, scale-up
  timeout
status: Done
assignee: []
created_date: '2026-03-13T23:40:00Z'
updated_date: '2026-12-29T12:24:55Z'
field_updated_at:
  content: '2026-12-29T12:24:55.852Z'
  status: '2026-12-29T12:24:55.912Z'
labels:
  - e2e
  - system-test
milestone: m-0
dependencies:
  - TASK-013.03
  - TASK-013.05
modified_files:
  - src/main/java/io/zeromagic/doorman/traffic/IdleDetector.java
  - src/main/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistry.java
  - src/test/java/io/zeromagic/doorman/traffic/IdleDetectorTest.java
  - src/test/java/io/zeromagic/doorman/cluster/DoormanSystemHarness.java
  - src/test/java/io/zeromagic/doorman/cluster/KubernetesTestFixture.java
  - src/test/java/io/zeromagic/doorman/cluster/TestClusterExtension.java
  - src/test/java/io/zeromagic/doorman/cluster/HttpRequestRetry.java
  - src/test/java/io/zeromagic/doorman/e2e/EdgeCasesE2EIT.java
  - src/test/java/io/zeromagic/doorman/e2e/ScaleUpTimeoutE2EIT.java
parent_task_id: TASK-013
priority: high
ordinal: 9000
workflow_history:
  - at: '2026-12-29T12:24:55Z'
    checked: {ac: [1, 2, 3, 4], dod: [1, 2, 3, 4, 5]}
  - at: '2026-12-29T12:24:55Z'
    from: To Do
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
E2E tests for edge cases that complement the happy path.

**Scenario A — New deployment resets idle timer (requires TASK-013.03):**
1. Create service with 5s idle timeout
2. Wait 4s (near timeout boundary) then apply a new Deployment image (increments generation)
3. Verify scale-down does NOT happen during rollout
4. Wait for rollout to complete (observedGeneration == generation)
5. Wait another 5s with no traffic — verify scale-down happens now

**Scenario B — Concurrent requests all get 307:**
1. Scale service to 0 (ScaledDown)
2. Fire N concurrent HTTP requests to Traefik (e.g., N = 10, via virtual threads)
3. All requests held simultaneously
4. Trigger deployment ready event
5. Assert all N responses are HTTP 307 with correct Location

**Scenario C — Scale-up timeout returns 503 to all held requests:**
1. Scale service to 0 (ScaledDown)
2. Configure harness with very short scaleUpTimeout (e.g., 500ms)
3. Send request — held
4. Do NOT complete the deployment ready event within timeout
5. Assert HTTP 503

**Key files:**
- new `src/test/java/io/zeromagic/doorman/e2e/EdgeCasesE2EIT.java`
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 New deployment rollout resets idle timer (no scale-down during rollout)
- [x] #2 After rollout completes, idle detection resumes and can trigger scale-down normally
- [x] #3 N concurrent requests while ScaledDown all receive 307 (not partial failures)
- [x] #4 When scale-up timeout expires, all held requests receive 503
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
Implemented deployment rollout tracking in IdleDetector (DeploymentEvents): rollout in progress blocks scale-down and resets idle state; rollout convergence restarts idle timer. Added byDeploymentName lookup to ScaledApplicationRegistry and unit tests for rollout reset/block and steady-state non-reset.
Added EdgeCasesE2EIT (rollout resets idle timer / no scale-down during rollout; 10 concurrent requests while ScaledDown all get 307) and ScaleUpTimeoutE2EIT (3 concurrent held requests with 500ms scale-up timeout all get Doorman 503 Service Unavailable). Added harness scaleUpTimeout constructor and HTTP response-predicate retry helper.
Verified on podman-kind: mvn verify -Ppodman-kind -Dit.test=EdgeCasesE2EIT,ScaleUpTimeoutE2EIT passed (145 unit tests + 3 IT tests).
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Added deployment-rollout-aware idle tracking (blocks scale-down during rollout and restarts idle timer after convergence) with unit coverage. Added E2E coverage for rollout timer reset, 10 concurrent held requests all returning 307, and scale-up timeout returning Doorman 503 Service Unavailable to all held requests. Verified on podman-kind: 145 unit tests and 3 E2E tests pass.
<!-- SECTION:FINAL_SUMMARY:END -->

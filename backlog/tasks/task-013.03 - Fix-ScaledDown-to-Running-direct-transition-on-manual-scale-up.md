---
id: TASK-013.03
title: 'Fix: ScaledDown to Running direct transition on manual scale-up'
status: Done
assignee:
  - '@pdudits'
created_date: '2026-03-13T23:38:00Z'
updated_date: '2026-12-29T12:06:46Z'
field_updated_at:
  status: '2026-12-29T12:06:15.876Z'
  assignee: '2026-12-29T11:48:29.913Z'
  content: '2026-12-29T12:06:46.223Z'
labels:
  - bug
  - scaling
  - state-machine
milestone: m-0
dependencies: []
modified_files:
  - src/main/java/io/zeromagic/doorman/scaling/ScaledApplication.java
  - src/main/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistry.java
  - src/test/java/io/zeromagic/doorman/scaling/ScaledApplicationTest.java
  - >-
    src/test/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistryTest.java
  - src/test/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistryIT.java
  - src/test/java/io/zeromagic/doorman/proxy/EndpointRegistrarIT.java
parent_task_id: TASK-013
priority: high
ordinal: 6000
workflow_history:
  - at: '2026-12-29T11:48:29Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T12:06:15Z'
    checked: {ac: [1, 2, 3, 4, 5, 6, 7], dod: [1, 2, 3, 4, 5]}
  - at: '2026-12-29T12:06:15Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Fix a state machine gap: when `onDeploymentChanged` fires with `readyReplicas >= 1` and Doorman is in `ScaledDown` state (no pending `awaitReady` call — e.g. manual scale-up or Doorman restart), `confirmRunning()` currently returns false and the state stays `ScaledDown`.

**The bug**: The next incoming proxy request calls `awaitReady()` on what should be a Running service, transitions `ScaledDown → ScalingUp`, and issues `scaleUp()` on an already-running deployment. This is incorrect.

**Root cause**: `ScaledApplication.confirmRunning()` only handles `ScalingUp → Running`. `ScaledDown` is not handled.

**Fix**: Extend `confirmRunning()` to also transition `ScaledDown → Running`:

```java
next = switch (old) {
    case ServiceState.ScalingUp ignored -> new ServiceState.Running();
    case ServiceState.ScaledDown ignored -> new ServiceState.Running();  // add this
    default -> old;
};
// ...
if (old instanceof ServiceState.ScalingUp(var future)) {
    future.complete(null);
    return true;
}
if (old instanceof ServiceState.ScaledDown) {
    return true;  // no future to complete, state transitioned
}
return false;
```

`onDeploymentChanged` already calls `registrar.deregister()` before `confirmRunning()` — ordering is preserved.

**Unit tests to add in `ScaledApplicationRegistryTest`:**
- `onDeploymentReady_whenScaledDown_transitionsToRunning` — deployment ready event with no prior awaitReady call; verify subsequent awaitReady returns completed future
- `onDeploymentReady_whenScaledDown_patches_status` — verify patchStatus called with Running phase

**Key files:**
- `src/main/java/io/zeromagic/doorman/scaling/ScaledApplication.java` — extend `confirmRunning()`
- `src/test/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistryTest.java` — 2 new tests
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 When onDeploymentChanged fires with readyReplicas >= 1 and state is ScaledDown, state transitions to Running
- [x] #2 confirmRunning() returns true for both ScalingUp and ScaledDown inputs
- [x] #3 No CompletableFuture is completed when transitioning from ScaledDown (no future exists)
- [x] #4 Existing ScalingUp → Running behavior unchanged
- [x] #5 Deregister is still called before state transition in onDeploymentChanged
- [x] #6 New unit tests added for the ScaledDown → Running path
- [x] #7 Integration test covers manual deployment scale-up while ScaledDown transitioning to Running and the next request does not re-trigger scale-up
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered
- [x] #2 or rejected with explanation
- [x] #3 Code is compiling and unit test verifies its relevant functionality
- [x] #4 An integration test is written
- [x] #5 or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Extend ScaledApplication.confirmRunning() to handle ScaledDown -> Running without completing the old future.
2. Update ScaledApplicationRegistry.onDeploymentChanged() to handle ready deployment events from ScaledDown as well as ScalingUp, deregistering before confirmRunning and patching status.
3. Add unit tests for confirmRunning ScaledDown behavior, registry transition/side effects, and deregister-before-transition ordering.
4. Add integration test in ScaledApplicationRegistryIT covering manual deployment scale-up from ScaledDown, real status patch to Running, deregistration, and next awaitReady not triggering scaleUp.
5. Run unit tests and IT against k3s; record results and finalize task.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Confirmed during TASK-020 review that this bug is still present: ScaledApplicationRegistry.onDeploymentChanged only calls confirmRunning() when current state is ScalingUp, so a deployment becoming ready while ScaledDown (manual scale-up or Doorman restart) leaves the state ScaledDown. Keep this task open and add integration coverage in addition to unit tests.

Implemented ScaledDown → Running in ScaledApplication.confirmRunning() without completing the abandoned ScaledDown future, and updated ScaledApplicationRegistry.onDeploymentChanged() to handle ready deployment events from both ScalingUp and ScaledDown, deregistering before confirmRunning and patching status.
Added unit tests: confirmRunning ScaledDown path, registry ScaledDown→Running transition/status patch/no scaleUp on next awaitReady, and deregister-before-future-completion ordering. mvn test: 143 tests green (ScaledApplicationTest 20, ScaledApplicationRegistryTest 27).
Added integration coverage in ScaledApplicationRegistryIT (manual scale-up from ScaledDown with real API status patch to Running, deregistration, and next awaitReady returning completed without scaleUp): passed on k3s (2 IT tests).
Full podman-kind verify exposed a pre-existing race in EndpointRegistrarIT setup (Service created before Kubernetes controller created classic Endpoints); stabilized setup by waiting for Endpoints creation and verified EndpointRegistrarIT passes on podman-kind.

Full Podman verification completed after EndpointRegistrarIT flake fix: DOCKER_HOST=unix://<podman socket> mvn verify -Ppodman-kind — 143 unit tests and 16 IT tests green.

Committed TASK-013.03 fix as de6fa8e and EndpointRegistrarIT stabilization as 7e88c67. Full mvn verify -Ppodman-kind green: 143 unit tests + 16 IT tests.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Fixed ScaledDown → Running direct transition on manual scale-up/deployment ready event: ScaledApplication.confirmRunning() now handles ScaledDown without completing the abandoned future; ScaledApplicationRegistry.onDeploymentChanged() handles ready events for ScalingUp and ScaledDown, deregisters before transitioning, and patches status to Running. Added unit tests for confirmRunning and registry transitions/ordering plus integration test in ScaledApplicationRegistryIT verifying real API status patch, deregistration, and that next awaitReady returns completed without scaleUp. Verified mvn test (143 tests), targeted k3s IT, and full mvn verify -Ppodman-kind (143 unit + 16 IT tests) green.
<!-- SECTION:FINAL_SUMMARY:END -->

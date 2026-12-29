---
id: TASK-013.03
title: 'Fix: ScaledDown to Running direct transition on manual scale-up'
status: To Do
assignee: []
created_date: '2026-03-13T23:38:00Z'
updated_date: '2026-12-29T11:39:17Z'
field_updated_at:
  content: '2026-12-29T11:39:17.483Z'
labels:
  - bug
  - scaling
  - state-machine
milestone: m-0
dependencies: []
parent_task_id: TASK-013
priority: high
ordinal: 6000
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
- [ ] #1 When onDeploymentChanged fires with readyReplicas >= 1 and state is ScaledDown, state transitions to Running
- [ ] #2 confirmRunning() returns true for both ScalingUp and ScaledDown inputs
- [ ] #3 No CompletableFuture is completed when transitioning from ScaledDown (no future exists)
- [ ] #4 Existing ScalingUp → Running behavior unchanged
- [ ] #5 Deregister is still called before state transition in onDeploymentChanged
- [ ] #6 New unit tests added for the ScaledDown → Running path
- [ ] #7 Integration test covers manual deployment scale-up while ScaledDown transitioning to Running and the next request does not re-trigger scale-up
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [ ] #1 All aceptance criteria covered
- [ ] #2 or rejected with explanation
- [ ] #3 Code is compiling and unit test verifies its relevant functionality
- [ ] #4 An integration test is written
- [ ] #5 or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Confirmed during TASK-020 review that this bug is still present: ScaledApplicationRegistry.onDeploymentChanged only calls confirmRunning() when current state is ScalingUp, so a deployment becoming ready while ScaledDown (manual scale-up or Doorman restart) leaves the state ScaledDown. Keep this task open and add integration coverage in addition to unit tests.
<!-- SECTION:NOTES:END -->

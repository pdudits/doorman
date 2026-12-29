---
id: TASK-012
title: Emit Kubernetes Events on ScalingPolicy state transitions
status: Done
assignee:
  - '@pdudits'
created_date: '2026-03-12T14:41:00Z'
updated_date: '2026-12-29T15:06:07Z'
field_updated_at:
  status: '2026-12-29T15:06:07.576Z'
  assignee: '2026-12-29T15:04:07.925Z'
  content: '2026-12-29T15:06:07.514Z'
labels:
  - kubernetes
  - observability
milestone: m-0
dependencies: []
modified_files:
  - >-
    src/main/java/io/zeromagic/doorman/kubernetes/ScalingPolicyEventRecorder.java
  - src/main/java/io/zeromagic/doorman/kubernetes/KubernetesFacade.java
  - src/main/java/io/zeromagic/doorman/kubernetes/KubernetesClientFacade.java
  - src/main/java/io/zeromagic/doorman/scaling/ScaledApplication.java
  - src/main/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistry.java
  - src/test/java/io/zeromagic/doorman/kubernetes/TestKubernetesFacade.java
  - >-
    src/test/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistryTest.java
  - src/test/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistryIT.java
  - deploy/rbac.yaml
priority: low
ordinal: 4000
workflow_history:
  - at: '2026-12-29T15:04:07Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T15:06:07Z'
    checked: {ac: [1, 2, 3, 4], dod: [1, 2, 3, 4, 5]}
  - at: '2026-12-29T15:06:07Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
When ScaledApplicationRegistry transitions a ScaledApplication to a new ServiceState, emit a Kubernetes Event resource on the corresponding ScalingPolicy CR (type Normal/Warning, reason e.g. "ScaledDown", "ScalingUp", "Ready"). This makes state history visible in `kubectl describe scalingpolicy`. Currently the only output is CRD status phase + logs.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 Kubernetes Event is emitted on every ServiceState transition for the owning ScalingPolicy
- [x] #2 Event reason matches the new state name (e.g. ScaledDown, ScalingUp, Running, Stopped)
- [x] #3 Events are visible via kubectl describe scalingpolicy <name>
- [x] #4 Event emission failure does not break the state transition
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
1. Add ScalingPolicyEventRecorder contract (extended by KubernetesFacade), implement Kubernetes Event creation in KubernetesClientFacade with involvedObject referencing the ScalingPolicy CR, and add events RBAC permission.
2. Inject event recorder into ScaledApplicationRegistry and emit Normal events on every ServiceState transition (initial registration, ScalingDown, ScaledDown, ScalingUp, Running) with reason matching new state; isolate failures.
3. Add unit tests for event reasons on transitions and failure isolation, plus integration test verifying real Kubernetes Events reference the ScalingPolicy so kubectl describe shows them.
4. Run unit and integration tests on podman-kind; finalize task.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Added ScalingPolicyEventRecorder contract implemented by KubernetesClientFacade, which creates core/v1 Event resources with involvedObject referencing the ScalingPolicy CR (apiVersion/kind/name/namespace/uid) and source component doorman. Added events create/patch/update RBAC.
ScaledApplicationRegistry now records a Normal event on every state transition (initial registration, ScalingDown, ScaledDown, ScalingUp, Running) with reason equal to the new state name; failures are caught and logged without interrupting transitions. Added policy UID to Snapshot for involvedObject resolution.
Added unit tests (transition event sequence/reasons, event failure isolation) and integration test in ScaledApplicationRegistryIT verifying emitted cluster Events reference the ScalingPolicy and have expected fields. Verified on podman-kind: 154 unit tests + 3 IT tests pass.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Emit Kubernetes Events on every ScalingPolicy state transition with reason matching the new state and involvedObject referencing the ScalingPolicy CR, plus events RBAC. Event emission failures are isolated. Unit tests verify transition reasons and failure isolation; integration test verifies real cluster Events reference the policy correctly. Verified 154 unit tests and ScaledApplicationRegistryIT on podman-kind.
<!-- SECTION:FINAL_SUMMARY:END -->

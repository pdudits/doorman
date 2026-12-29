---
id: TASK-013.06
title: 'E2E: Doorman restart while service is scaled down'
status: Done
assignee:
  - '@pdudits'
created_date: '2026-03-13T23:40:00Z'
updated_date: '2026-12-29T12:14:49Z'
field_updated_at:
  status: '2026-12-29T12:14:49.086Z'
  assignee: '2026-12-29T12:06:46.335Z'
  content: '2026-12-29T12:14:49.028Z'
labels:
  - e2e
  - system-test
milestone: m-0
dependencies:
  - TASK-013.05
modified_files:
  - src/test/java/io/zeromagic/doorman/cluster/DoormanSystemHarness.java
  - src/test/java/io/zeromagic/doorman/e2e/RestartWhileDownE2EIT.java
  - src/main/java/io/zeromagic/doorman/kubernetes/KubernetesClientFacade.java
parent_task_id: TASK-013
priority: high
ordinal: 8000
workflow_history:
  - at: '2026-12-29T12:06:46Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T12:14:48Z'
    checked: {ac: [1, 2, 3], dod: [1, 2, 3, 4, 5]}
  - at: '2026-12-29T12:14:49Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Verify Doorman recovers correctly after a restart while a service is scaled down.

**Test flow:**
1. Scale a service down via DoormanSystemHarness (idle timeout or manual)
2. Verify ScaledDown state, Doorman endpoint registered
3. Stop DoormanSystemHarness (stop informers, proxy, idle detector)
4. Restart DoormanSystemHarness (new instance, same k3s cluster)
5. Verify new instance re-registers Doorman endpoint (registry reads existing ScaledDown status from k3s on startup and calls register())
6. Send request to Traefik — routes to Doorman (re-registered)
7. Trigger scale-up, assert 307 redirect

**Key behavior under test**: On startup, `ScaledApplicationRegistry.onAdded()` for a policy in `ScaledDown` phase must call `registrar.register()` to re-establish the endpoint.

**Key files:**
- new `src/test/java/io/zeromagic/doorman/e2e/RestartWhileDownE2EIT.java`
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 After harness restart, Doorman re-registers its endpoint in k3s
- [x] #2 Request sent after restart is held and gets 307 after scale-up
- [x] #3 ScalingPolicy status reflects correct phases throughout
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
1. Extend DoormanSystemHarness with stop/start/restart of in-process Doorman BeanScope without tearing down the shared test cluster, using a new free proxy port on restart.
2. Add RestartWhileDownE2EIT that scales service down, stops Doorman, restarts a fresh Doorman instance against the same cluster, asserts endpoint slice is re-registered with the new proxy port, sends a request through Traefik that triggers scale-up and receives 307, then confirms Running and follow-up echo access.
3. Run unit tests and new E2E on podman-kind; finalize task.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Implemented restartDoorman()/start/stop lifecycle in DoormanSystemHarness (new free proxy port per start, same cluster/namespace).
Added RestartWhileDownE2EIT covering scale-down, endpoint registration, in-process restart, endpoint re-registration with new proxy port, held request after restart returning 307, status Running, and redirect target echo 200.
Fixed KubernetesClientFacade.addEndpointSlice to preserve Service port names when all existing slices have no ports (restart while scaled down), preventing Traefik 503 no available server.
Verified on podman-kind: mvn verify -Ppodman-kind -Dit.test=RestartWhileDownE2EIT passed; 143 unit tests green.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Added restartable in-process Doorman harness lifecycle and RestartWhileDownE2EIT verifying recovery after Doorman restarts while a service is scaled down: endpoint slice re-registration uses the new proxy port, the next request is held and returns 307, status returns to Running, and the redirect target serves echo. Fixed EndpointSlice port-name fallback from Service ports for the all-pods-gone case. Verified on podman-kind (E2E passed; mvn test 143 green).
<!-- SECTION:FINAL_SUMMARY:END -->

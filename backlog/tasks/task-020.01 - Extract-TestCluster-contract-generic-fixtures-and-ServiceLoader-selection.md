---
id: TASK-020.01
title: Extract TestCluster contract, generic fixtures and ServiceLoader selection
status: Done
assignee:
  - '@pdudits'
created_date: '2026-12-29T09:46:16Z'
updated_date: '2026-12-29T10:25:24Z'
field_updated_at:
  status: '2026-12-29T09:50:20.397Z'
  assignee: '2026-12-29T09:46:29.427Z'
  content: '2026-12-29T10:25:24.019Z'
labels:
  - testing
  - infrastructure
  - refactoring
dependencies: []
modified_files:
  - src/test/java/io/zeromagic/doorman/cluster/TestCluster.java
  - src/test/java/io/zeromagic/doorman/cluster/TestClusterFactory.java
  - src/test/java/io/zeromagic/doorman/cluster/TestClusters.java
  - src/test/java/io/zeromagic/doorman/cluster/AbstractTestCluster.java
  - src/test/java/io/zeromagic/doorman/cluster/KubernetesTestFixture.java
  - src/test/java/io/zeromagic/doorman/cluster/TestClusterExtension.java
  - src/test/java/io/zeromagic/doorman/cluster/DoormanSystemHarness.java
  - src/test/java/io/zeromagic/doorman/cluster/DeployedDoormanExtension.java
  - src/test/java/io/zeromagic/doorman/cluster/TestClustersTest.java
  - src/test/java/io/zeromagic/doorman/k3s/K3sTestCluster.java
  - src/test/java/io/zeromagic/doorman/k3s/K3sTestClusterFactory.java
  - >-
    src/test/resources/META-INF/services/io.zeromagic.doorman.cluster.TestClusterFactory
  - >-
    src/test/java/io/zeromagic/doorman/kubernetes/KubernetesClientFacadeAccessor.java
  - src/test/java/io/zeromagic/doorman/DoormanClusterSetup.java
  - src/test/java/io/zeromagic/doorman/ManualInClusterExtension.java
  - src/test/java/io/zeromagic/doorman/e2e/HappyPathE2EIT.java
  - src/test/java/io/zeromagic/doorman/e2e/DeployedHappyPathE2EIT.java
  - src/test/java/io/zeromagic/doorman/k3s/TraefikSmokeIT.java
  - src/test/java/io/zeromagic/doorman/k3s/DoormanHarnessIT.java
  - src/test/java/io/zeromagic/doorman/proxy/EndpointRegistrarIT.java
  - src/test/java/io/zeromagic/doorman/scaling/DeploymentScalerIT.java
  - src/test/java/io/zeromagic/doorman/scaling/ScaledApplicationRegistryIT.java
  - src/test/java/io/zeromagic/doorman/traffic/IdleDetectorIT.java
  - src/test/java/io/zeromagic/doorman/traffic/TraefikServiceNameResolverIT.java
parent_task_id: TASK-020
priority: high
type: feature
ordinal: 16000
workflow_history:
  - at: '2026-12-29T09:46:16Z'
    status: To Do
  - at: '2026-12-29T09:46:29Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T09:50:20Z'
    checked: {ac: [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11], dod: [1, 2, 3]}
  - at: '2026-12-29T09:50:20Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Create the provider-neutral test cluster infrastructure that existing integration tests will use regardless of runtime.

The current k3s extension mixes cluster lifecycle, cluster-agnostic Kubernetes resource helpers, and k3s-specific port/exec operations. Split those responsibilities, add the ServiceLoader factory contract with `boolean providesName(String name)` and `TestCluster providerCluster(String name)`, and select the backend from a system property/environment variable. Refactor the current k3s Testcontainers implementation into the first provider so existing tests keep working.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 TestCluster contract exposes namespace, Kubernetes client/config/facade, cluster-reachable host address, Traefik HTTP/metrics endpoints, image import and lifecycle
- [x] #2 TestClusterFactory defines boolean providesName(String name) and TestCluster providerCluster(String name)
- [x] #3 Factories are registered and discovered via META-INF/services ServiceLoader
- [x] #4 Unknown backend names fail with an actionable message listing registered factories
- [x] #5 Backend name resolves from system property doorman.test.cluster, then env DOORMAN_TEST_CLUSTER, then default k3s
- [x] #6 Cluster-agnostic Kubernetes resource/await helpers live in a reusable fixture independent of Testcontainers
- [x] #7 TestClusterExtension is the single JUnit extension used by integration tests
- [x] #8 DoormanSystemHarness and deployed-Doorman extension accept the generic cluster extension
- [x] #9 k3s backend preserves v1.36.0-k3s1 image, Traefik metrics HelmChartConfig and mapped ports
- [x] #10 Unit tests cover backend name resolution and ServiceLoader selection/failure
- [x] #11 mvn test passes
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered, or rejected with explanation
- [x] #2 Code is compiling and unit test verifies its relevant functionality
- [x] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Add cluster package contracts: TestCluster, TestClusterFactory, AbstractTestCluster, TestClusters selector, TestClusterExtension.
2. Extract cluster-agnostic KubernetesTestFixture helpers from K3sClusterExtension and DoormanSystemHarness.
3. Refactor k3s Testcontainers implementation into k3s backend with factory registered via ServiceLoader; keep Traefik metrics setup and host address resolution.
4. Migrate DoormanSystemHarness and DeployedDoormanExtension to generic TestClusterExtension; update existing IT/E2E classes to use TestClusterExtension.
5. Add unit tests for backend selection/name resolution and ServiceLoader factory contract.
6. Run mvn test and verify compilation of tests.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Implemented provider-neutral TestCluster contract, TestClusterFactory ServiceLoader contract, TestClusters selection (doorman.test.cluster -> DOORMAN_TEST_CLUSTER -> k3s default), TestClusterExtension, KubernetesTestFixture, and generic DoormanSystemHarness/DeployedDoormanExtension.
Refactored Testcontainers k3s into K3sTestCluster/F K3sTestClusterFactory preserving v1.36.0-k3s1, Traefik HelmChartConfig and mapped ports; migrated all existing IT/E2E classes to TestClusterExtension.
Added TestClustersTest (5 tests) covering name resolution, ServiceLoader discovery, provider creation and unknown-backend error. mvn test passes: 138 tests, 0 failures/errors.

Post-verification fix: DoormanSystemHarness now extends TestClusterExtension so the cluster lifecycle and in-process harness share one extension (JUnit static @RegisterExtension ordering caused Harness.beforeAll to run before cluster start). Docker k3s full suite re-run green: 139 unit tests + all 8 IT classes (15 IT tests).
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Extracted provider-neutral test cluster infrastructure under io.zeromagic.doorman.cluster: TestCluster, TestClusterFactory (providesName/providerCluster), ServiceLoader-selected TestClusters, TestClusterExtension, KubernetesTestFixture, generic DoormanSystemHarness and DeployedDoormanExtension. Existing Testcontainers k3s behavior is preserved as the k3s backend (v1.36.0-k3s1, HelmChartConfig metrics, mapped ports) and all existing integration/E2E tests now depend only on TestClusterExtension. Unit tests cover property/env/default resolution, ServiceLoader discovery/creation for all built-in backend names, and unknown-backend failure. Verified mvn test: 138 tests, 0 failures/errors.
<!-- SECTION:FINAL_SUMMARY:END -->

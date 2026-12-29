---
id: TASK-020
title: Pluggable test cluster backends for provider-agnostic integration tests
status: Done
assignee:
  - '@pdudits'
created_date: '2026-12-29T09:46:13Z'
updated_date: '2026-12-29T10:42:14Z'
field_updated_at:
  status: '2026-12-29T10:25:24.205Z'
  assignee: '2026-12-29T09:50:41.653Z'
  content: '2026-12-29T10:42:14.770Z'
labels:
  - testing
  - infrastructure
  - kubernetes
dependencies: []
modified_files:
  - README.md
  - pom.xml
priority: high
type: feature
ordinal: 15000
workflow_history:
  - at: '2026-12-29T09:46:13Z'
    status: To Do
  - at: '2026-12-29T09:50:41Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T10:25:24Z'
    checked: {ac: [1, 2, 3, 4, 5, 6, 7], dod: [1, 2, 3]}
  - at: '2026-12-29T10:25:24Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Doorman's integration and system tests are hardcoded to a k3s Testcontainers cluster (`K3sClusterExtension`, `TraefikK3sExtension`, `DoormanSystemHarness`). On the Podman-first development machine all 8 IT classes fail at container startup because Podman rejects `host.testcontainers.internal` host-gateway handling, and k3s-in-a-container is a poor fit there anyway.

Mocks/fake Kubernetes clients are intentionally rejected: the tests need real Kubernetes API, scheduler, networking and Traefik behavior. Instead, decouple cluster lifecycle and networking from the tests behind a provider-neutral `TestCluster` contract, with ServiceLoader-discovered factories selected by system property or environment variable. Backend names should be readable strategies such as `k3s`, `kubeconfig`, `kind`, `podman-kind`.

Provider-specific Traefik setup stays inside each backend; the test JVM receives Traefik HTTP/metrics access through the contract. In-process Doorman tests obtain a cluster-reachable host address from the backend (with an environment/system-property override for external clusters).
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 Tests depend on a provider-neutral TestCluster contract instead of k3s/Testcontainers types
- [x] #2 Backend selection is controlled by system property or environment variable
- [x] #3 Backends are discovered via ServiceLoader factories
- [x] #4 k3s, kubeconfig, kind and podman-kind strategies are available
- [x] #5 Existing integration and E2E tests run against the selected backend
- [x] #6 Backend selection and factory contract are covered by unit tests
- [x] #7 README documents backend selection and prerequisites
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered, or rejected with explanation
- [x] #2 Code is compiling and unit test verifies its relevant functionality
- [x] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Extract provider-neutral TestCluster contract, KubernetesTestFixture, TestClusterExtension and ServiceLoader selection (TASK-020.01) — done.
2. Document backend selection and prerequisites (TASK-020.02) — done.
3. Implement kubeconfig backend (TASK-020.03) and kind/podman-kind backends (TASK-020.04) — code implemented, unit tests passing.
4. Verify Docker approach: start Docker engine, confirm docker info, run the existing integration/E2E suite with -Ddoorman.test.cluster=k3s (and kind with default Docker provider if kind is available) to validate the refactor baseline.
5. Verify Podman approach: start the Podman machine (podman machine start), confirm podman info and Podman socket, then run with -Ddoorman.test.cluster=podman-kind (or kubeconfig against a kind-on-Podman cluster) including host-address override, Traefik discovery/port-forwarding, image import and blackbox test where applicable.
6. Fix any runtime-specific issues found, record results on TASK-020.03/TASK-020.04, then close subtasks and parent.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Core refactor, kubeconfig backend, kind/podman-kind backends, unit tests and README documentation are implemented. mvn test passes (138 tests, 0 failures/errors). Subtasks TASK-020.01 and TASK-020.02 are Done. TASK-020.03 and TASK-020.04 remain In Progress pending live-cluster verification (no local kind installed and Podman machine stopped in this session).

Environment note: both Podman and Docker engines are installed on this computer, but neither is running. Podman machine podman-machine-default is available (stopped); Docker Desktop/daemon is available but stopped. Verification strategy should explicitly exercise both runtimes by starting the appropriate engine for each backend run and stopping it if needed.

Runtime verification completed by starting both available engines:
- Docker Engine: mvn verify -Ddoorman.test.cluster=k3s — 139 unit tests + 8 IT classes (15 IT tests) green, including HappyPathE2EIT and DoormanHarnessIT. Also kind with Docker provider passed HappyPathE2EIT.
- Podman Engine: mvn verify -Ddoorman.test.cluster=podman-kind — TraefikSmokeIT, HappyPathE2EIT (auto host detection) and DeployedHappyPathE2EIT (-P blackbox image import) passed. Also kubeconfig backend passed HappyPathE2EIT against a kind-on-Podman cluster with -Ddoorman.test.hostAddress.
Fixes discovered during runtime testing: DoormanSystemHarness now extends TestClusterExtension to avoid JUnit static-extension ordering issues; Helm uses isolated temporary repo/registry config and explicit KUBECONFIG for the kind cluster; Traefik chart values no longer include unsupported logs key; port-forwarding discovers Traefik pod container ports by name; kind backends auto-detect host gateway addresses.

Added Maven convenience profiles k3s, kubeconfig, kind and podman-kind in pom.xml, wired through failsafe systemPropertyVariables (default empty property preserves env/backend fallback). Updated README profiles/testing docs including Podman-only DOCKER_HOST socket setup.
Full verify on Podman completed: DOCKER_HOST=unix://<podman socket> mvn verify -Ppodman-kind — 139 unit tests + 8 IT classes / 15 IT tests all green. Also verified -Pblackbox -Ppodman-kind DeployedHappyPathE2EIT passes.
External kubeconfig validation expanded: -Pkubeconfig -Ddoorman.test.hostAddress=192.168.65.254 -Dit.test=HappyPathE2EIT passed against Docker Desktop built-in Kubernetes (docker-desktop context, v1.32.2) with Traefik Helm-installed temporarily.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Delivered ServiceLoader-based pluggable test cluster backends (k3s, kubeconfig, kind, podman-kind) selected via doorman.test.cluster / DOORMAN_TEST_CLUSTER, with provider-neutral TestCluster contract, TestClusterExtension, KubernetesTestFixture, generic DoormanSystemHarness/DeployedDoormanExtension, Traefik pod port-forwarding, host address auto-detection/override, kind lifecycle/image import/Helm Traefik provisioning, unit tests, and README documentation. Verified on both Docker Engine (full k3s IT suite + kind HappyPath) and Podman Engine (podman-kind TraefikSmoke, HappyPath, blackbox DeployedHappyPath, and kubeconfig HappyPath against kind-on-Podman): 139 unit tests and all exercised IT/E2E suites pass.
<!-- SECTION:FINAL_SUMMARY:END -->

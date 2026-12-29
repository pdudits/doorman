---
id: TASK-020.04
title: Add kind and podman-kind test cluster backends
status: Done
assignee:
  - '@pdudits'
created_date: '2026-12-29T09:46:23Z'
updated_date: '2026-12-29T10:25:17Z'
field_updated_at:
  status: '2026-12-29T10:25:17.054Z'
  assignee: '2026-12-29T09:50:36.997Z'
  content: '2026-12-29T10:25:16.988Z'
labels:
  - testing
  - infrastructure
  - kubernetes
dependencies:
  - TASK-020.01
modified_files:
  - src/test/java/io/zeromagic/doorman/kind/KindTestCluster.java
  - src/test/java/io/zeromagic/doorman/kind/KindTestClusterFactory.java
  - src/test/java/io/zeromagic/doorman/kind/KindTestClusterTest.java
  - src/test/resources/traefik-kind-values.yaml
  - >-
    src/test/resources/META-INF/services/io.zeromagic.doorman.cluster.TestClusterFactory
parent_task_id: TASK-020
priority: medium
type: feature
ordinal: 19000
workflow_history:
  - at: '2026-12-29T09:46:24Z'
    status: To Do
  - at: '2026-12-29T09:50:36Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T09:50:37Z'
    checked: {ac: [1, 2, 8]}
  - at: '2026-12-29T10:25:16Z'
    checked: {ac: [3, 4, 5, 6, 7], dod: [1, 2, 3]}
  - at: '2026-12-29T10:25:17Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Provide self-contained local cluster backends selected as `kind` and `podman-kind`, using the kind CLI with the Podman provider selected via KIND_EXPERIMENTAL_PROVIDER=podman for the latter.

Each backend creates a uniquely named kind cluster with a temporary kubeconfig, deletes it on close, imports the Doorman image tar with kind load image-archive for deployed blackbox tests, and installs Traefik via Helm with Prometheus metrics enabled so the generic E2E tests can run unchanged. Errors for missing kind/helm binaries should explain prerequisites.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 ServiceLoader factories provide the kind and podman-kind backend names
- [x] #2 podman-kind runs kind with KIND_EXPERIMENTAL_PROVIDER=podman
- [x] #3 Start creates a uniquely named kind cluster with a temporary kubeconfig and close deletes it
- [x] #4 Image import uses kind load image-archive into the created cluster
- [x] #5 Traefik is installed via Helm with Prometheus metrics matching the k3s test values
- [x] #6 Host address override and Traefik port-forwarding work through the generic contract
- [x] #7 Missing kind or helm executables produce clear actionable errors
- [x] #8 mvn test passes
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered, or rejected with explanation
- [x] #2 Code is compiling and unit test verifies its relevant functionality
- [x] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Add KindTestCluster and ServiceLoader factory providing kind and podman-kind names, with KIND_EXPERIMENTAL_PROVIDER=podman for podman-kind.
2. Create unique kind cluster with temporary kubeconfig on start and delete it on close; delegate cluster operations to KubeconfigTestCluster with explicit YAML.
3. Support image import via kind load image-archive.
4. Install Traefik via Helm with metrics values matching k3s test config, lazily when Traefik is first requested.
5. Add unit tests for provider env selection and compile-check all tests.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Implemented KindTestCluster and KindTestClusterFactory registered via ServiceLoader for kind and podman-kind. podman-kind sets KIND_EXPERIMENTAL_PROVIDER=podman. Start creates unique kind cluster with temporary kubeconfig, delegates to KubeconfigTestCluster with explicit YAML, close deletes cluster; image import runs kind load image-archive; Traefik installed via Helm oci://ghcr.io/traefik/helm/traefik with traefik-kind-values.yaml. Added KindTestClusterTest for env mapping. mvn test passes (138 tests).
Not yet verified against a live kind/Podman cluster: kind create/delete, image loading, Helm Traefik install/readiness, and host port-forwarding; prerequisites are kind + helm (+ rootful Podman for podman-kind).

Live verification completed:
- TraefikSmokeIT on podman-kind passed (kind create, Helm Traefik install with metrics, port-forwarding, HTTP routing).
- HappyPathE2EIT on podman-kind passed without host override after auto-detecting host.containers.internal from the kind node.
- DeployedHappyPathE2EIT blackbox on podman-kind passed with image tar imported via kind load image-archive.
- HappyPathE2EIT on kind Docker provider passed (auto-detected host.docker.internal); first attempt hit a transient Traefik/endpoint propagation 504, second run passed.
- Fixed Helm installation to use isolated temporary Helm repo/registry config and KUBECONFIG pointing at the created kind cluster, and removed unsupported logs values from traefik-kind-values.yaml.
- Added unit coverage for missing executable actionable error. mvn test passes (139 tests).
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Implemented kind and podman-kind backends with ServiceLoader registration, unique cluster lifecycle, temporary kubeconfig, kind load image-archive import, isolated Helm repo/registry setup installing Traefik with metrics values, automatic node host-gateway discovery (host.containers.internal / host.docker.internal) with override support, and clear missing executable errors. Verified TraefikSmokeIT, HappyPathE2EIT (with and without override), and DeployedHappyPathE2EIT blackbox on podman-kind, plus HappyPathE2EIT on kind with Docker. Unit tests verify env selection and missing-executable error; mvn test passes (139 tests).
<!-- SECTION:FINAL_SUMMARY:END -->

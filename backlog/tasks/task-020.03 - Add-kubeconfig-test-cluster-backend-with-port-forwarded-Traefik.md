---
id: TASK-020.03
title: Add kubeconfig test cluster backend with port-forwarded Traefik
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
  - src/test/java/io/zeromagic/doorman/kubeconfig/KubeconfigTestCluster.java
  - >-
    src/test/java/io/zeromagic/doorman/kubeconfig/KubeconfigTestClusterFactory.java
  - src/test/java/io/zeromagic/doorman/kubeconfig/KubeconfigTestClusterTest.java
  - >-
    src/test/resources/META-INF/services/io.zeromagic.doorman.cluster.TestClusterFactory
  - src/test/java/io/zeromagic/doorman/ManualInClusterExtension.java
parent_task_id: TASK-020
priority: high
type: feature
ordinal: 18000
workflow_history:
  - at: '2026-12-29T09:46:24Z'
    status: To Do
  - at: '2026-12-29T09:50:36Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T09:50:37Z'
    checked: {ac: [1, 6, 7, 8, 9, 10]}
  - at: '2026-12-29T10:25:16Z'
    checked: {ac: [2, 3, 4, 5], dod: [1, 2, 3]}
  - at: '2026-12-29T10:25:17Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Add an external-cluster backend selected as `kubeconfig` that uses the ambient kubeconfig/current context so integration tests can run against kind-on-Podman, a local development cluster, or CI-provided clusters without spinning up a k3s container.

The backend creates and cleans up only the Doorman CRD and test namespace it owns via DoormanClusterSetup. It discovers the existing Traefik installation lazily and exposes HTTP and Prometheus metrics to the test JVM through Fabric8 port-forwarding. For in-process proxy tests, the cluster-reachable host address comes from an explicit system property/environment variable override because external cluster networking cannot be inferred reliably.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 A ServiceLoader factory provides the kubeconfig backend name
- [x] #2 Backend connects using the ambient kubeconfig/current context
- [x] #3 Start applies Doorman CRD and test namespace; close tears down only resources it created
- [x] #4 Traefik pods in kube-system with label app.kubernetes.io/name=traefik are discovered and awaited lazily
- [x] #5 Traefik HTTP port 80 and metrics port 9100 are exposed to the test JVM via Fabric8 port-forwarding
- [x] #6 Cluster-reachable host address is read from -Ddoorman.test.hostAddress or DOORMAN_TEST_HOST_ADDRESS and fails with a clear message when missing
- [x] #7 Image import requests on kubeconfig backend fail with an actionable UnsupportedOperationException
- [x] #8 ManualInClusterExtension uses the kubeconfig backend without duplicating lifecycle code
- [x] #9 Existing adapter ITs and E2E tests compile and use only generic cluster APIs
- [x] #10 mvn test passes
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered, or rejected with explanation
- [x] #2 Code is compiling and unit test verifies its relevant functionality
- [x] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Add KubeconfigTestCluster and ServiceLoader factory providing name kubeconfig using ambient kubeconfig/current context.
2. Use DoormanClusterSetup for CRD/namespace lifecycle and expose facade/config through AbstractTestCluster.
3. Lazily discover Traefik pods and expose HTTP/metrics via Fabric8 port-forwarding; support traefik namespace/selector overrides.
4. Resolve cluster-reachable host address from system property/env override; keep image import unsupported with clear error.
5. Fold ManualInClusterExtension into forced kubeconfig selection and add unit tests for overrides/unsupported import; compile all IT/E2E tests.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Implemented KubeconfigTestCluster and KubeconfigTestClusterFactory, registered via ServiceLoader. Uses ambient kubeconfig when explicit YAML is absent; DoormanClusterSetup manages CRD/namespace; lazy Traefik pod discovery + Fabric8 port-forwarding for ports 80/9100; host address override supported; image import inherited unsupported error. Added KubeconfigTestClusterTest for host-address override/error and unsupported image import. mvn test passes (138 tests) and all IT/E2E classes compile using TestClusterExtension.
Not yet verified against a live external cluster in this session: ambient kubeconfig connection, live Traefik discovery/port-forwarding, and ManualInClusterExtension runtime behavior.

Live verification completed: created a kind cluster on Podman, installed Traefik via Helm with metrics, then ran HappyPathE2EIT using -Ddoorman.test.cluster=kubeconfig -Ddoorman.test.hostAddress=192.168.127.254 -Dit.test=HappyPathE2EIT — passed. Also fixed Traefik port-forwarding to discover the pod container port by name (web=8000 for the Helm chart, metrics=9100) instead of assuming container port 80. Unit tests pass; full mvn test 139 tests.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Implemented KubeconfigTestCluster/KubeconfigTestClusterFactory using ambient kubeconfig, DoormanClusterSetup lifecycle, lazy Traefik pod discovery with container-port-aware Fabric8 port-forwarding, explicit host address override, and unsupported image import error. ManualInClusterExtension forces this backend. Verified with unit tests (host override/error, image import) and live HappyPathE2EIT against a kind-on-Podman cluster (with Traefik Helm install) using KUBECONFIG and -Ddoorman.test.hostAddress. Full mvn test passes (139 tests).
<!-- SECTION:FINAL_SUMMARY:END -->

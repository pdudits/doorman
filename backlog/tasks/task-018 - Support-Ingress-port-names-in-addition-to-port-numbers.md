---
id: TASK-018
title: Support Ingress port names in addition to port numbers
status: Done
assignee:
  - '@pdudits'
created_date: '2026-05-21T07:58:00Z'
updated_date: '2026-12-29T12:27:30Z'
field_updated_at:
  status: '2026-12-29T12:27:30.931Z'
  assignee: '2026-12-29T12:25:30.053Z'
  content: '2026-12-29T12:27:30.871Z'
labels:
  - enhancement
  - metrics
  - ingress
  - service
dependencies: []
modified_files:
  - src/main/java/io/zeromagic/doorman/kubernetes/events/ServiceEvents.java
  - src/main/java/io/zeromagic/doorman/kubernetes/events/ServiceInformer.java
  - src/main/java/io/zeromagic/doorman/kubernetes/KubernetesFacade.java
  - src/main/java/io/zeromagic/doorman/kubernetes/KubernetesClientFacade.java
  - src/main/java/io/zeromagic/doorman/traffic/TraefikServiceNameResolver.java
  - src/test/java/io/zeromagic/doorman/kubernetes/TestKubernetesFacade.java
  - >-
    src/test/java/io/zeromagic/doorman/kubernetes/events/ServiceInformerTest.java
  - >-
    src/test/java/io/zeromagic/doorman/traffic/TraefikServiceNameResolverTest.java
  - src/test/java/io/zeromagic/doorman/traffic/IdleDetectorTest.java
  - src/test/java/io/zeromagic/doorman/traffic/TraefikServiceNameResolverIT.java
priority: medium
ordinal: 13000
workflow_history:
  - at: '2026-12-29T12:25:30Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T12:27:30Z'
    checked: {ac: [1, 2, 3, 4, 5, 6], dod: [1, 2, 3]}
  - at: '2026-12-29T12:27:30Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Currently, Doorman only supports port numbers in Ingress resources because Traefik metrics are keyed by port numbers. This task adds support for specifying port names in Ingress resources, which requires translating port names to numbers via Service resources.

## Problem
- Ingress resources can specify target ports by name (e.g., `http`, `grpc`) or by number
- Traefik metrics are keyed by port numbers only
- We need to resolve port names to numbers to correlate ingress rules with Traefik metrics
- Port mappings can change if the Service or Ingress is updated

## Solution Requirements
- Watch Service resources to maintain port name → number mappings
- Update mappings when Service ports change
- Resolve Ingress port names to numbers using Service data
- Handle edge cases: port name not found in Service, Service deleted, Ingress references non-existent Service
- Update metric collection logic to handle both port numbers and resolved port names
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 Doorman watches Service resources in addition to Deployments and Ingresses
- [x] #2 Port name → number mappings are maintained and updated when Services change
- [x] #3 Ingress resources with port names are correctly resolved to port numbers
- [x] #4 Metrics are correctly collected for ingresses using port names
- [x] #5 Integration tests verify port name resolution for typical port names (http, grpc, etc.)
- [x] #6 Edge cases are handled: missing port, deleted service, ingress without service
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered, or rejected with explanation
- [x] #2 Code is compiling and unit test verifies its relevant functionality
- [x] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Add ServiceEvents contract and ServiceInformer watching Service resources; expose getService on KubernetesFacade (prod + test facade).
2. Extend TraefikServiceNameResolver to implement ServiceEvents, maintain Service port name→number mappings, invalidate caches on Service add/update/delete, and resolve Ingress named ports (including missing/deleted edge cases).
3. Add unit tests for named resolution/cache invalidation/edge cases and ServiceInformer wiring, plus extend TraefikServiceNameResolverIT against a real cluster for http/grpc port names and Service updates.
4. Verify unit tests and resolver IT on podman-kind; finalize task.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Implemented ServiceEvents/ServiceInformer watching Service resources; added KubernetesFacade.getService and implemented it in production/test facades.
TraefikServiceNameResolver now implements ServiceEvents, maintains Service port name→number maps, invalidates cached resolution on Service add/update/delete, resolves Ingress named ports (http/grpc etc.) to Service port numbers, refreshes on cache miss, and handles missing port names, deleted services, and missing services with warnings/empty results.
Added unit tests for named http/grpc resolution, Service port-number update invalidation, missing port/service/deleted-service edge cases, ServiceInformer delivery, and IdleDetector metric matching for named port. Extended TraefikServiceNameResolverIT against real cluster for http/grpc named ports, Service port update, and deletion.
Verified: mvn test (152 tests) and mvn verify -Ppodman-kind -Dit.test=TraefikServiceNameResolverIT (2 IT tests) passed.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Added Service watching via ServiceEvents/ServiceInformer and getService facade support. TraefikServiceNameResolver resolves Ingress named ports using watched Service port-name mappings, invalidates caches on Service changes, and handles missing ports/services and deletion. Unit tests cover http/grpc resolution, updates, edge cases, ServiceInformer, and IdleDetector metrics; integration test covers real cluster http/grpc named ports, port update, and deletion. Verified 152 unit tests and resolver IT on podman-kind.
<!-- SECTION:FINAL_SUMMARY:END -->

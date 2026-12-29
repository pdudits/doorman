---
id: TASK-018
title: Support Ingress port names in addition to port numbers
status: To Do
assignee: []
created_date: '2026-05-21 07:58'
labels:
  - enhancement
  - metrics
  - ingress
  - service
dependencies: []
priority: medium
ordinal: 13000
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
- [ ] #1 Doorman watches Service resources in addition to Deployments and Ingresses
- [ ] #2 Port name → number mappings are maintained and updated when Services change
- [ ] #3 Ingress resources with port names are correctly resolved to port numbers
- [ ] #4 Metrics are correctly collected for ingresses using port names
- [ ] #5 Integration tests verify port name resolution for typical port names (http, grpc, etc.)
- [ ] #6 Edge cases are handled: missing port, deleted service, ingress without service
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [ ] #1 All aceptance criteria covered, or rejected with explanation
- [ ] #2 Code is compiling and unit test verifies its relevant functionality
- [ ] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

---
id: TASK-019
title: Support Traefik v2 with configurable k3s version and legacy endpoint switch
status: To Do
assignee: []
created_date: '2026-05-21 08:13'
labels:
  - traefik
  - compatibility
  - configuration
  - k3s
milestone: m-0
dependencies: []
priority: medium
ordinal: 14000
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Add support for Traefik v2 to maintain backward compatibility with older Kubernetes clusters. This requires making the test infrastructure configurable for different k3s versions and introducing a legacy endpoint naming mode.

## Problem
- Current codebase only supports Traefik v3 (shipped with k3s v1.32+)
- Traefik v2 uses different service label naming convention in metrics (`namespace-service-port@kubernetes` vs v3 format)
- Users may still run older k3s clusters with Traefik v2
- Need to support both v2 and v3 transparently

## Solution Requirements
- Make `TraefikK3sExtension` configurable to support multiple k3s versions (default: v1.36.0, option for v1.31 with Traefik v2)
- Introduce a "legacy endpoint switch" (disabled by default) in configuration
- When enabled, use Traefik v2 service label naming conventions in `TraefikServiceNameResolver`
- Maintain backward compatibility: v3 remains default, v2 requires explicit opt-in
- Test both Traefik v2 and v3 paths in the E2E suite
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [ ] #1 TraefikK3sExtension accepts configurable k3s version parameter (default v1.36.0)
- [ ] #2 Legacy endpoint switch added to DoormanConfig, disabled by default
- [ ] #3 TraefikServiceNameResolver supports both v2 and v3 metric label formats
- [ ] #4 E2E test runs with k3s v1.31 (Traefik v2) when legacy switch is enabled
- [ ] #5 E2E test runs with k3s v1.36.0 (Traefik v3) with legacy switch disabled (default)
- [ ] #6 Metric parsing correctly resolves service names in both Traefik v2 and v3 formats
- [ ] #7 Documentation updated on how to enable Traefik v2 legacy mode
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [ ] #1 All aceptance criteria covered, or rejected with explanation
- [ ] #2 Code is compiling and unit test verifies its relevant functionality
- [ ] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

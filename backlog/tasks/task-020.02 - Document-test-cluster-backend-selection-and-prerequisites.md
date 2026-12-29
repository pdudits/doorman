---
id: TASK-020.02
title: Document test cluster backend selection and prerequisites
status: Done
assignee:
  - '@pdudits'
created_date: '2026-12-29T09:46:23Z'
updated_date: '2026-12-29T09:50:24Z'
field_updated_at:
  status: '2026-12-29T09:50:24.468Z'
  assignee: '2026-12-29T09:50:24.279Z'
  content: '2026-12-29T09:50:24.410Z'
labels:
  - documentation
  - testing
dependencies: []
modified_files:
  - README.md
parent_task_id: TASK-020
priority: low
type: docs
ordinal: 17000
workflow_history:
  - at: '2026-12-29T09:46:23Z'
    status: To Do
  - at: '2026-12-29T09:50:24Z'
    from: To Do
    status: In Progress
  - at: '2026-12-29T09:50:24Z'
    checked: {ac: [1, 2, 3, 4], dod: [1, 2, 3]}
  - at: '2026-12-29T09:50:24Z'
    from: In Progress
    status: Done
---

## Description

<!-- SECTION:DESCRIPTION:BEGIN -->
Update README with how to choose the integration test cluster backend via system property or environment variable, what each backend needs, the host address override for external clusters, and the blackbox test requirements. Also document running tests against Podman-first environments.
<!-- SECTION:DESCRIPTION:END -->

## Acceptance Criteria
<!-- AC:BEGIN -->
- [x] #1 README lists doorman.test.cluster / DOORMAN_TEST_CLUSTER selection and default k3s
- [x] #2 README describes prerequisites and capabilities of k3s, kubeconfig, kind and podman-kind backends
- [x] #3 README documents doorman.test.hostAddress / DOORMAN_TEST_HOST_ADDRESS for in-process E2E on external clusters
- [x] #4 README notes blackbox image import support per backend
<!-- AC:END -->

## Definition of Done
<!-- DOD:BEGIN -->
- [x] #1 All aceptance criteria covered, or rejected with explanation
- [x] #2 Code is compiling and unit test verifies its relevant functionality
- [x] #3 An integration test is written, or a task describing the test scenario is in the backlog
<!-- DOD:END -->

## Implementation Plan

<!-- SECTION:PLAN:BEGIN -->
1. Add a Testing section to README covering backend selection via system property and env var.
2. Document prerequisites and behavior for k3s, kubeconfig, kind and podman-kind backends.
3. Document host address override, Traefik discovery overrides and blackbox image import support.
<!-- SECTION:PLAN:END -->

## Implementation Notes

<!-- SECTION:NOTES:BEGIN -->
Added README Testing section with selection commands, backend/prerequisite table, host address override, Traefik discovery overrides, and blackbox image import support. Verified content against implemented classes.
<!-- SECTION:NOTES:END -->

## Final Summary

<!-- SECTION:FINAL_SUMMARY:BEGIN -->
Documented test cluster backend selection via -Ddoorman.test.cluster / DOORMAN_TEST_CLUSTER and the k3s, kubeconfig, kind and podman-kind backends with prerequisites, host address override, Traefik discovery settings, and blackbox image-import constraints in README.md.
<!-- SECTION:FINAL_SUMMARY:END -->

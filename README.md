# Doorman

[![CI](https://github.com/pdudits/doorman/actions/workflows/ci.yml/badge.svg)](https://github.com/pdudits/doorman/actions/workflows/ci.yml)

Doorman is a Kubernetes operator that scales deployments to zero when they receive no traffic, then scales them back up on the first incoming request. While the deployment is scaled down, Doorman registers itself as the service endpoint and holds incoming HTTP requests. Once the deployment is ready, it redirects the held requests with HTTP 307 and removes itself from the endpoint, allowing the real pods to serve traffic normally.

Traefik is currently the supported ingress controller. Doorman reads Traefik's Prometheus metrics to detect inactivity and uses Traefik's error page mechanism to intercept requests to scaled-down services.

## How it works

1. Doorman watches ScalingPolicy custom resources, which pair a service with a deployment.
2. When a service has received no requests for the configured idle timeout, Doorman scales the deployment to zero.
3. Doorman inserts itself into the service's Endpoints and EndpointSlice objects so that incoming requests are routed to it.
4. When a request arrives, Doorman scales the deployment back up and holds the request.
5. Once the deployment's pods become ready, Doorman removes itself from the endpoints and responds with HTTP 307 to all held requests, directing clients to retry against the real service.

## Prerequisites

- Kubernetes 1.30 or later (in theory tested on current releases)
- Traefik ingress controller with Prometheus metrics enabled (Traefik 3 recommended)

## Installation

Apply the CRD separately, then deploy with kustomize:

```
kubectl apply -f deploy/scalingpolicy-crd.yaml
kubectl apply -k deploy/
```

### Defining a scaling policy

```yaml
apiVersion: doorman.zeromagic.io/v1alpha1
kind: ScalingPolicy
metadata:
  name: my-app
  namespace: default
spec:
  serviceName: my-app
  deploymentName: my-app
```

## Build

### Common targets

| Command | Description |
|---|---|
| `mvn package` | Compile, test, and build the Docker image |
| `mvn deploy` | Build and push the Docker image to the registry |
| `mvn verify` | Run unit and integration tests (requires Docker) |
| `mvn license:format` | Apply Apache 2.0 license headers to all Java sources |

### Profiles

| Profile | Description |
|---|---|
| `shade` | Build a self-contained fat JAR (`doorman-shaded.jar`) in addition to the layered image |
| `multiplatform` | Build and push multi-architecture images for `linux/amd64` and `linux/arm64` |
| `k3s` | Run integration tests against the Testcontainers k3s backend |
| `kubeconfig` | Run integration tests against the current kubeconfig cluster |
| `kind` | Run integration tests against a kind cluster using the default container engine |
| `podman-kind` | Run integration tests against a kind cluster using Podman |

Example: `mvn deploy -P multiplatform`

### Key build properties

| Property | Default | Description |
|---|---|---|
| `docker.base.image` | `azul/zulu-openjdk-alpine:25-latest` | Base image for the Docker build |
| `docker.image.name` | `docker.io/pdudits/doorman` | Image repository and name |
| `docker.platforms` | (empty, native) | Comma-separated platform list for buildx |

## Testing

GitHub Actions runs CI on pushes to `main`/`master` and on pull requests (`.github/workflows/ci.yml`):
it verifies the full `mvn verify -Pk3s` suite and the blackbox `mvn verify -Pblackbox -Pk3s` suite.

Integration tests (`*IT`) and E2E tests run against a real Kubernetes cluster with Traefik.
Select the cluster backend with a system property or environment variable:

```
mvn verify -Pkubeconfig
mvn verify -Ppodman-kind
mvn verify -Ddoorman.test.cluster=kind
DOORMAN_TEST_CLUSTER=podman-kind mvn verify
```

The convenience profiles `k3s`, `kubeconfig`, `kind` and `podman-kind` set the backend.
The default backend is `k3s`.

To run the full build and test suite with Podman only (Docker Desktop stopped), point the Maven
image build at Podman's Docker-compatible API socket:

```
export DOCKER_HOST="unix://$(podman machine inspect --format '{{.ConnectionInfo.PodmanSocket.Path}}')"
mvn verify -Ppodman-kind
``` Backend implementations are discovered via `ServiceLoader`
(`TestClusterFactory`).

| Backend | Description | Prerequisites |
|---|---|---|
| `k3s` | Starts an isolated k3s container via Testcontainers, with bundled Traefik and Prometheus metrics enabled. Requires a Docker-compatible container runtime; `doorman.test.k3s.image` overrides the image (default `rancher/k3s:v1.36.0-k3s1`). | Docker-compatible runtime |
| `kubeconfig` | Uses the cluster from the current kubeconfig context. Creates and removes its own test namespace and CRD. Traefik is discovered in `kube-system` by label `app.kubernetes.io/name=traefik`, and HTTP/metrics are port-forwarded to the test JVM. | A reachable cluster with Traefik and Prometheus metrics enabled |
| `kind` | Creates a uniquely named kind cluster using the default kind runtime, installs Traefik via Helm, and deletes the cluster afterwards. | `kind`, `helm`, working container runtime |
| `podman-kind` | Same as `kind`, but runs kind with `KIND_EXPERIMENTAL_PROVIDER=podman`. Requires rootful Podman. | `kind`, `helm`, Podman |

For in-process E2E tests (`DoormanSystemHarness`) the backend needs an IP address reachable from
cluster pods that forwards to the test JVM's proxy port. `k3s`, `kind` and `podman-kind` determine
this automatically (kind resolves `host.containers.internal` / `host.docker.internal` inside the
node); the `kubeconfig` backend requires an explicit override:

```
DOORMAN_TEST_HOST_ADDRESS=192.168.65.254 mvn verify -Ddoorman.test.cluster=kubeconfig
```

or `-Ddoorman.test.hostAddress=192.168.65.254`. The override also works for any backend. Docker
Desktop's built-in Kubernetes (`docker-desktop` context) can also be used with the `kubeconfig`
backend after installing Traefik there (with metrics) and passing the host address override. For
kubeconfig-based backends, Traefik discovery can be overridden with
`doorman.test.traefikNamespace` / `DOORMAN_TEST_TRAEFIK_NAMESPACE` and
`doorman.test.traefikLabelSelector` / `DOORMAN_TEST_TRAEFIK_LABEL_SELECTOR`.

The `blackbox` profile (`mvn verify -P blackbox`) deploys Doorman as a pod and requires a backend
that supports image import (`k3s`, `kind`, `podman-kind`). The `kubeconfig` backend does not
support image import.

## Configuration reference

Doorman is configured via command-line flags or environment variables.

| Flag | Env var | Default | Description |
|---|---|---|---|
| `--kube-context` | `KUBE_CONTEXT` | (in-cluster) | Kubernetes context name; omit when running in-cluster |
| `--traefik-metrics-url` | `TRAEFIK_METRICS_URL` | | Direct URL to Traefik's Prometheus metrics endpoint |
| `--traefik-namespace` | `TRAEFIK_NAMESPACE` | | Namespace to discover Traefik pods (alternative to direct URL) |
| `--traefik-label-selector` | `TRAEFIK_LABEL_SELECTOR` | | Label selector for Traefik pods |
| `--traefik-metrics-port` | `TRAEFIK_METRICS_PORT` | `9100` | Port on which Traefik exposes metrics |
| `--idle-timeout` | `IDLE_TIMEOUT` | `5m` | Duration without traffic before scaling down |
| `--proxy-port` | `DOORMAN_PROXY_PORT` | `8080` | Port Doorman listens on for held requests |
| `--scale-up-timeout` | `SCALE_UP_TIMEOUT` | `60s` | Maximum time to wait for a deployment to become ready |
| `--propagation-delay` | `PROPAGATION_DELAY` | `2s` | Time to wait after removing Doorman from endpoints before redirecting held requests |

When running in-cluster, `POD_IP` is automatically injected by the Deployment via the Kubernetes downward API and does not need to be set manually.

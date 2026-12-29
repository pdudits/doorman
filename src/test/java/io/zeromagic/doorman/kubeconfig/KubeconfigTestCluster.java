/*
 * Copyright © 2026 Doorman contributors
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package io.zeromagic.doorman.kubeconfig;

import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.fabric8.kubernetes.client.LocalPortForward;
import io.zeromagic.doorman.DoormanClusterSetup;
import io.zeromagic.doorman.cluster.AbstractTestCluster;
import io.zeromagic.doorman.cli.KubernetesConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.ServerSocket;
import java.time.Instant;

/**
 * Test cluster backend that uses an existing cluster from kubeconfig (ambient current context
 * by default, or an explicit kubeconfig YAML supplied by a managed provider such as kind).
 *
 * <p>Traefik is assumed to be installed in the cluster; it is discovered lazily and exposed to
 * the test JVM through port-forwarding, so no container runtime port mapping is needed.
 */
public class KubeconfigTestCluster extends AbstractTestCluster {

    private static final Logger LOG = LoggerFactory.getLogger(KubeconfigTestCluster.class);

    public static final String HOST_ADDRESS_PROPERTY = "doorman.test.hostAddress";
    public static final String HOST_ADDRESS_ENV = "DOORMAN_TEST_HOST_ADDRESS";

    private final String backendName;
    private final String explicitKubeConfigYaml;

    private KubernetesClient client;
    private DoormanClusterSetup setup;
    private String namespace;
    private KubernetesConfig kubernetesConfig;

    private LocalPortForward httpForward;
    private LocalPortForward metricsForward;
    private int traefikHttpPort;
    private int traefikMetricsPort;
    private boolean traefikReady;

    public KubeconfigTestCluster() {
        this("kubeconfig", null);
    }

    public KubeconfigTestCluster(String backendName, String kubeConfigYaml) {
        this.backendName = backendName;
        this.explicitKubeConfigYaml = kubeConfigYaml;
    }

    @Override
    public String name() {
        return backendName;
    }

    @Override
    public void start(String namespace) throws Exception {
        this.namespace = namespace;
        if (explicitKubeConfigYaml != null) {
            KubernetesConfig.Raw raw = new KubernetesConfig.Raw(explicitKubeConfigYaml);
            kubernetesConfig = raw;
            client = new KubernetesClientBuilder()
                    .withConfig(Config.fromKubeconfig(explicitKubeConfigYaml))
                    .build();
        } else {
            kubernetesConfig = new KubernetesConfig.Context(null);
            client = new KubernetesClientBuilder().build();
        }
        setup = new DoormanClusterSetup(client, namespace);
        setup.setup();
    }

    @Override
    public String namespace() {
        return namespace;
    }

    @Override
    public KubernetesClient client() {
        return client;
    }

    @Override
    public KubernetesConfig kubernetesConfig() {
        return kubernetesConfig;
    }

    @Override
    public String hostAddressReachableFromPods() {
        String value = setting(HOST_ADDRESS_PROPERTY, HOST_ADDRESS_ENV, null);
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(
                    "No cluster-reachable host address configured for backend '" + backendName + "'. "
                    + "Set -D" + HOST_ADDRESS_PROPERTY + "=<ip> or " + HOST_ADDRESS_ENV
                    + "=<ip> to an IP reachable from cluster pods that forwards to this test JVM.");
        }
        return value.trim();
    }

    @Override
    public int traefikHttpPort() {
        ensureTraefik();
        return traefikHttpPort;
    }

    @Override
    public String traefikMetricsUrl() {
        ensureTraefik();
        return "http://localhost:" + traefikMetricsPort + "/metrics";
    }

    protected synchronized void ensureTraefik() {
        if (traefikReady) return;

        String traefikNamespace = setting("doorman.test.traefikNamespace",
                "DOORMAN_TEST_TRAEFIK_NAMESPACE", "kube-system");
        String traefikSelector = setting("doorman.test.traefikLabelSelector",
                "DOORMAN_TEST_TRAEFIK_LABEL_SELECTOR", "app.kubernetes.io/name=traefik");

        Pod traefikPod = awaitTraefikPod(traefikNamespace, traefikSelector);
        String podName = traefikPod.getMetadata().getName();
        int httpContainerPort = containerPort(traefikPod, 80, "web", "http");
        int metricsContainerPort = containerPort(traefikPod, 9100, "metrics");
        LOG.info("Found Traefik pod {}/{} — setting up port-forwarding (http pod port {}, metrics pod port {})",
                traefikNamespace, podName, httpContainerPort, metricsContainerPort);

        try {
            int httpPort = findFreePort();
            httpForward = client.pods().inNamespace(traefikNamespace).withName(podName)
                    .portForward(httpContainerPort, httpPort);
            traefikHttpPort = httpPort;

            int metricsPort = findFreePort();
            metricsForward = client.pods().inNamespace(traefikNamespace).withName(podName)
                    .portForward(metricsContainerPort, metricsPort);
            traefikMetricsPort = metricsPort;
        } catch (Exception e) {
            closePortForwards();
            throw new IllegalStateException(
                    "Failed to establish port-forward to Traefik pod " + traefikNamespace + "/" + podName, e);
        }
        traefikReady = true;
    }

    private static int containerPort(Pod pod, int fallback, String... preferredNames) {
        if (pod.getSpec() == null || pod.getSpec().getContainers() == null) return fallback;
        return pod.getSpec().getContainers().stream()
                .filter(c -> c.getPorts() != null)
                .flatMap(c -> c.getPorts().stream())
                .filter(p -> p.getContainerPort() != null && p.getName() != null)
                .filter(p -> {
                    for (String preferred : preferredNames) {
                        if (preferred.equalsIgnoreCase(p.getName())) return true;
                    }
                    return false;
                })
                .map(p -> p.getContainerPort())
                .findFirst()
                .orElse(fallback);
    }

    private Pod awaitTraefikPod(String traefikNamespace, String labelSelector) {
        LOG.info("Waiting for Traefik to be ready in {} (selector {})...", traefikNamespace, labelSelector);
        Instant deadline = Instant.now().plusSeconds(240);
        while (Instant.now().isBefore(deadline)) {
            var pods = client.pods().inNamespace(traefikNamespace)
                    .withLabelSelector(labelSelector).list().getItems();
            var readyPod = pods.stream().filter(this::isPodReady).findFirst();
            if (readyPod.isPresent()) {
                return readyPod.get();
            }
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for Traefik", e);
            }
        }
        throw new IllegalStateException("Traefik did not become ready within 240s in namespace '"
                + traefikNamespace + "' using selector '" + labelSelector + "'");
    }

    private boolean isPodReady(Pod pod) {
        var status = pod.getStatus();
        if (status == null || status.getConditions() == null) return false;
        return status.getConditions().stream()
                .anyMatch(c -> "Ready".equals(c.getType()) && "True".equals(c.getStatus()));
    }

    private static String setting(String property, String env, String defaultValue) {
        String fromProperty = System.getProperty(property);
        if (fromProperty != null && !fromProperty.isBlank()) {
            return fromProperty;
        }
        String fromEnv = System.getenv(env);
        if (fromEnv != null && !fromEnv.isBlank()) {
            return fromEnv;
        }
        return defaultValue;
    }

    private static int findFreePort() throws IOException {
        try (var socket = new ServerSocket(0)) {
            return socket.getLocalPort();
        }
    }

    @Override
    public void close() {
        try {
            closePortForwards();
            if (setup != null) setup.teardown();
        } finally {
            if (client != null) client.close();
        }
    }

    private void closePortForwards() {
        closeQuietly(httpForward);
        closeQuietly(metricsForward);
        httpForward = null;
        metricsForward = null;
        traefikReady = false;
    }

    private static void closeQuietly(LocalPortForward forward) {
        if (forward == null) return;
        try {
            forward.close();
        } catch (Exception e) {
            LOG.debug("Error closing port-forward: {}", e.getMessage());
        }
    }
}

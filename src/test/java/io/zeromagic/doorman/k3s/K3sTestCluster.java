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
package io.zeromagic.doorman.k3s;

import io.fabric8.kubernetes.api.model.Pod;
import io.fabric8.kubernetes.client.Config;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.fabric8.kubernetes.client.KubernetesClientBuilder;
import io.fabric8.kubernetes.client.dsl.LogWatch;
import io.zeromagic.doorman.DoormanClusterSetup;
import io.zeromagic.doorman.cluster.AbstractTestCluster;
import io.zeromagic.doorman.cli.KubernetesConfig;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.k3s.K3sContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.Instant;

/**
 * Test cluster backend backed by a Testcontainers-managed k3s container.
 *
 * <p>Starts k3s with bundled Traefik enabled, exposes Traefik HTTP (80) and metrics (9100) to
 * the host, and configures Prometheus metrics via a {@code HelmChartConfig} when Traefik access
 * is first requested.
 */
public class K3sTestCluster extends AbstractTestCluster {

    private static final Logger LOG = LoggerFactory.getLogger(K3sTestCluster.class);
    private static final Logger K3S_LOG = LoggerFactory.getLogger("k3s");

    private static final String DEFAULT_IMAGE = "rancher/k3s:v1.36.0-k3s1";

    private K3sContainer container;
    private KubernetesClient client;
    private DoormanClusterSetup setup;
    private String kubeConfigYaml;
    private String namespace;
    private boolean traefikReady;

    @Override
    public String name() {
        return "k3s";
    }

    @Override
    public void start(String namespace) throws Exception {
        this.namespace = namespace;
        DockerImageName image = DockerImageName.parse(
                System.getProperty("doorman.test.k3s.image", DEFAULT_IMAGE));
        container = new K3sContainer(image);
        // K3sContainer defaults to --disable=traefik; override command to enable it
        container.setCommand("server", "--tls-san=" + container.getHost());
        container.addExposedPort(80);
        container.addExposedPort(9100);
        container.withLogConsumer(new Slf4jLogConsumer(K3S_LOG));
        // Make the Docker host reachable from inside the container as host.testcontainers.internal.
        // Docker resolves "host-gateway" to the appropriate host IP on each platform.
        container.withExtraHost("host.testcontainers.internal", "host-gateway");
        container.setWaitStrategy(Wait.forLogMessage(".*Node controller sync successful.*", 1)
                .withStartupTimeout(Duration.ofMinutes(3)));
        container.withStartupTimeout(Duration.ofMinutes(3));
        container.withStartupAttempts(3);
        container.start();

        kubeConfigYaml = container.getKubeConfigYaml();
        client = new KubernetesClientBuilder()
                .withConfig(Config.fromKubeconfig(kubeConfigYaml))
                .build();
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
        return new KubernetesConfig.Raw(kubeConfigYaml);
    }

    @Override
    public String hostAddressReachableFromPods() {
        try {
            var result = container.execInContainer("grep", "host.testcontainers.internal", "/etc/hosts");
            String line = result.getStdout().trim();
            if (line.isEmpty()) {
                throw new IllegalStateException(
                        "host.testcontainers.internal not found in k3s container /etc/hosts");
            }
            return line.split("\\s+")[0];
        } catch (Exception e) {
            if (e instanceof IllegalStateException ise) throw ise;
            throw new IllegalStateException("Failed to resolve host address from k3s container", e);
        }
    }

    @Override
    public int traefikHttpPort() {
        ensureTraefik();
        return container.getMappedPort(80);
    }

    @Override
    public String traefikMetricsUrl() {
        ensureTraefik();
        return "http://localhost:" + container.getMappedPort(9100) + "/metrics";
    }

    private synchronized void ensureTraefik() {
        if (traefikReady) return;
        enableTraefikMetrics();
        awaitTraefikReady();
        traefikReady = true;
    }

    private void enableTraefikMetrics() {
        try (var yaml = getClass().getResourceAsStream("/traefik-metrics.yaml")) {
            if (yaml == null) throw new IllegalStateException("traefik-metrics.yaml not found on classpath");
            client.load(yaml).create();
            LOG.info("Applied Traefik metrics HelmChartConfig — waiting for Helm controller to reconcile");
        } catch (Exception e) {
            throw new IllegalStateException("Failed to apply Traefik metrics HelmChartConfig", e);
        }
    }

    private void awaitTraefikReady() {
        LOG.info("Waiting for Traefik to be ready in kube-system...");
        Instant deadline = Instant.now().plusSeconds(240);
        while (Instant.now().isBefore(deadline)) {
            var traefikPods = client.pods().inNamespace("kube-system")
                    .withLabel("app.kubernetes.io/name", "traefik")
                    .list().getItems();
            if (!traefikPods.isEmpty()) {
                boolean allReady = traefikPods.stream().allMatch(this::isPodReady);
                LOG.info("Traefik pod(s): {} — allReady={}",
                        traefikPods.stream().map(p -> p.getMetadata().getName()).toList(), allReady);
                if (allReady) {
                    LOG.info("Traefik is ready");
                    traefikPods.forEach(this::watchLog);
                    return;
                }
            } else {
                var allPods = client.pods().inNamespace("kube-system").list().getItems();
                LOG.info("No Traefik pods (label app.kubernetes.io/name=traefik) yet. kube-system pods: {}",
                        allPods.stream().map(p -> p.getMetadata().getName()).toList());
            }
            try {
                Thread.sleep(5_000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted while waiting for Traefik", e);
            }
        }
        throw new IllegalStateException("Traefik did not become ready within 240s");
    }

    private void watchLog(Pod pod) {
        var podName = pod.getMetadata().getName();
        Thread.ofVirtual().name("log-" + podName).start(() ->
                pumpLog(podName, client.pods().resource(pod).watchLog()));
    }

    private void pumpLog(String podName, LogWatch logWatch) {
        var logger = LoggerFactory.getLogger(K3S_LOG + "." + podName);
        try (var reader = new BufferedReader(new InputStreamReader(logWatch.getOutput()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                logger.info(line);
            }
            logger.info("Log stream finished");
        } catch (IOException ioe) {
            LOG.debug("Reading log ended with exception", ioe);
        }
    }

    private boolean isPodReady(Pod pod) {
        var status = pod.getStatus();
        if (status == null || status.getConditions() == null) return false;
        return status.getConditions().stream()
                .anyMatch(c -> "Ready".equals(c.getType()) && "True".equals(c.getStatus()));
    }

    @Override
    public void importImage(Path imageTar, String imageName) throws Exception {
        if (!Files.isRegularFile(imageTar)) {
            throw new IllegalArgumentException("Image tar does not exist: " + imageTar);
        }
        String remotePath = "/tmp/" + imageTar.getFileName();
        LOG.info("Copying image tar {} into k3s container", imageTar);
        container.copyFileToContainer(MountableFile.forHostPath(imageTar), remotePath);
        var result = container.execInContainer("ctr",
                "--address=/run/k3s/containerd/containerd.sock",
                "images", "import", remotePath);
        if (result.getExitCode() != 0) {
            throw new IllegalStateException(
                    "Failed to import image " + imageName + " into k3s: " + result.getStderr());
        }
        LOG.info("Imported image {} into k3s: {}", imageName, result.getStdout().trim());
    }

    @Override
    public void close() {
        try {
            if (setup != null) setup.teardown();
        } finally {
            try {
                if (client != null) client.close();
            } finally {
                if (container != null) container.stop();
            }
        }
    }
}

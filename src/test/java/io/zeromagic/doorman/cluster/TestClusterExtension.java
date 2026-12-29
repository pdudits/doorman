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
package io.zeromagic.doorman.cluster;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.zeromagic.doorman.cli.DoormanConfig;
import io.zeromagic.doorman.cli.KubernetesConfig;
import io.zeromagic.doorman.kubernetes.KubernetesFacade;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.file.Path;

/**
 * JUnit 5 extension that starts the configured {@link TestCluster} backend for a test class.
 *
 * <p>The backend is selected via the {@value TestClusters#PROPERTY} system property or
 * {@value TestClusters#ENV} environment variable. Tests depend only on this extension and the
 * {@link TestCluster} contract, never on provider-specific classes.
 */
public class TestClusterExtension implements BeforeAllCallback, AfterAllCallback {

    private static final Logger LOG = LoggerFactory.getLogger(TestClusterExtension.class);

    private final String namespace;
    private final String forcedBackend;

    private TestCluster cluster;
    private KubernetesTestFixture fixture;

    public TestClusterExtension(String namespace) {
        this(namespace, null);
    }

    /**
     * @param forcedBackend optional backend name overriding property/env selection
     *                      (used by manual tests that always target an existing cluster)
     */
    public TestClusterExtension(String namespace, String forcedBackend) {
        this.namespace = namespace;
        this.forcedBackend = forcedBackend;
    }

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        cluster = forcedBackend != null ? TestClusters.create(forcedBackend) : TestClusters.create();
        LOG.info("Starting test cluster backend '{}' for namespace '{}'", cluster.name(), namespace);
        cluster.start(namespace);
        fixture = new KubernetesTestFixture(cluster.client());
    }

    @Override
    public void afterAll(ExtensionContext context) {
        if (cluster != null) {
            try {
                cluster.close();
            } catch (Exception e) {
                LOG.warn("Error closing test cluster backend '{}': {}", cluster.name(), e.getMessage(), e);
            }
        }
    }

    public TestCluster cluster() {
        if (cluster == null) {
            throw new IllegalStateException("TestClusterExtension has not been started");
        }
        return cluster;
    }

    public String namespace() {
        return namespace;
    }

    public KubernetesClient client() {
        return cluster().client();
    }

    public KubernetesConfig kubernetesConfig() {
        return cluster().kubernetesConfig();
    }

    public KubernetesFacade facade() {
        return cluster().facade();
    }

    public KubernetesFacade facade(DoormanConfig config) {
        return cluster().facade(config);
    }

    public String hostAddressReachableFromPods() {
        return cluster().hostAddressReachableFromPods();
    }

    public int traefikHttpPort() {
        return cluster().traefikHttpPort();
    }

    public String traefikMetricsUrl() {
        return cluster().traefikMetricsUrl();
    }

    public void importImage(Path imageTar, String imageName) throws Exception {
        cluster().importImage(imageTar, imageName);
    }

    // ── Cluster-agnostic resource helpers ─────────────────────────────────────

    public void deployEchoApp(String namespace, String name) {
        fixture.deployEchoApp(namespace, name);
    }

    public void createIngress(String namespace, String host, String serviceName) {
        fixture.createIngress(namespace, host, serviceName);
    }

    public void createScalingPolicy(String namespace, String name, String serviceName,
                                    String deploymentName, String ingressName) {
        fixture.createScalingPolicy(namespace, name, serviceName, deploymentName, ingressName);
    }

    public void createScalingPolicy(String namespace, String name, String serviceName,
                                    String deploymentName, String ingressName, String idleTimeout) {
        fixture.createScalingPolicy(namespace, name, serviceName, deploymentName, ingressName, idleTimeout);
    }

    public void createProxyService(String namespace, String name, DoormanConfig config) {
        fixture.createProxyService(namespace, name, config);
    }

    public void awaitPodReady(String namespace, String labelSelector, int timeoutSeconds)
            throws InterruptedException {
        fixture.awaitPodReady(namespace, labelSelector, timeoutSeconds);
    }

    public void awaitScalingPolicyPhase(String namespace, String name,
                                        ScalingPolicyPhase expectedPhase, int timeoutSeconds)
            throws InterruptedException {
        fixture.awaitScalingPolicyPhase(namespace, name, expectedPhase, timeoutSeconds);
    }

    public void awaitDeploymentReplicas(String namespace, String deploymentName,
                                        int expected, int timeoutSeconds) throws InterruptedException {
        fixture.awaitDeploymentReplicas(namespace, deploymentName, expected, timeoutSeconds);
    }

    public int getCurrentReplicas(String namespace, String deploymentName) {
        return fixture.getCurrentReplicas(namespace, deploymentName);
    }
}

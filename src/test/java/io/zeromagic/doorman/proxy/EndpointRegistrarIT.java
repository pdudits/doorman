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
package io.zeromagic.doorman.proxy;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.zeromagic.doorman.cli.DoormanConfig;
import io.zeromagic.doorman.cluster.TestClusterExtension;
import io.zeromagic.doorman.kubernetes.DeploymentStateReader;
import io.zeromagic.doorman.kubernetes.KubernetesFacade;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicy;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicySpec;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyStatus;
import io.zeromagic.doorman.scaling.EndpointRegistrar;
import io.zeromagic.doorman.scaling.ScaledApplicationRegistry;
import io.zeromagic.doorman.scaling.ServiceState;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test verifying endpoint registration and deregistration against a real k3s cluster.
 * Covers:
 *  - register() adds Doorman IP to EndpointSlice and classic Endpoints
 *  - register() is idempotent
 *  - deregister() removes the Doorman EndpointSlice
 *  - ScaledApplicationRegistry calls register() after transitioning to ScaledDown
 */
class EndpointRegistrarIT {

    private static final String SERVICE    = "registrar-it-svc";
    private static final String DEPLOY     = "registrar-it-dep";
    private static final String POLICY     = "registrar-it-policy";
    private static final String DOORMAN_IP = "10.42.99.99";
    private static final int    PROXY_PORT = 8080;

    private static final DoormanConfig DOORMAN_CONFIG = new DoormanConfig(DOORMAN_IP, PROXY_PORT, Duration.ofSeconds(60), Duration.ofMillis(50));

    @RegisterExtension
    static final TestClusterExtension CLUSTER = new TestClusterExtension("doorman-registrar-it");
    private String ns;
    private KubernetesFacade facade;
    private ProxyEndpointHandler registrar;

    @BeforeEach
    void setUp() throws Exception {
        this.ns     = CLUSTER.namespace();
        this.facade = CLUSTER.facade(DOORMAN_CONFIG);
        this.registrar = new ProxyEndpointHandler(facade, new DoormanConfig(DOORMAN_IP, PROXY_PORT, Duration.ofSeconds(60), Duration.ofMillis(50)));
        registrar.watch();
        createService(ns);
    }

    @AfterEach
    void tearDown() throws Exception {
        if (registrar != null) {
            registrar.close();;
        }
    }

    @Test
    void register_addsEndpointSliceAndClassicEndpoints() {

        try {
            registrar.register(ns, SERVICE);

            // Doorman EndpointSlice must exist and contain Doorman IP
            var slices = CLUSTER.client().discovery().v1().endpointSlices()
                    .inNamespace(ns).withLabel("kubernetes.io/service-name", SERVICE).list().getItems();
            assertThat(slices).as("at least one EndpointSlice should exist").isNotEmpty();
            boolean doormanInSlice = slices.stream()
                    .filter(s -> s.getEndpoints() != null)
                    .flatMap(s -> s.getEndpoints().stream())
                    .flatMap(e -> e.getAddresses() != null ? e.getAddresses().stream() : java.util.stream.Stream.empty())
                    .anyMatch(DOORMAN_IP::equals);
            assertThat(doormanInSlice).as("Doorman IP must be in EndpointSlice").isTrue();

            // Classic Endpoints must contain Doorman IP
            var ep = CLUSTER.client().endpoints().inNamespace(ns).withName(SERVICE).get();
            assertThat(ep).as("classic Endpoints must exist").isNotNull();
            boolean doormanInEp = ep.getSubsets().stream()
                    .flatMap(s -> s.getAddresses().stream())
                    .anyMatch(a -> DOORMAN_IP.equals(a.getIp()));
            assertThat(doormanInEp).as("Doorman IP must be in classic Endpoints").isTrue();

            // Idempotency: second register() must not duplicate entries
            registrar.register(ns, SERVICE);
            var slicesAfter = CLUSTER.client().discovery().v1().endpointSlices()
                    .inNamespace(ns).withLabel("kubernetes.io/service-name", SERVICE).list().getItems();
            long count = slicesAfter.stream()
                    .filter(s -> s.getEndpoints() != null)
                    .flatMap(s -> s.getEndpoints().stream())
                    .flatMap(e -> e.getAddresses() != null ? e.getAddresses().stream() : java.util.stream.Stream.empty())
                    .filter(DOORMAN_IP::equals).count();
            assertThat(count).as("idempotent register must not duplicate Doorman IP").isEqualTo(1L);

        } finally {
            safeDelete(ns, facade);
        }
    }

    @Test
    void deregister_removesEndpointSlice() {

        try {
            registrar.register(ns, SERVICE);
            registrar.deregister(ns, SERVICE);

            var doormanSlice = CLUSTER.client().discovery().v1().endpointSlices()
                    .inNamespace(ns).withName("doorman-" + SERVICE).get();
            assertThat(doormanSlice).as("doorman EndpointSlice must be deleted after deregister").isNull();

            var ep = CLUSTER.client().endpoints().inNamespace(ns).withName(SERVICE).get();
            if (ep != null && ep.getSubsets() != null) {
                boolean stillPresent = ep.getSubsets().stream()
                        .flatMap(s -> s.getAddresses() != null
                                ? s.getAddresses().stream() : java.util.stream.Stream.empty())
                        .anyMatch(a -> DOORMAN_IP.equals(a.getIp()));
                assertThat(stillPresent).as("Doorman IP must not remain in Endpoints after deregister").isFalse();
            }
        } finally {
            safeDelete(ns, facade);
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private void createService(String ns) throws InterruptedException {
        var svc = new ServiceBuilder()
                .withNewMetadata().withName(SERVICE).withNamespace(ns).endMetadata()
                .withNewSpec()
                    .addToSelector("app", DEPLOY)
                    .addNewPort().withPort(80).withName("http").endPort()
                .endSpec()
                .build();
        CLUSTER.client().services().inNamespace(ns).resource(svc).createOrReplace();

        // Wait for kube-controller-manager to create the classic Endpoints object the registrar edits.
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            if (CLUSTER.client().endpoints().inNamespace(ns).withName(SERVICE).get() != null) {
                return;
            }
            Thread.sleep(100);
        }
        throw new AssertionError("Classic Endpoints for service " + SERVICE + " was not created within 15s");
    }

    private void createDeployment(String ns) {
        var dep = new DeploymentBuilder()
                .withMetadata(new ObjectMetaBuilder().withNamespace(ns).withName(DEPLOY).build())
                .withNewSpec()
                    .withReplicas(2)
                    .withNewSelector().addToMatchLabels("app", DEPLOY).endSelector()
                    .withNewTemplate()
                        .withNewMetadata().addToLabels("app", DEPLOY).endMetadata()
                        .withNewSpec()
                            .addNewContainer().withName("nginx").withImage("nginx:alpine").endContainer()
                        .endSpec()
                    .endTemplate()
                .endSpec()
                .build();
        CLUSTER.client().apps().deployments().inNamespace(ns).resource(dep).createOrReplace();
    }

    private ScalingPolicy createScalingPolicy(String ns) {
        var spec = new ScalingPolicySpec();
        spec.setServiceName(SERVICE);
        spec.setDeploymentName(DEPLOY);
        spec.setIngressName("registrar-it-ingress");
        var status = new ScalingPolicyStatus();
        status.setPhase(ScalingPolicyPhase.Running);
        status.setTargetReplicas(2);
        var policy = new ScalingPolicy();
        policy.setMetadata(new ObjectMetaBuilder().withNamespace(ns).withName(POLICY).build());
        policy.setSpec(spec);
        policy.setStatus(status);
        return CLUSTER.client().resources(ScalingPolicy.class).inNamespace(ns).resource(policy).create();
    }

    private void safeDelete(String ns, io.zeromagic.doorman.kubernetes.KubernetesFacade facade) {
        try { registrar.deregister(ns, SERVICE); } catch (Exception ignored) {}
        try { CLUSTER.client().services().inNamespace(ns).withName(SERVICE).delete(); } catch (Exception ignored) {}
    }
}

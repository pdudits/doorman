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
package io.zeromagic.doorman.scaling;

import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.zeromagic.doorman.cluster.TestClusterExtension;
import io.zeromagic.doorman.kubernetes.DeploymentStateReader;
import io.zeromagic.doorman.kubernetes.ServiceScaler;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicy;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicySpec;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Integration test for {@link ScaledApplicationRegistry#beginScalingDown} against a real
 * k3s cluster. Verifies that calling {@code beginScalingDown} results in the
 * {@link ScalingPolicy} status being patched to {@link ScalingPolicyPhase#ScalingDown}
 * in the Kubernetes API server.
 */
class ScaledApplicationRegistryIT {

    private static final String SERVICE   = "registry-it-svc";
    private static final String DEPLOY    = "registry-it-dep";
    private static final String POLICY    = "registry-it-policy";

    @RegisterExtension
    static final TestClusterExtension CLUSTER = new TestClusterExtension("doorman-registry-it");

    @Test
    void beginScalingDown_patchesScalingPolicyStatusInCluster() {
        var ns     = CLUSTER.namespace();
        var facade = CLUSTER.facade();

        // Stub: pretend deployment is already running (1/1 ready).
        // We only care about status patching here, not actual scale operations.
        DeploymentStateReader stubReader =
                (namespace, dep) -> Optional.of(new DeploymentStateReader.DeploymentState(1, 1));

        var registry = new ScaledApplicationRegistry(
                facade,                              // ScalingPolicyStatusPatcher (real)
                new ServiceScaler() {
                    @Override public void scaleUp(String n, String d, int r) {}
                    @Override public void scaleDown(String n, String d) {}
                },
                new EndpointRegistrar() {
                    @Override public void register(String n, String s) {}
                    @Override public void deregister(String n, String s) {}
                },
                stubReader,
                Duration.ofMinutes(5)
        );

        var policy = createScalingPolicy(ns);
        try {
            registry.onPolicyAdded(policy);

            assertThat(registry.byServiceName(ns, SERVICE).orElseThrow().currentState())
                    .as("initial state should be Running (stub returns 1 ready replica)")
                    .isInstanceOf(ServiceState.Running.class);

            registry.beginScalingDown(ns, SERVICE);

            // Read the ScalingPolicy back from k3s and verify the patched phase
            var updated = CLUSTER.client().resources(ScalingPolicy.class)
                    .inNamespace(ns).withName(POLICY).get();
            assertThat(updated).isNotNull();
            assertThat(updated.getStatus()).isNotNull();
            assertThat(updated.getStatus().getPhase())
                    .as("ScalingPolicy status phase must be ScalingDown after beginScalingDown")
                    .isEqualTo(ScalingPolicyPhase.ScalingDown);

        } finally {
            try { CLUSTER.client().resources(ScalingPolicy.class).inNamespace(ns).withName(POLICY).delete(); }
            catch (Exception ignored) {}
        }
    }

    @Test
    void manualScaleUp_fromScaledDown_transitionsToRunningWithoutReTriggeringScaleUp() {
        var ns = CLUSTER.namespace();
        var facade = CLUSTER.facade();
        List<String> scaleUpCalls = new ArrayList<>();
        List<String> deregisterCalls = new ArrayList<>();

        var registry = new ScaledApplicationRegistry(
                facade,
                new ServiceScaler() {
                    @Override public void scaleUp(String n, String d, int r) {
                        scaleUpCalls.add(n + "/" + d + ":" + r);
                    }
                    @Override public void scaleDown(String n, String d) {}
                },
                new EndpointRegistrar() {
                    @Override public void register(String n, String s) {}
                    @Override public void deregister(String n, String s) {
                        deregisterCalls.add(n + "/" + s);
                    }
                },
                (namespace, dep) -> Optional.of(new DeploymentStateReader.DeploymentState(0, 0)),
                Duration.ofMinutes(5));

        var policy = createScalingPolicy(ns);
        try {
            // Status is a subresource; patch it through the API server like production code does.
            facade.patch(ns, POLICY, ScalingPolicyPhase.ScaledDown, 2, null);
            policy = CLUSTER.client().resources(ScalingPolicy.class)
                    .inNamespace(ns).withName(POLICY).get();
            registry.onPolicyAdded(policy);
            var app = registry.byServiceName(ns, SERVICE).orElseThrow();
            assertThat(app.currentState())
                    .as("initial state should be ScaledDown")
                    .isInstanceOf(ServiceState.ScaledDown.class);

            // Simulate manual scale-up: Deployment reports ready replicas with no prior awaitReady()
            var scaledUpDeployment = new DeploymentBuilder()
                    .withMetadata(new ObjectMetaBuilder().withNamespace(ns).withName(DEPLOY).build())
                    .withNewSpec().withReplicas(2).endSpec()
                    .withNewStatus().withReplicas(2).withReadyReplicas(1).endStatus()
                    .build();
            registry.onDeploymentChanged(scaledUpDeployment);

            assertThat(app.currentState())
                    .as("manual scale-up should transition directly to Running")
                    .isInstanceOf(ServiceState.Running.class);
            assertThat(deregisterCalls).containsExactly(ns + "/" + SERVICE);
            assertThat(scaleUpCalls).isEmpty();

            var updated = CLUSTER.client().resources(ScalingPolicy.class)
                    .inNamespace(ns).withName(POLICY).get();
            assertThat(updated).isNotNull();
            assertThat(updated.getStatus()).isNotNull();
            assertThat(updated.getStatus().getPhase())
                    .as("ScalingPolicy status must be patched to Running in the cluster")
                    .isEqualTo(ScalingPolicyPhase.Running);

            var nextRequest = registry.awaitReady(ns, SERVICE);
            assertThat(nextRequest)
                    .as("next request should return immediately as service is already Running")
                    .isCompleted();
            assertThat(scaleUpCalls)
                    .as("next request after manual scale-up must not trigger scaleUp")
                    .isEmpty();
        } finally {
            try { CLUSTER.client().resources(ScalingPolicy.class).inNamespace(ns).withName(POLICY).delete(); }
            catch (Exception ignored) {}
        }
    }

    @Test
    void emitsKubernetesEventsReferencingScalingPolicyForStateTransitions() {
        var ns = CLUSTER.namespace();
        var facade = CLUSTER.facade();
        var registry = new ScaledApplicationRegistry(
                facade,
                new ServiceScaler() {
                    @Override public void scaleUp(String n, String d, int r) {}
                    @Override public void scaleDown(String n, String d) {}
                },
                new EndpointRegistrar() {
                    @Override public void register(String n, String s) {}
                    @Override public void deregister(String n, String s) {}
                },
                (namespace, dep) -> Optional.of(new DeploymentStateReader.DeploymentState(1, 1)),
                facade,
                Duration.ofMinutes(5));

        var policy = createScalingPolicy(ns);
        try {
            registry.onPolicyAdded(policy);
            registry.beginScalingDown(ns, SERVICE);

            var events = CLUSTER.client().v1().events().inNamespace(ns).list().getItems().stream()
                    .filter(e -> e.getInvolvedObject() != null
                            && "ScalingPolicy".equals(e.getInvolvedObject().getKind())
                            && POLICY.equals(e.getInvolvedObject().getName()))
                    .toList();
            assertThat(events).extracting(e -> e.getReason())
                    .as("events should cover initial Running and ScalingDown transitions")
                    .contains("Running", "ScalingDown");
            assertThat(events).allSatisfy(e -> {
                assertThat(e.getType()).isEqualTo("Normal");
                assertThat(e.getInvolvedObject().getNamespace()).isEqualTo(ns);
                assertThat(e.getInvolvedObject().getApiVersion()).isEqualTo("doorman.zeromagic.io/v1alpha1");
                assertThat(e.getInvolvedObject().getUid())
                        .isEqualTo(policy.getMetadata().getUid());
                assertThat(e.getSource()).isNotNull();
                assertThat(e.getSource().getComponent()).isEqualTo("doorman");
                assertThat(e.getMetadata().getName()).isNotBlank();
            });
        } finally {
            try { CLUSTER.client().resources(ScalingPolicy.class).inNamespace(ns).withName(POLICY).delete(); }
            catch (Exception ignored) {}
        }
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private ScalingPolicy createScalingPolicy(String ns) {
        var spec = new ScalingPolicySpec();
        spec.setServiceName(SERVICE);
        spec.setDeploymentName(DEPLOY);
        spec.setIngressName("registry-it-ingress");

        var policy = new ScalingPolicy();
        policy.setMetadata(new ObjectMetaBuilder().withNamespace(ns).withName(POLICY).build());
        policy.setSpec(spec);

        return CLUSTER.client().resources(ScalingPolicy.class).inNamespace(ns).resource(policy).create();
    }
}

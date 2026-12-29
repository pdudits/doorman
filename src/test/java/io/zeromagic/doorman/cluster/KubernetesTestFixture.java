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

import io.fabric8.kubernetes.api.model.EndpointAddressBuilder;
import io.fabric8.kubernetes.api.model.EndpointPortBuilder;
import io.fabric8.kubernetes.api.model.EndpointSubsetBuilder;
import io.fabric8.kubernetes.api.model.EndpointsBuilder;
import io.fabric8.kubernetes.api.model.IntOrString;
import io.fabric8.kubernetes.api.model.ObjectMetaBuilder;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.api.model.networking.v1.IngressBuilder;
import io.fabric8.kubernetes.client.KubernetesClient;
import io.zeromagic.doorman.cli.DoormanConfig;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicy;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicySpec;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyStatus;

import java.time.Instant;
import java.util.Map;

/**
 * Provider-neutral Kubernetes resource helpers shared by integration and E2E tests.
 *
 * <p>Operates only through the Fabric8 {@link KubernetesClient}, so it works with any
 * {@link TestCluster} backend.
 */
public class KubernetesTestFixture {

    private final KubernetesClient client;

    public KubernetesTestFixture(KubernetesClient client) {
        this.client = client;
    }

    /**
     * Deploys {@code mendhak/http-https-echo:latest} as a Deployment + Service in the given namespace.
     * The service exposes port 80 → targetPort 8080.
     */
    public void deployEchoApp(String namespace, String name) {
        client.apps().deployments().inNamespace(namespace).resource(
                new DeploymentBuilder()
                        .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                        .withNewSpec()
                            .withReplicas(1)
                            .withNewSelector().withMatchLabels(Map.of("app", name)).endSelector()
                            .withNewTemplate()
                                .withNewMetadata().withLabels(Map.of("app", name)).endMetadata()
                                .withNewSpec()
                                    .addNewContainer()
                                        .withName(name)
                                        .withImage("mendhak/http-https-echo:latest")
                                        .addNewPort().withContainerPort(8080).endPort()
                                    .endContainer()
                                .endSpec()
                            .endTemplate()
                        .endSpec()
                        .build()
        ).create();

        client.services().inNamespace(namespace).resource(
                new ServiceBuilder()
                        .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                        .withNewSpec()
                            .withSelector(Map.of("app", name))
                            .addNewPort().withPort(80).withTargetPort(new IntOrString(8080)).endPort()
                        .endSpec()
                        .build()
        ).create();
    }

    /** Creates a minimal Ingress routing all traffic for {@code host} to {@code serviceName:80}. */
    public void createIngress(String namespace, String host, String serviceName) {
        client.network().v1().ingresses().inNamespace(namespace).resource(
                new IngressBuilder()
                        .withNewMetadata()
                            .withName(serviceName)
                            .withNamespace(namespace)
                            .addToAnnotations("kubernetes.io/ingress.class", "traefik")
                        .endMetadata()
                        .withNewSpec()
                            .addNewRule()
                                .withHost(host)
                                .withNewHttp()
                                    .addNewPath()
                                        .withPath("/")
                                        .withPathType("Prefix")
                                        .withNewBackend()
                                            .withNewService()
                                                .withName(serviceName)
                                                .withNewPort().withNumber(80).endPort()
                                            .endService()
                                        .endBackend()
                                    .endPath()
                                .endHttp()
                            .endRule()
                        .endSpec()
                        .build()
        ).create();
    }

    /** Creates a {@link ScalingPolicy} custom resource. */
    public void createScalingPolicy(String namespace, String name, String serviceName,
                                    String deploymentName, String ingressName) {
        createScalingPolicy(namespace, name, serviceName, deploymentName, ingressName, null);
    }

    /** Creates a {@link ScalingPolicy} custom resource with an optional per-policy idle timeout. */
    public void createScalingPolicy(String namespace, String name, String serviceName,
                                    String deploymentName, String ingressName, String idleTimeout) {
        var policy = new ScalingPolicy();
        policy.setMetadata(new ObjectMetaBuilder()
                .withName(name).withNamespace(namespace).build());
        var spec = new ScalingPolicySpec();
        spec.setServiceName(serviceName);
        spec.setDeploymentName(deploymentName);
        spec.setIngressName(ingressName);
        spec.setIdleTimeout(idleTimeout);
        policy.setSpec(spec);
        client.resources(ScalingPolicy.class).inNamespace(namespace).resource(policy).create();
    }

    /**
     * Creates a headless Service (ClusterIP, no selector) and a matching Endpoints resource
     * pointing to the Doorman proxy running in the test JVM.
     */
    public void createProxyService(String namespace, String name, DoormanConfig config) {
        client.services().inNamespace(namespace).resource(
                new ServiceBuilder()
                        .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                        .withNewSpec()
                            .withClusterIP("None")
                            .addNewPort().withPort(80).withTargetPort(new IntOrString(config.proxyPort())).endPort()
                        .endSpec()
                        .build()
        ).create();

        client.endpoints().inNamespace(namespace).resource(
                new EndpointsBuilder()
                        .withNewMetadata().withName(name).withNamespace(namespace).endMetadata()
                        .withSubsets(new EndpointSubsetBuilder()
                                .withAddresses(new EndpointAddressBuilder().withIp(config.podIp()).build())
                                .withPorts(new EndpointPortBuilder()
                                        .withPort(config.proxyPort()).withProtocol("TCP").build())
                                .build())
                        .build()
        ).create();
    }

    /**
     * Waits until at least one pod matching {@code labelSelector} in {@code namespace} is Ready,
     * or throws after {@code timeoutSeconds}.
     */
    public void awaitPodReady(String namespace, String labelSelector, int timeoutSeconds)
            throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(timeoutSeconds);
        while (Instant.now().isBefore(deadline)) {
            var pods = client.pods().inNamespace(namespace)
                    .withLabelSelector(labelSelector).list().getItems();
            boolean ready = pods.stream().anyMatch(p -> {
                var conditions = p.getStatus() == null ? null : p.getStatus().getConditions();
                if (conditions == null) return false;
                return conditions.stream().anyMatch(
                        c -> "Ready".equals(c.getType()) && "True".equals(c.getStatus()));
            });
            if (ready) return;
            Thread.sleep(2_000);
        }
        throw new AssertionError("No pod matching '" + labelSelector + "' in namespace '"
                + namespace + "' became Ready within " + timeoutSeconds + "s");
    }

    /**
     * Waits until the named {@link ScalingPolicy} reaches {@code expectedPhase},
     * or throws after {@code timeoutSeconds}.
     */
    public void awaitScalingPolicyPhase(String namespace, String name,
                                        ScalingPolicyPhase expectedPhase, int timeoutSeconds)
            throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(timeoutSeconds);
        while (Instant.now().isBefore(deadline)) {
            var policy = client.resources(ScalingPolicy.class)
                    .inNamespace(namespace).withName(name).get();
            ScalingPolicyStatus status = policy == null ? null : policy.getStatus();
            if (status != null && expectedPhase.equals(status.getPhase())) return;
            Thread.sleep(1_000);
        }
        throw new AssertionError("ScalingPolicy '" + name + "' did not reach phase "
                + expectedPhase + " within " + timeoutSeconds + "s");
    }

    /**
     * Waits until {@code spec.replicas} for the named Deployment equals {@code expected},
     * or throws after {@code timeoutSeconds}.
     */
    public void awaitDeploymentReplicas(String namespace, String deploymentName,
                                        int expected, int timeoutSeconds) throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(timeoutSeconds);
        while (Instant.now().isBefore(deadline)) {
            var dep = client.apps().deployments().inNamespace(namespace)
                    .withName(deploymentName).get();
            int actual = (dep == null || dep.getSpec() == null || dep.getSpec().getReplicas() == null)
                    ? 1 : dep.getSpec().getReplicas();
            if (actual == expected) return;
            Thread.sleep(500);
        }
        throw new AssertionError("Deployment '" + deploymentName + "' spec.replicas did not reach "
                + expected + " within " + timeoutSeconds + "s");
    }

    /** Returns the current {@code spec.replicas} for the named Deployment. */
    public int getCurrentReplicas(String namespace, String deploymentName) {
        var dep = client.apps().deployments().inNamespace(namespace)
                .withName(deploymentName).get();
        if (dep == null || dep.getSpec() == null) return -1;
        Integer replicas = dep.getSpec().getReplicas();
        return replicas == null ? 1 : replicas;
    }
}

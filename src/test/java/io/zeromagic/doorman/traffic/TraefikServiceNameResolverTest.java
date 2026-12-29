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
package io.zeromagic.doorman.traffic;

import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.fabric8.kubernetes.api.model.networking.v1.Ingress;
import io.fabric8.kubernetes.api.model.networking.v1.IngressBuilder;
import io.zeromagic.doorman.kubernetes.TestKubernetesFacade;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicy;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicySpec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TraefikServiceNameResolverTest {

    private static final String NS = "default";
    private static final String SERVICE = "my-svc";
    private static final String INGRESS_NAME = "my-ingress";

    private TestKubernetesFacade facade;
    private TraefikServiceNameResolver resolver;

    @BeforeEach
    void setUp() {
        facade = new TestKubernetesFacade();
        resolver = new TraefikServiceNameResolver(facade);
    }

    private Ingress ingressWithRulePortName(String namespace, String name, String serviceName, String portName) {
        return new IngressBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata()
                .withNewSpec()
                    .addNewRule()
                        .withNewHttp()
                            .addNewPath()
                                .withPath("/")
                                .withPathType("Prefix")
                                .withNewBackend()
                                    .withNewService()
                                        .withName(serviceName)
                                        .withNewPort().withName(portName).endPort()
                                    .endService()
                                .endBackend()
                            .endPath()
                        .endHttp()
                    .endRule()
                .endSpec()
                .build();
    }

    private Service serviceWithPorts(String namespace, String name, Map<String, Integer> ports) {
        var builder = new ServiceBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata()
                .withNewSpec();
        ports.forEach((portName, portNumber) -> builder
                .addNewPort().withName(portName).withPort(portNumber).endPort());
        return builder.endSpec().build();
    }

    // ── Helpers ───────────────────────────────────────────────────────────────

    private ScalingPolicy policy(String namespace, String serviceName, String ingressName) {
        var spec = new ScalingPolicySpec();
        spec.setServiceName(serviceName);
        spec.setIngressName(ingressName);

        var policy = new ScalingPolicy();
        policy.getMetadata().setNamespace(namespace);
        policy.getMetadata().setName(serviceName + "-policy");
        policy.setSpec(spec);
        return policy;
    }

    private Ingress ingressWithRule(String namespace, String name, String serviceName, int port) {
        return new IngressBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata()
                .withNewSpec()
                    .addNewRule()
                        .withNewHttp()
                            .addNewPath()
                                .withPath("/")
                                .withPathType("Prefix")
                                .withNewBackend()
                                    .withNewService()
                                        .withName(serviceName)
                                        .withNewPort().withNumber(port).endPort()
                                    .endService()
                                .endBackend()
                            .endPath()
                        .endHttp()
                    .endRule()
                .endSpec()
                .build();
    }

    private Ingress ingressWithDefaultBackend(String namespace, String name, String serviceName, int port) {
        return new IngressBuilder()
                .withNewMetadata().withNamespace(namespace).withName(name).endMetadata()
                .withNewSpec()
                    .withNewDefaultBackend()
                        .withNewService()
                            .withName(serviceName)
                            .withNewPort().withNumber(port).endPort()
                        .endService()
                    .endDefaultBackend()
                .endSpec()
                .build();
    }

    // ── Tests ─────────────────────────────────────────────────────────────────

    @Test
    void resolve_happyPath_ingressRule() {
        facade.stubIngress(ingressWithRule(NS, INGRESS_NAME, SERVICE, 8080));
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));

        Optional<String> result = resolver.resolve(NS, SERVICE);

        assertThat(result).contains("default-my-svc-8080@kubernetes");
    }

    @Test
    void resolve_happyPath_defaultBackend() {
        facade.stubIngress(ingressWithDefaultBackend(NS, INGRESS_NAME, SERVICE, 3000));
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));

        Optional<String> result = resolver.resolve(NS, SERVICE);

        assertThat(result).contains("default-my-svc-3000@kubernetes");
    }

    @Test
    void resolve_ingressNotFound_returnsEmpty() {
        // No ingress stubbed
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));

        Optional<String> result = resolver.resolve(NS, SERVICE);

        assertThat(result).isEmpty();
    }

    @Test
    void resolve_serviceNotInIngress_returnsEmpty() {
        facade.stubIngress(ingressWithRule(NS, INGRESS_NAME, "other-svc", 8080));
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));

        Optional<String> result = resolver.resolve(NS, SERVICE);

        assertThat(result).isEmpty();
    }

    @Test
    void resolve_noPolicyLoaded_returnsEmpty() {
        facade.stubIngress(ingressWithRule(NS, INGRESS_NAME, SERVICE, 8080));
        // No onAdded called

        Optional<String> result = resolver.resolve(NS, SERVICE);

        assertThat(result).isEmpty();
    }

    @Test
    void resolve_resultIsCached_ingressFetchedOnce() {
        facade.stubIngress(ingressWithRule(NS, INGRESS_NAME, SERVICE, 8080));
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));

        Optional<String> first = resolver.resolve(NS, SERVICE);
        // Remove the ingress — if cached, second call still returns the label
        facade.removeIngress(NS, INGRESS_NAME);
        Optional<String> second = resolver.resolve(NS, SERVICE);

        assertThat(first).isEqualTo(second).contains("default-my-svc-8080@kubernetes");
    }

    @Test
    void resolve_cacheInvalidatedOnPolicyUpdate() {
        facade.stubIngress(ingressWithRule(NS, INGRESS_NAME, SERVICE, 8080));
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));
        Optional<String> before = resolver.resolve(NS, SERVICE);
        assertThat(before).contains("default-my-svc-8080@kubernetes");

        // Update: new ingress with different port
        String newIngressName = "new-ingress";
        facade.stubIngress(ingressWithRule(NS, newIngressName, SERVICE, 9090));
        resolver.onPolicyUpdated(
                policy(NS, SERVICE, INGRESS_NAME),
                policy(NS, SERVICE, newIngressName));

        Optional<String> after = resolver.resolve(NS, SERVICE);
        assertThat(after).contains("default-my-svc-9090@kubernetes");
    }

    @Test
    void resolve_onPolicyDeleted_clearsCache() {
        facade.stubIngress(ingressWithRule(NS, INGRESS_NAME, SERVICE, 8080));
        var p = policy(NS, SERVICE, INGRESS_NAME);
        resolver.onPolicyAdded(p);
        resolver.resolve(NS, SERVICE); // populate cache

        resolver.onPolicyDeleted(p);
        facade.removeIngress(NS, INGRESS_NAME); // also remove ingress

        Optional<String> result = resolver.resolve(NS, SERVICE);
        assertThat(result).isEmpty();
    }

    @Test
    void resolve_namedPort_httpAndGrpcResolvedViaService() {
        var service = serviceWithPorts(NS, SERVICE, Map.of("http", 80, "grpc", 9090));
        facade.stubService(service);
        resolver.onServiceChanged(service);

        String ingressHttp = "ingress-http";
        facade.stubIngress(ingressWithRulePortName(NS, ingressHttp, SERVICE, "http"));
        resolver.onPolicyAdded(policy(NS, SERVICE, ingressHttp));
        assertThat(resolver.resolve(NS, SERVICE))
                .contains("default-my-svc-80@kubernetes");

        String ingressGrpc = "ingress-grpc";
        facade.stubIngress(ingressWithRulePortName(NS, ingressGrpc, SERVICE, "grpc"));
        resolver.onPolicyUpdated(policy(NS, SERVICE, ingressHttp), policy(NS, SERVICE, ingressGrpc));
        assertThat(resolver.resolve(NS, SERVICE))
                .contains("default-my-svc-9090@kubernetes");
    }

    @Test
    void resolve_namedPort_updatesWhenServicePortNumberChanges() {
        var service = serviceWithPorts(NS, SERVICE, Map.of("http", 80));
        facade.stubService(service);
        facade.stubIngress(ingressWithRulePortName(NS, INGRESS_NAME, SERVICE, "http"));
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));
        resolver.onServiceChanged(service);
        assertThat(resolver.resolve(NS, SERVICE)).contains("default-my-svc-80@kubernetes");

        var updated = serviceWithPorts(NS, SERVICE, Map.of("http", 8081));
        facade.stubService(updated);
        resolver.onServiceChanged(updated);

        assertThat(resolver.resolve(NS, SERVICE))
                .as("cache must be invalidated when Service port number changes")
                .contains("default-my-svc-8081@kubernetes");
    }

    @Test
    void resolve_namedPort_missingPortName_returnsEmpty() {
        var service = serviceWithPorts(NS, SERVICE, Map.of("http", 80));
        facade.stubService(service);
        facade.stubIngress(ingressWithRulePortName(NS, INGRESS_NAME, SERVICE, "grpc"));
        resolver.onServiceChanged(service);
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));

        assertThat(resolver.resolve(NS, SERVICE)).isEmpty();
    }

    @Test
    void resolve_namedPort_deletedService_returnsEmpty() {
        var service = serviceWithPorts(NS, SERVICE, Map.of("http", 80));
        facade.stubService(service);
        facade.stubIngress(ingressWithRulePortName(NS, INGRESS_NAME, SERVICE, "http"));
        resolver.onServiceChanged(service);
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));
        assertThat(resolver.resolve(NS, SERVICE)).contains("default-my-svc-80@kubernetes");

        facade.removeService(NS, SERVICE);
        resolver.onServiceDeleted(service);

        assertThat(resolver.resolve(NS, SERVICE))
                .as("deleted service should not resolve")
                .isEmpty();
    }

    @Test
    void resolve_namedPort_missingService_returnsEmpty() {
        facade.stubIngress(ingressWithRulePortName(NS, INGRESS_NAME, SERVICE, "http"));
        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));

        assertThat(resolver.resolve(NS, SERVICE)).isEmpty();
    }

    @Test
    void resolve_multipleServicesInDifferentNamespaces() {
        String ns2 = "other-ns";
        facade.stubIngress(ingressWithRule(NS, INGRESS_NAME, SERVICE, 8080));
        facade.stubIngress(ingressWithRule(ns2, INGRESS_NAME, SERVICE, 9090));

        resolver.onPolicyAdded(policy(NS, SERVICE, INGRESS_NAME));
        resolver.onPolicyAdded(policy(ns2, SERVICE, INGRESS_NAME));

        assertThat(resolver.resolve(NS, SERVICE)).contains("default-my-svc-8080@kubernetes");
        assertThat(resolver.resolve(ns2, SERVICE)).contains("other-ns-my-svc-9090@kubernetes");
    }
}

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
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.ServiceLoader;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TestClustersTest {

    @Test
    void resolveName_prefersSystemPropertyThenEnvThenDefault() {
        assertThat(TestClusters.resolveName("kubeconfig", "podman-kind")).isEqualTo("kubeconfig");
        assertThat(TestClusters.resolveName("  kind  ", "podman-kind")).isEqualTo("kind");
        assertThat(TestClusters.resolveName(null, "podman-kind")).isEqualTo("podman-kind");
        assertThat(TestClusters.resolveName("   ", " podman-kind ")).isEqualTo("podman-kind");
        assertThat(TestClusters.resolveName(null, null)).isEqualTo(TestClusters.DEFAULT_BACKEND);
        assertThat(TestClusters.resolveName("", "  ")).isEqualTo(TestClusters.DEFAULT_BACKEND);
    }

    @Test
    void create_selectsFactoryProvidingName() {
        var selected = TestClusters.create("external", List.of(
                factory("k3s", "k3s-cluster"),
                factory("external", "external-cluster")
        ));
        assertThat(selected.name()).isEqualTo("external-cluster");
    }

    @Test
    void create_failsWithActionableMessageForUnknownBackend() {
        var factories = List.<TestClusterFactory>of(
                factory("k3s", "k3s-cluster"),
                factory("kubeconfig", "external-cluster")
        );

        assertThatThrownBy(() -> TestClusters.create("missing", factories))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown test cluster backend 'missing'")
                .hasMessageContaining("doorman.test.cluster")
                .hasMessageContaining("DOORMAN_TEST_CLUSTER");
    }

    @Test
    void serviceLoaderRegistersAllBuiltInBackends() {
        var factories = ServiceLoader.load(TestClusterFactory.class).stream()
                .map(ServiceLoader.Provider::get)
                .toList();

        assertThat(factories).anySatisfy(f -> assertThat(f.providesName("k3s")).isTrue());
        assertThat(factories).anySatisfy(f -> assertThat(f.providesName("kubeconfig")).isTrue());
        assertThat(factories).anySatisfy(f -> assertThat(f.providesName("kind")).isTrue());
        assertThat(factories).anySatisfy(f -> assertThat(f.providesName("podman-kind")).isTrue());
    }

    @Test
    void serviceLoaderCreatesNamedBackendsWithoutStartingThem() {
        assertThat(TestClusters.create("k3s").name()).isEqualTo("k3s");
        assertThat(TestClusters.create("kubeconfig").name()).isEqualTo("kubeconfig");
        assertThat(TestClusters.create("kind").name()).isEqualTo("kind");
        assertThat(TestClusters.create("podman-kind").name()).isEqualTo("podman-kind");
    }

    private static TestClusterFactory factory(String providedName, String clusterName) {
        return new TestClusterFactory() {
            @Override
            public boolean providesName(String name) {
                return providedName.equals(name);
            }

            @Override
            public TestCluster providerCluster(String name) {
                return new StubCluster(clusterName);
            }
        };
    }

    private static final class StubCluster implements TestCluster {
        private final String name;

        private StubCluster(String name) {
            this.name = name;
        }

        @Override public String name() { return name; }
        @Override public void start(String namespace) {}
        @Override public String namespace() { return null; }
        @Override public KubernetesClient client() { return null; }
        @Override public KubernetesConfig kubernetesConfig() { return null; }
        @Override public KubernetesFacade facade() { return null; }
        @Override public KubernetesFacade facade(DoormanConfig doormanConfig) { return null; }
        @Override public String hostAddressReachableFromPods() { return null; }
        @Override public int traefikHttpPort() { return 0; }
        @Override public String traefikMetricsUrl() { return null; }
        @Override public void close() {}
    }
}

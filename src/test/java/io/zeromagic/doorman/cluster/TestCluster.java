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

import java.nio.file.Path;

/**
 * Test-facing handle to a real Kubernetes cluster used by integration tests.
 *
 * <p>Implementations encapsulate all provider-specific concerns: cluster lifecycle, kubeconfig
 * discovery, networking to Traefik, cluster-reachable host addresses and image loading.
 * Test code should only depend on this interface (usually through {@link TestClusterExtension}).
 */
public interface TestCluster extends AutoCloseable {

    /** The provider name this cluster was created for (e.g. {@code k3s}, {@code kubeconfig}). */
    String name();

    /** Starts or connects to the cluster and prepares the Doorman CRD and the given namespace. */
    void start(String namespace) throws Exception;

    String namespace();

    KubernetesClient client();

    /** Configuration that lets production code connect to this cluster. */
    KubernetesConfig kubernetesConfig();

    KubernetesFacade facade();

    KubernetesFacade facade(DoormanConfig doormanConfig);

    /**
     * An IP address reachable from pods inside the cluster that forwards to this test JVM.
     * Used as Doorman's endpoint IP when running Doorman in-process.
     */
    String hostAddressReachableFromPods();

    /** Local port forwarding to Traefik's HTTP listener (port 80 inside the cluster). */
    int traefikHttpPort();

    /** Local URL for Traefik's Prometheus metrics endpoint. */
    String traefikMetricsUrl();

    /** Loads a container image tar into the cluster for deployed/blackbox tests. */
    default void importImage(Path imageTar, String imageName) throws Exception {
        throw new UnsupportedOperationException(
                "Test cluster backend '" + name() + "' does not support importing images");
    }

    @Override
    void close();
}

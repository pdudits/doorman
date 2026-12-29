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

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KubeconfigTestClusterTest {

    @AfterEach
    void clearProperty() {
        System.clearProperty(KubeconfigTestCluster.HOST_ADDRESS_PROPERTY);
    }

    @Test
    void hostAddressReachableFromPods_readsSystemPropertyOverride() {
        System.setProperty(KubeconfigTestCluster.HOST_ADDRESS_PROPERTY, "192.168.65.254");

        var cluster = new KubeconfigTestCluster();

        assertThat(cluster.hostAddressReachableFromPods()).isEqualTo("192.168.65.254");
    }

    @Test
    void hostAddressReachableFromPods_failsWithClearMessageWhenUnconfigured() {
        Assumptions.assumeTrue(System.getenv(KubeconfigTestCluster.HOST_ADDRESS_ENV) == null);
        System.clearProperty(KubeconfigTestCluster.HOST_ADDRESS_PROPERTY);

        var cluster = new KubeconfigTestCluster();

        assertThatThrownBy(cluster::hostAddressReachableFromPods)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(KubeconfigTestCluster.HOST_ADDRESS_PROPERTY)
                .hasMessageContaining(KubeconfigTestCluster.HOST_ADDRESS_ENV);
    }

    @Test
    void importImage_isUnsupportedWithActionableMessage() {
        var cluster = new KubeconfigTestCluster();

        assertThatThrownBy(() -> cluster.importImage(Path.of("doorman.tar"), "doorman:latest"))
                .isInstanceOf(UnsupportedOperationException.class)
                .hasMessageContaining("kubeconfig")
                .hasMessageContaining("does not support importing images");
    }
}

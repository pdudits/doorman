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
package io.zeromagic.doorman.kind;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class KindTestClusterTest {

    @Test
    void podmanKind_selectsPodmanProvider() {
        var cluster = new KindTestCluster("podman-kind");

        assertThat(cluster.name()).isEqualTo("podman-kind");
        assertThat(cluster.kindEnvironment())
                .containsEntry("KIND_EXPERIMENTAL_PROVIDER", "podman");
    }

    @Test
    void kind_leavesDefaultProviderSelectionAlone() {
        var cluster = new KindTestCluster("kind");

        assertThat(cluster.name()).isEqualTo("kind");
        assertThat(cluster.kindEnvironment()).isEmpty();
    }

    @Test
    void missingExecutable_failsWithActionableMessage() {
        assertThatThrownBy(() -> KindTestCluster.runCommand(
                List.of("definitely-missing-kind-binary"), Map.of(), "kind"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Failed to launch 'kind'")
                .hasMessageContaining("Is it installed and on PATH?");
    }
}

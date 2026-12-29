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
package io.zeromagic.doorman.kubernetes.events;

import io.fabric8.kubernetes.api.model.HasMetadata;
import io.fabric8.kubernetes.client.KubernetesClientException;
import io.fabric8.kubernetes.client.informers.ResourceEventHandler;
import io.zeromagic.doorman.kubernetes.TestKubernetesFacade;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ScalingPolicyInformerTest {

    @Test
    void start_ignoresNotFoundWhenScalingPolicyCrdMissing() {
        var informer = new ScalingPolicyInformer(List.of(), new FailingFacade(new KubernetesClientException("Not Found", 404, null)));

        assertThatCode(informer::start).doesNotThrowAnyException();
        assertThatCode(() -> informer.close()).doesNotThrowAnyException();
    }

    @Test
    void start_rethrowsNonNotFoundClientErrors() {
        var informer = new ScalingPolicyInformer(List.of(), new FailingFacade(new KubernetesClientException("Forbidden", 403, null)));

        assertThatThrownBy(informer::start)
                .isInstanceOf(KubernetesClientException.class)
                .hasMessageContaining("Forbidden");
    }

    private static final class FailingFacade extends TestKubernetesFacade {
        private final KubernetesClientException failure;

        private FailingFacade(KubernetesClientException failure) {
            this.failure = failure;
        }

        @Override
        public <T extends HasMetadata> AutoCloseable inform(
                Class<T> type, String namespace, String labelSelector, ResourceEventHandler<T> handler) {
            throw failure;
        }
    }
}


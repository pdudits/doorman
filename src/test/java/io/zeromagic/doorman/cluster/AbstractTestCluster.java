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

import io.zeromagic.doorman.cli.DoormanConfig;
import io.zeromagic.doorman.kubernetes.KubernetesClientFacadeAccessor;
import io.zeromagic.doorman.kubernetes.KubernetesFacade;

/** Shared {@link KubernetesFacade} construction for cluster backends. */
public abstract class AbstractTestCluster implements TestCluster {

    @Override
    public KubernetesFacade facade() {
        return KubernetesClientFacadeAccessor.create(kubernetesConfig());
    }

    @Override
    public KubernetesFacade facade(DoormanConfig doormanConfig) {
        return KubernetesClientFacadeAccessor.create(kubernetesConfig(), doormanConfig);
    }
}

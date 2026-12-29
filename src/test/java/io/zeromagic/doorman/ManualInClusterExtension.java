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
package io.zeromagic.doorman;

import io.zeromagic.doorman.cluster.TestClusterExtension;

/**
 * JUnit 5 extension for manual integration tests against a real, pre-existing cluster
 * configured in the ambient kubeconfig. Always selects the {@code kubeconfig} backend,
 * regardless of {@code doorman.test.cluster}.
 */
public class ManualInClusterExtension extends TestClusterExtension {

    public ManualInClusterExtension(String namespace) {
        super(namespace, "kubeconfig");
    }
}

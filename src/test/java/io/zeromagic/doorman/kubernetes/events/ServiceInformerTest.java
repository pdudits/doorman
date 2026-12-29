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

import io.fabric8.kubernetes.api.model.Service;
import io.fabric8.kubernetes.api.model.ServiceBuilder;
import io.zeromagic.doorman.kubernetes.TestKubernetesFacade;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ServiceInformerTest {

    @Test
    void informerDeliversServiceAddUpdateDeleteEvents() throws Exception {
        var facade = new TestKubernetesFacade();
        var events = new ArrayList<String>();
        var listener = new ServiceEvents() {
            @Override public void onServiceChanged(Service service) {
                events.add("changed:" + service.getMetadata().getName());
            }
            @Override public void onServiceDeleted(Service service) {
                events.add("deleted:" + service.getMetadata().getName());
            }
        };
        var informer = new ServiceInformer(List.of(listener), facade);
        informer.start();

        var service = service("svc");
        facade.fireAdd(service);
        var updated = service("svc");
        updated.getMetadata().setResourceVersion("2");
        facade.fireUpdate(service, updated);
        facade.fireDelete(updated);

        assertThat(events).containsExactly("changed:svc", "changed:svc", "deleted:svc");
        informer.close();
    }

    private static Service service(String name) {
        return new ServiceBuilder()
                .withNewMetadata().withNamespace("ns").withName(name).endMetadata()
                .withNewSpec().endSpec()
                .build();
    }
}

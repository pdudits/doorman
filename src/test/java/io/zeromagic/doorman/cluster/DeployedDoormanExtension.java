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

import io.fabric8.kubernetes.api.model.EnvVarBuilder;
import io.fabric8.kubernetes.api.model.EnvVarSourceBuilder;
import io.fabric8.kubernetes.api.model.ObjectFieldSelectorBuilder;
import io.fabric8.kubernetes.api.model.apps.DeploymentBuilder;
import io.fabric8.kubernetes.client.dsl.LogWatch;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.file.Path;
import java.util.Map;

/**
 * Generic extension that deploys a real Doorman pod into the configured test cluster for
 * blackbox end-to-end tests — no in-process Doorman components.
 *
 * <p>Requires the {@code blackbox} Maven profile which saves the Doorman image tar and sets the
 * {@code doorman.image.tar} system property. The backend must support image import.
 */
public class DeployedDoormanExtension extends TestClusterExtension {

    private static final Logger LOG = LoggerFactory.getLogger(DeployedDoormanExtension.class);
    private static final Logger DOORMAN_LOG = LoggerFactory.getLogger("doorman-pod");

    static final String DOORMAN_IMAGE = "docker.io/pdudits/doorman:latest";
    static final String DOORMAN_NAMESPACE = "doorman-system";

    private final String idleTimeout;

    public DeployedDoormanExtension(String testNamespace, String idleTimeout) {
        super(testNamespace);
        this.idleTimeout = idleTimeout;
    }

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        super.beforeAll(context);
        importDoormanImage();
        applyDeployManifests();
        createDoormanDeployment();
        awaitPodReady(DOORMAN_NAMESPACE, "app=doorman", 120);
        watchDoormanLogs();
    }

    private void importDoormanImage() throws Exception {
        String tarPath = System.getProperty("doorman.image.tar");
        if (tarPath == null || tarPath.isBlank()) {
            throw new IllegalStateException(
                    "System property 'doorman.image.tar' is not set. " +
                    "Run with the 'blackbox' Maven profile: mvn verify -P blackbox");
        }
        LOG.info("Importing Doorman image tar {} via {} backend", tarPath, cluster().name());
        importImage(Path.of(tarPath), DOORMAN_IMAGE);
    }

    private void applyDeployManifests() {
        for (var manifest : new String[]{"namespace.yaml", "serviceaccount.yaml", "rbac.yaml"}) {
            try (var is = getClass().getClassLoader().getResourceAsStream(manifest)) {
                if (is == null) throw new IllegalStateException(manifest + " not found on classpath");
                client().load(is).create();
                LOG.info("Applied {}", manifest);
            } catch (Exception e) {
                throw new IllegalStateException("Failed to apply " + manifest, e);
            }
        }
    }

    private void createDoormanDeployment() {
        String version = System.getProperty("doorman.version", "1.0-SNAPSHOT");
        client().apps().deployments().inNamespace(DOORMAN_NAMESPACE).resource(
                new DeploymentBuilder()
                        .withNewMetadata()
                            .withName("doorman")
                            .withNamespace(DOORMAN_NAMESPACE)
                        .endMetadata()
                        .withNewSpec()
                            .withReplicas(1)
                            .withNewSelector().withMatchLabels(Map.of("app", "doorman")).endSelector()
                            .withNewTemplate()
                                .withNewMetadata().withLabels(Map.of("app", "doorman")).endMetadata()
                                .withNewSpec()
                                    .withServiceAccountName("doorman")
                                    .addNewContainer()
                                        .withName("doorman")
                                        .withImage(DOORMAN_IMAGE)
                                        .withImagePullPolicy("Never")
                                        .withCommand("java", "-cp",
                                            "/app/lib/*:/app/doorman-" + version + ".jar",
                                            "io.zeromagic.doorman.Main")
                                        .withArgs(
                                            "--traefik-namespace=kube-system",
                                            "--traefik-label-selector=app.kubernetes.io/name=traefik",
                                            "--idle-timeout=" + idleTimeout,
                                            "--metrics-poll-interval=2s",
                                            "--scale-up-timeout=30s",
                                            "--disable-legacy-endpoints"
                                        )
                                        .withEnv(new EnvVarBuilder()
                                                .withName("POD_IP")
                                                .withValueFrom(new EnvVarSourceBuilder()
                                                        .withFieldRef(new ObjectFieldSelectorBuilder()
                                                                .withFieldPath("status.podIP")
                                                                .build())
                                                        .build())
                                                .build())
                                        .addNewPort().withContainerPort(8080).endPort()
                                    .endContainer()
                                .endSpec()
                            .endTemplate()
                        .endSpec()
                        .build()
        ).create();
        LOG.info("Created Doorman deployment in {} (image: {}, version: {})",
                DOORMAN_NAMESPACE, DOORMAN_IMAGE, version);
    }

    private void watchDoormanLogs() {
        var pods = client().pods().inNamespace(DOORMAN_NAMESPACE)
                .withLabel("app", "doorman").list().getItems();
        pods.forEach(pod -> {
            var name = pod.getMetadata().getName();
            Thread.ofVirtual().name("log-" + name).start(() ->
                    pumpDoormanLog(name, client().pods().resource(pod).watchLog()));
        });
    }

    private void pumpDoormanLog(String podName, LogWatch logWatch) {
        try (var reader = new BufferedReader(new InputStreamReader(logWatch.getOutput()))) {
            String line;
            while ((line = reader.readLine()) != null) {
                DOORMAN_LOG.info("[{}] {}", podName, line);
            }
        } catch (IOException e) {
            LOG.debug("Doorman log stream for {} ended", podName, e);
        }
    }
}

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
package io.zeromagic.doorman.e2e;

import io.fabric8.kubernetes.api.model.discovery.v1.EndpointSlice;
import io.zeromagic.doorman.cluster.DoormanSystemHarness;
import io.zeromagic.doorman.cluster.HttpRequestRetry;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2E test verifying Doorman recovers after an in-process restart while a service is scaled down.
 *
 * <p>Flow: scale down → stop Doorman → start a fresh Doorman instance against the same cluster →
 * verify endpoint re-registration with the new proxy port → request through Traefik is held and
 * gets HTTP 307 after scale-up → follow redirect to reach echo.
 */
class RestartWhileDownE2EIT {

    private static final Logger LOG = LoggerFactory.getLogger(RestartWhileDownE2EIT.class);

    @RegisterExtension
    static final DoormanSystemHarness HARNESS = new DoormanSystemHarness("e2e-restart-down", "10s", "2s");

    private final HttpClient followRedirects = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    private final HttpClient noRedirects = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Test
    void restart_while_scaled_down_reregisters_endpoint_and_serves_request() throws Exception {
        String ns = HARNESS.namespace();
        String appName = "echo-restart";
        String policyName = appName;
        String host = appName + ".test";
        String sliceName = "doorman-" + appName;

        LOG.info("=== Phase 1: Setup — deploying echo app, ingress, and scaling policy ===");
        HARNESS.deployEchoApp(ns, appName);
        HARNESS.createIngress(ns, host, appName);
        HARNESS.createScalingPolicy(ns, policyName, appName, appName, appName);
        HARNESS.awaitPodReady(ns, "app=" + appName, 120);

        String traefikBase = "http://" + host + ":" + HARNESS.traefikHttpPort();
        var baselineResp = HttpRequestRetry.sendUntil(
                followRedirects,
                URI.create(traefikBase + "/baseline"),
                "baseline GET to echo",
                Duration.ofSeconds(60),
                Duration.ofSeconds(15),
                status -> status == 200);
        assertThat(baselineResp.statusCode())
                .as("baseline GET to echo should return 200")
                .isEqualTo(200);

        LOG.info("=== Phase 2: Waiting for ScaledDown and Doorman endpoint registration ===");
        HARNESS.awaitScalingPolicyPhase(ns, policyName, ScalingPolicyPhase.ScaledDown, 60);
        HARNESS.awaitDeploymentReplicas(ns, appName, 0, 15);
        int firstProxyPort = HARNESS.proxyPort();
        awaitEndpointSlicePort(ns, sliceName, firstProxyPort, 15);

        LOG.info("=== Phase 3: Restarting Doorman in-process while service is scaled down ===");
        HARNESS.restartDoorman();
        int restartedProxyPort = HARNESS.proxyPort();
        assertThat(restartedProxyPort)
                .as("restarted Doorman should bind a new proxy port")
                .isNotEqualTo(firstProxyPort);

        awaitEndpointSlicePort(ns, sliceName, restartedProxyPort, 15);
        assertThat(HARNESS.scope()).isNotNull();
        assertThat(HARNESS.client().resources(io.zeromagic.doorman.kubernetes.crd.ScalingPolicy.class)
                .inNamespace(ns).withName(policyName).get().getStatus().getPhase())
                .as("service should remain ScaledDown after Doorman restart")
                .isEqualTo(ScalingPolicyPhase.ScaledDown);

        LOG.info("=== Phase 4: Sending request after restart — should be held and return 307 ===");
        var heldResp = HttpRequestRetry.sendUntil(
                noRedirects,
                URI.create(traefikBase + "/after-restart"),
                "request after Doorman restart",
                Duration.ofSeconds(240),
                Duration.ofSeconds(120),
                status -> status == 307);
        assertThat(heldResp.statusCode())
                .as("held request after restart should receive HTTP 307")
                .isEqualTo(307);
        String location = heldResp.headers().firstValue("Location").orElse(null);
        assertThat(location).as("307 response must include Location header").isNotBlank();
        assertThat(location).contains("/after-restart");

        LOG.info("=== Phase 5: ScalingPolicy returns to Running and redirect target serves echo ===");
        HARNESS.awaitScalingPolicyPhase(ns, policyName, ScalingPolicyPhase.Running, 60);
        var echoResp = HttpRequestRetry.sendUntil(
                followRedirects,
                URI.create(location),
                "redirected request after restart",
                Duration.ofSeconds(60),
                Duration.ofSeconds(15),
                status -> status == 200);
        assertThat(echoResp.statusCode())
                .as("redirect target should eventually return 200")
                .isEqualTo(200);
        LOG.info("=== Restart while scaled down completed successfully ===");
    }

    private void awaitEndpointSlicePort(String ns, String sliceName, int expectedPort, int timeoutSeconds)
            throws InterruptedException {
        Instant deadline = Instant.now().plusSeconds(timeoutSeconds);
        EndpointSlice last = null;
        while (Instant.now().isBefore(deadline)) {
            last = HARNESS.client().discovery().v1().endpointSlices()
                    .inNamespace(ns).withName(sliceName).get();
            if (last != null && last.getPorts() != null
                    && last.getPorts().stream().anyMatch(p -> Integer.valueOf(expectedPort).equals(p.getPort()))) {
                return;
            }
            Thread.sleep(250);
        }
        throw new AssertionError("EndpointSlice " + sliceName + " did not contain port " + expectedPort
                + " within " + timeoutSeconds + "s; last=" + last);
    }
}

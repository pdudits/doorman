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
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2E scenario C from TASK-013.07: when a scale-up does not complete before the configured
 * timeout, all held requests receive HTTP 503.
 */
class ScaleUpTimeoutE2EIT {

    private static final Logger LOG = LoggerFactory.getLogger(ScaleUpTimeoutE2EIT.class);

    @RegisterExtension
    static final DoormanSystemHarness HARNESS = new DoormanSystemHarness(
            "e2e-scale-up-timeout", "5s", "500ms", "500ms");

    private final HttpClient followRedirects = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    private final HttpClient noRedirects = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Test
    void scale_up_timeout_returns_503_to_all_held_requests() throws Exception {
        String ns = HARNESS.namespace();
        String appName = "echo-timeout";
        String policyName = appName;
        String host = appName + ".test";
        String traefikBase = "http://" + host + ":" + HARNESS.traefikHttpPort();
        var client = HARNESS.client();

        LOG.info("=== Setup: deploy echo app, wait ready, then create 5s idle policy ===");
        HARNESS.deployEchoApp(ns, appName);
        HARNESS.createIngress(ns, host, appName);
        HARNESS.awaitPodReady(ns, "app=" + appName, 120);
        HARNESS.createScalingPolicy(ns, policyName, appName, appName, appName, "5s");

        var baseline = HttpRequestRetry.sendUntil(
                followRedirects,
                URI.create(traefikBase + "/baseline"),
                "baseline GET to echo",
                Duration.ofSeconds(60),
                Duration.ofSeconds(15),
                status -> status == 200);
        assertThat(baseline.statusCode()).isEqualTo(200);

        HARNESS.awaitScalingPolicyPhase(ns, policyName, ScalingPolicyPhase.ScaledDown, 60);
        HARNESS.awaitDeploymentReplicas(ns, appName, 0, 15);

        // Make subsequent scale-up never become ready.
        var deployment = client.apps().deployments().inNamespace(ns).withName(appName).get();
        deployment.getSpec().getTemplate().getSpec().getContainers().get(0)
                .setImage("example.invalid/doorman-never-ready:latest");
        client.apps().deployments().inNamespace(ns).resource(deployment).update();

        int requestCount = 3;
        LOG.info("=== Sending {} concurrent requests with 500ms scale-up timeout ===", requestCount);
        var startGate = new CountDownLatch(1);
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < requestCount; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    startGate.await();
                    return HttpRequestRetry.sendUntilResponse(
                            noRedirects,
                            URI.create(traefikBase + "/timeout-" + index),
                            "held request " + index,
                            Duration.ofSeconds(60),
                            Duration.ofSeconds(10),
                            response -> response.statusCode() == 503
                                    && response.body() != null
                                    && response.body().contains("Service Unavailable"));
                }));
            }
            startGate.countDown();
            for (int i = 0; i < requestCount; i++) {
                var response = futures.get(i).get();
                assertThat(response.statusCode())
                        .as("held request %d should time out with 503", i)
                        .isEqualTo(503);
                assertThat(response.body())
                        .as("503 should come from Doorman, not Traefik")
                        .contains("Service Unavailable");
                assertThat(response.headers().firstValue("Server")).contains("Doorman");
            }
        } finally {
            executor.shutdownNow();
        }
    }
}

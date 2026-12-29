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

import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.zeromagic.doorman.cluster.DoormanSystemHarness;
import io.zeromagic.doorman.cluster.HttpRequestRetry;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicy;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.RegisterExtension;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * E2E edge cases complementing the happy path:
 * <ul>
 *   <li>Deployment rollout resets the idle timer and blocks scale-down until convergence.</li>
 *   <li>Concurrent requests while ScaledDown all receive 307 after a single scale-up.</li>
 * </ul>
 */
class EdgeCasesE2EIT {

    private static final Logger LOG = LoggerFactory.getLogger(EdgeCasesE2EIT.class);

    @RegisterExtension
    static final DoormanSystemHarness HARNESS = new DoormanSystemHarness(
            "e2e-edge-cases", "30s", "500ms");

    private final HttpClient followRedirects = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.ALWAYS)
            .build();

    private final HttpClient noRedirects = HttpClient.newBuilder()
            .followRedirects(HttpClient.Redirect.NEVER)
            .build();

    @Test
    void deployment_rollout_resets_idle_timer_and_prevents_scale_down_until_complete() throws Exception {
        String ns = HARNESS.namespace();
        String appName = "echo-rollout";
        String policyName = appName;
        String host = appName + ".test";
        var client = HARNESS.client();

        LOG.info("=== Setup: deploy echo app, wait ready, then create 5s idle policy ===");
        HARNESS.deployEchoApp(ns, appName);
        HARNESS.createIngress(ns, host, appName);
        HARNESS.awaitPodReady(ns, "app=" + appName, 120);
        HARNESS.createScalingPolicy(ns, policyName, appName, appName, appName, "5s");

        String traefikBase = "http://" + host + ":" + HARNESS.traefikHttpPort();
        var baseline = HttpRequestRetry.sendUntil(
                followRedirects,
                URI.create(traefikBase + "/baseline"),
                "baseline GET to echo",
                Duration.ofSeconds(60),
                Duration.ofSeconds(15),
                status -> status == 200);
        assertThat(baseline.statusCode()).isEqualTo(200);

        // Let the idle timer approach its 5s expiry before starting a rollout.
        Thread.sleep(3_000);
        assertThat(currentPhase(client, ns, policyName))
                .as("service should still be Running before rollout")
                .isEqualTo(ScalingPolicyPhase.Running);

        var deployment = client.apps().deployments().inNamespace(ns).withName(appName).get();
        long previousGeneration = deployment.getMetadata().getGeneration();
        var annotations = deployment.getSpec().getTemplate().getMetadata().getAnnotations();
        if (annotations == null) annotations = new HashMap<>();
        annotations.put("doorman.test/rollout", Long.toString(System.nanoTime()));
        deployment.getSpec().getTemplate().getMetadata().setAnnotations(annotations);
        var updated = client.apps().deployments().inNamespace(ns).resource(deployment).update();
        long rolloutGeneration = updated.getMetadata().getGeneration();
        assertThat(rolloutGeneration).isGreaterThan(previousGeneration);

        LOG.info("=== Waiting for rollout generation {} to converge without scale-down ===", rolloutGeneration);
        Instant deadline = Instant.now().plusSeconds(60);
        boolean converged = false;
        while (Instant.now().isBefore(deadline)) {
            assertThat(currentPhase(client, ns, policyName))
                    .as("must not scale down during deployment rollout")
                    .isNotEqualTo(ScalingPolicyPhase.ScaledDown);
            var current = client.apps().deployments().inNamespace(ns).withName(appName).get();
            if (isRolloutComplete(current, rolloutGeneration)) {
                converged = true;
                break;
            }
            Thread.sleep(100);
        }
        assertThat(converged).as("deployment rollout should converge within 60s").isTrue();
        Instant rolloutCompletedAt = Instant.now();

        // Idle timer restarted at rollout completion: still Running shortly after convergence.
        Thread.sleep(2_500);
        assertThat(currentPhase(client, ns, policyName))
                .as("service must not scale down immediately after rollout completes")
                .isEqualTo(ScalingPolicyPhase.Running);

        HARNESS.awaitScalingPolicyPhase(ns, policyName, ScalingPolicyPhase.ScaledDown, 20);
        long idleMillisBeforeScaleDown = Duration.between(rolloutCompletedAt, Instant.now()).toMillis();
        assertThat(idleMillisBeforeScaleDown)
                .as("idle timer should have restarted after rollout completion")
                .isGreaterThanOrEqualTo(3_000L);
    }

    @Test
    void concurrent_requests_while_scaled_down_all_receive_307() throws Exception {
        String ns = HARNESS.namespace();
        String appName = "echo-concurrent";
        String policyName = appName;
        String host = appName + ".test";
        String traefikBase = "http://" + host + ":" + HARNESS.traefikHttpPort();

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

        int requestCount = 10;
        LOG.info("=== Sending {} concurrent requests while ScaledDown ===", requestCount);
        var startGate = new CountDownLatch(1);
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        List<Future<HttpResponse<String>>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < requestCount; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    startGate.await();
                    return sendUntil307(
                            URI.create(traefikBase + "/concurrent-" + index),
                            "concurrent request " + index,
                            Duration.ofSeconds(180));
                }));
            }
            startGate.countDown();
            for (int i = 0; i < requestCount; i++) {
                var response = futures.get(i).get();
                assertThat(response.statusCode())
                        .as("concurrent request %d should receive 307", i)
                        .isEqualTo(307);
                assertThat(response.headers().firstValue("Location").orElse(""))
                        .as("concurrent request %d should redirect back to its own path", i)
                        .contains("/concurrent-" + i);
            }
        } finally {
            executor.shutdownNow();
        }

        HARNESS.awaitScalingPolicyPhase(ns, policyName, ScalingPolicyPhase.Running, 60);
    }

    private HttpResponse<String> sendUntil307(URI uri, String description, Duration timeout) throws Exception {
        Instant deadline = Instant.now().plus(timeout);
        HttpResponse<String> lastResponse = null;
        Exception lastError = null;
        int attempt = 0;
        while (Instant.now().isBefore(deadline)) {
            attempt++;
            try {
                var response = noRedirects.send(
                        HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(120)).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                lastResponse = response;
                if (response.statusCode() == 307) {
                    if (attempt > 1) {
                        LOG.info("{} succeeded on attempt {}", description, attempt);
                    }
                    return response;
                }
                LOG.warn("{} attempt {} returned HTTP {} '{}' — retrying",
                        description, attempt, response.statusCode(),
                        response.body().lines().findFirst().orElse(""));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                lastError = e;
                LOG.warn("{} attempt {} failed: {} — retrying", description, attempt, e.toString());
            }
            Thread.sleep(250);
        }
        if (lastResponse != null) return lastResponse;
        throw new AssertionError(description + " did not receive 307 within " + timeout, lastError);
    }

    private static ScalingPolicyPhase currentPhase(
            io.fabric8.kubernetes.client.KubernetesClient client, String ns, String policyName) {
        var policy = client.resources(ScalingPolicy.class)
                .inNamespace(ns).withName(policyName).get();
        return policy == null || policy.getStatus() == null ? null : policy.getStatus().getPhase();
    }

    private static boolean isRolloutComplete(Deployment deployment, long generation) {
        var status = deployment.getStatus();
        if (status == null) return false;
        int desired = deployment.getSpec().getReplicas() != null
                ? deployment.getSpec().getReplicas() : 1;
        long observed = status.getObservedGeneration() != null ? status.getObservedGeneration() : 0;
        int replicas = status.getReplicas() != null ? status.getReplicas() : 0;
        int updated = status.getUpdatedReplicas() != null ? status.getUpdatedReplicas() : 0;
        int ready = status.getReadyReplicas() != null ? status.getReadyReplicas() : 0;
        return observed >= generation
                && replicas == desired
                && updated == desired
                && ready >= desired;
    }
}

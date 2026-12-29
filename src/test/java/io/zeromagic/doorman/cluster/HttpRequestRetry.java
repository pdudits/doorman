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

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.function.IntPredicate;
import java.util.function.Predicate;

/**
 * Sends HTTP requests with retries so E2E tests don't depend on fixed sleeps while the
 * ingress controller observes Ingress/EndpointSlice changes and propagates them.
 */
public final class HttpRequestRetry {

    private static final Logger LOG = LoggerFactory.getLogger(HttpRequestRetry.class);
    private static final Duration RETRY_DELAY = Duration.ofSeconds(1);

    private HttpRequestRetry() {}

    public static HttpResponse<String> sendUntil(HttpClient http, URI uri, String description,
                                                 Duration overallTimeout, Duration requestTimeout,
                                                 IntPredicate acceptedStatus) throws Exception {
        return sendUntilResponse(http, uri, description, overallTimeout, requestTimeout,
                response -> acceptedStatus.test(response.statusCode()));
    }

    public static HttpResponse<String> sendUntilResponse(HttpClient http, URI uri, String description,
                                                         Duration overallTimeout, Duration requestTimeout,
                                                         Predicate<HttpResponse<String>> acceptedResponse)
            throws Exception {
        Instant deadline = Instant.now().plus(overallTimeout);
        int attempt = 0;
        HttpResponse<String> lastResponse = null;
        Exception lastError = null;

        while (Instant.now().isBefore(deadline)) {
            attempt++;
            try {
                var response = http.send(
                        HttpRequest.newBuilder(uri).timeout(requestTimeout).GET().build(),
                        HttpResponse.BodyHandlers.ofString());
                lastResponse = response;
                if (acceptedResponse.test(response)) {
                    if (attempt > 1) {
                        LOG.info("{} succeeded on attempt {}", description, attempt);
                    }
                    return response;
                }
                LOG.warn("{} attempt {} returned HTTP {} '{}' — retrying",
                        description, attempt, response.statusCode(), abbreviate(response.body()));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw e;
            } catch (Exception e) {
                lastError = e;
                LOG.warn("{} attempt {} failed: {} — retrying",
                        description, attempt, e.toString());
            }
            Thread.sleep(RETRY_DELAY.toMillis());
        }

        if (lastResponse != null) {
            return lastResponse;
        }
        throw new AssertionError(description + " did not succeed within " + overallTimeout, lastError);
    }

    private static String abbreviate(String body) {
        if (body == null) return "";
        return body.length() <= 200 ? body : body.substring(0, 200) + "...";
    }
}

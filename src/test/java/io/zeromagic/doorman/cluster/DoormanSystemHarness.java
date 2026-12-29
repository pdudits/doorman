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

import io.avaje.inject.BeanScope;
import io.zeromagic.doorman.cli.CliArgs;
import io.zeromagic.doorman.cli.DoormanConfig;
import io.zeromagic.doorman.cli.KubernetesConfig;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import org.junit.jupiter.api.extension.AfterAllCallback;
import org.junit.jupiter.api.extension.BeforeAllCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import picocli.CommandLine;

import java.net.ServerSocket;

/**
 * JUnit 5 extension that starts the configured {@link TestCluster} backend and wires the full
 * Doorman component graph in-process against it.
 *
 * <p>Usage:
 * <pre>{@code
 * @RegisterExtension
 * static final DoormanSystemHarness HARNESS = new DoormanSystemHarness("my-ns");
 * }</pre>
 */
public class DoormanSystemHarness extends TestClusterExtension implements BeforeAllCallback, AfterAllCallback {

    private static final Logger LOG = LoggerFactory.getLogger(DoormanSystemHarness.class);

    private static final String DEFAULT_IDLE_TIMEOUT = "30s";
    private static final String DEFAULT_POLL_INTERVAL = "2s";
    private static final String DEFAULT_SCALE_UP_TIMEOUT = "30s";

    private final String idleTimeout;
    private final String pollInterval;
    private final String scaleUpTimeout;

    private BeanScope scope;
    private int proxyPort;

    public DoormanSystemHarness(String namespace) {
        this(namespace, DEFAULT_IDLE_TIMEOUT, DEFAULT_POLL_INTERVAL, DEFAULT_SCALE_UP_TIMEOUT);
    }

    public DoormanSystemHarness(String namespace, String idleTimeout, String pollInterval) {
        this(namespace, idleTimeout, pollInterval, DEFAULT_SCALE_UP_TIMEOUT);
    }

    public DoormanSystemHarness(String namespace, String idleTimeout, String pollInterval,
                                String scaleUpTimeout) {
        super(namespace);
        this.idleTimeout = idleTimeout;
        this.pollInterval = pollInterval;
        this.scaleUpTimeout = scaleUpTimeout;
    }

    @Override
    public void beforeAll(ExtensionContext context) throws Exception {
        super.beforeAll(context);
        startDoorman();
    }

    @Override
    public void afterAll(ExtensionContext context) {
        try {
            stopDoorman();
        } finally {
            super.afterAll(context);
        }
    }

    /**
     * Stops and restarts the in-process Doorman components while keeping the same test cluster
     * and namespace. A fresh free proxy port is used on each start so endpoint re-registration
     * is observable.
     */
    public void restartDoorman() throws Exception {
        stopDoorman();
        startDoorman();
    }

    private void startDoorman() throws Exception {
        int previousPort = proxyPort;
        do {
            proxyPort = findFreePort();
        } while (proxyPort == previousPort);
        LOG.info("Doorman proxy will bind to port {}", proxyPort);

        String hostAddress = hostAddressReachableFromPods();
        LOG.info("Using podIp={} (host address reachable from {} backend)",
                hostAddress, cluster().name());

        var args = new CliArgs();
        new CommandLine(args).parseArgs(
                "--pod-ip",                hostAddress,
                "--proxy-port",            String.valueOf(proxyPort),
                "--traefik-metrics-url",   traefikMetricsUrl(),
                "--idle-timeout",          idleTimeout,
                "--metrics-poll-interval", pollInterval,
                "--scale-up-timeout",      scaleUpTimeout,
                "--disable-legacy-endpoints"
        );

        scope = BeanScope.builder()
                .beans(args)
                .bean(KubernetesConfig.class, kubernetesConfig())
                .build();

        LOG.info("DoormanSystemHarness started — backend={}, proxy port={}, podIp={}",
                cluster().name(), proxyPort, hostAddress);
    }

    private void stopDoorman() {
        if (scope != null) {
            scope.close();
            scope = null;
            LOG.info("DoormanSystemHarness stopped");
        }
    }

    /** The port that {@code ProxyServer} is listening on. */
    public int proxyPort() {
        return proxyPort;
    }

    /** The running {@link BeanScope} — use to access singletons for assertions. */
    public BeanScope scope() {
        return scope;
    }

    /**
     * Creates a headless Service (ClusterIP, no selector) and a matching Endpoints resource
     * pointing to the Doorman proxy running in the test JVM.
     */
    public void createProxyService(String namespace, String name) {
        var config = scope.get(DoormanConfig.class);
        super.createProxyService(namespace, name, config);
    }

    public void reconciliationSleep() throws Exception {
        Thread.sleep(scope.get(DoormanConfig.class).propagationDelay());
    }

    private static int findFreePort() throws Exception {
        try (var s = new ServerSocket(0)) {
            return s.getLocalPort();
        }
    }
}

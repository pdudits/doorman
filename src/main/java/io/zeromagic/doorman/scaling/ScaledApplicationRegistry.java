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
package io.zeromagic.doorman.scaling;

import io.fabric8.kubernetes.api.model.apps.Deployment;
import io.zeromagic.doorman.cli.DurationParser;
import io.zeromagic.doorman.cli.TraefikConfig;
import io.zeromagic.doorman.kubernetes.DeploymentStateReader;
import io.zeromagic.doorman.kubernetes.ScalingPolicyEventRecorder;
import io.zeromagic.doorman.kubernetes.ScalingPolicyStatusPatcher;
import io.zeromagic.doorman.kubernetes.ServiceScaler;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicy;
import io.zeromagic.doorman.kubernetes.crd.ScalingPolicyPhase;
import io.zeromagic.doorman.kubernetes.events.DeploymentEvents;
import io.zeromagic.doorman.kubernetes.events.ScalingPolicyEvents;
import jakarta.inject.Singleton;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Central registry of all managed applications. Implements all four watcher
 * event interfaces and delegates state transitions to {@link ScaledApplication}.
 * After each transition this class calls the appro\priate side-effect interface:
 * {@link ScalingPolicyStatusPatcher}, {@link ServiceScaler}, or {@link EndpointRegistrar}.
 */
@Singleton
public class ScaledApplicationRegistry
        implements ScalingPolicyEvents, DeploymentEvents {

    private static final Logger LOG = LoggerFactory.getLogger(ScaledApplicationRegistry.class);

    private final ConcurrentHashMap<String, ScaledApplication> byPolicyKey = new ConcurrentHashMap<>();
    /**
     * namespace/deploymentName → policyKey
     */
    private final ConcurrentHashMap<String, String> deploymentIndex = new ConcurrentHashMap<>();
    /**
     * namespace/serviceName → policyKey
     */
    private final ConcurrentHashMap<String, String> serviceIndex = new ConcurrentHashMap<>();

    private final ScalingPolicyStatusPatcher statusPatcher;
    private final ServiceScaler scaler;
    private final EndpointRegistrar registrar;
    private final DeploymentStateReader deploymentReader;
    private final ScalingPolicyEventRecorder eventRecorder;
    private final Duration globalIdleTimeout;

    @jakarta.inject.Inject
    public ScaledApplicationRegistry(ScalingPolicyStatusPatcher statusPatcher,
                                     ServiceScaler scaler,
                                     EndpointRegistrar registrar,
                                     DeploymentStateReader deploymentReader,
                                     ScalingPolicyEventRecorder eventRecorder,
                                     TraefikConfig traefikConfig) {
        this(statusPatcher, scaler, registrar, deploymentReader, eventRecorder,
                DurationParser.parse(traefikConfig.idleTimeout()));
    }

    /**
     * Test constructor — accepts a pre-parsed global idle timeout and no-op event recorder.
     */
    public ScaledApplicationRegistry(ScalingPolicyStatusPatcher statusPatcher,
                                     ServiceScaler scaler,
                                     EndpointRegistrar registrar,
                                     DeploymentStateReader deploymentReader,
                                     Duration globalIdleTimeout) {
        this(statusPatcher, scaler, registrar, deploymentReader,
                ScalingPolicyEventRecorder.NO_OP, globalIdleTimeout);
    }

    public ScaledApplicationRegistry(ScalingPolicyStatusPatcher statusPatcher,
                                     ServiceScaler scaler,
                                     EndpointRegistrar registrar,
                                     DeploymentStateReader deploymentReader,
                                     ScalingPolicyEventRecorder eventRecorder,
                                     Duration globalIdleTimeout) {
        this.statusPatcher = statusPatcher;
        this.scaler = scaler;
        this.registrar = registrar;
        this.deploymentReader = deploymentReader;
        this.eventRecorder = eventRecorder;
        this.globalIdleTimeout = globalIdleTimeout;
    }

    // -------------------------------------------------------------------------
    // ScalingPolicyEvents
    // -------------------------------------------------------------------------

    @Override
    public void onPolicyAdded(ScalingPolicy policy) {
        var meta = policy.getMetadata();
        var spec = policy.getSpec();
        var policyKey = policyKey(meta.getNamespace(), meta.getName());

        var deployState = deploymentReader.read(meta.getNamespace(), spec.getDeploymentName());
        var existingPhase = policy.getStatus() != null ? policy.getStatus().getPhase() : null;
        var existingTarget = policy.getStatus() != null ? policy.getStatus().getTargetReplicas() : null;

        ServiceState initialState = determineInitialState(deployState, existingPhase);
        int targetReplicas = resolveTargetReplicas(existingTarget, deployState);

        var snapshot = new ScaledApplication.Snapshot(
                meta.getNamespace(), meta.getName(),
                spec.getServiceName(), spec.getDeploymentName(),
                targetReplicas,
                resolveIdleTimeout(spec.getIdleTimeout()),
                meta.getUid());

        var app = new ScaledApplication(snapshot, initialState);
        byPolicyKey.put(policyKey, app);
        deploymentIndex.put(deploymentKey(meta.getNamespace(), spec.getDeploymentName()), policyKey);
        serviceIndex.put(serviceKey(meta.getNamespace(), spec.getServiceName()), policyKey);

        patchStatus(app);
        if (initialState instanceof ServiceState.ScaledDown) {
            registrar.register(meta.getNamespace(), spec.getServiceName());
        }
        recordStateEvent(app, initialState);
        LOG.info("Registered {}/{} → {} (target={})",
                meta.getNamespace(), meta.getName(),
                initialState.getClass().getSimpleName(), targetReplicas);
    }

    @Override
    public void onPolicyUpdated(ScalingPolicy oldPolicy, ScalingPolicy newPolicy) {
        var meta = newPolicy.getMetadata();
        var app = byPolicyKey.get(policyKey(meta.getNamespace(), meta.getName()));
        if (app == null) return;
        var spec = newPolicy.getSpec();
        var old = app.snapshot();
        if (!old.serviceName().equals(spec.getServiceName())
                || !old.deploymentName().equals(spec.getDeploymentName())) {
            // Spec changed — reindex
            deploymentIndex.remove(deploymentKey(old.namespace(), old.deploymentName()));
            serviceIndex.remove(serviceKey(old.namespace(), old.serviceName()));
            var newSnap = new ScaledApplication.Snapshot(
                    meta.getNamespace(), meta.getName(),
                    spec.getServiceName(), spec.getDeploymentName(),
                    old.targetReplicas(),
                    resolveIdleTimeout(spec.getIdleTimeout()),
                    meta.getUid());
            app.updateSnapshot(newSnap);
            deploymentIndex.put(deploymentKey(meta.getNamespace(), spec.getDeploymentName()),
                    policyKey(meta.getNamespace(), meta.getName()));
            serviceIndex.put(serviceKey(meta.getNamespace(), spec.getServiceName()),
                    policyKey(meta.getNamespace(), meta.getName()));
            LOG.info("Updated spec for {}/{}", meta.getNamespace(), meta.getName());
        }
    }

    @Override
    public void onPolicyDeleted(ScalingPolicy policy) {
        var meta = policy.getMetadata();
        var policyKey = policyKey(meta.getNamespace(), meta.getName());
        var app = byPolicyKey.remove(policyKey);
        if (app == null) return;
        deploymentIndex.remove(deploymentKey(meta.getNamespace(), app.snapshot().deploymentName()));
        serviceIndex.remove(serviceKey(meta.getNamespace(), app.snapshot().serviceName()));
        app.cancelPendingFuture();
        LOG.info("Unregistered {}/{}", meta.getNamespace(), meta.getName());
    }

    // -------------------------------------------------------------------------
    // DeploymentEvents
    // -------------------------------------------------------------------------

    @Override
    public void onDeploymentChanged(Deployment deployment) {
        var meta = deployment.getMetadata();
        var key = deploymentIndex.get(deploymentKey(meta.getNamespace(), meta.getName()));
        if (key == null) return;
        var app = byPolicyKey.get(key);
        if (app == null) return;

        int ready = deployment.getStatus() != null && deployment.getStatus().getReadyReplicas() != null
                ? deployment.getStatus().getReadyReplicas() : 0;

        if (ready == 0) {
            if (app.confirmScaledDown()) {
                patchStatus(app);
                var snap = app.snapshot();
                registrar.register(snap.namespace(), snap.serviceName());
                recordStateEvent(app, app.currentState());
            }
        } else if (ready >= 1) {
            // Only deregister Doorman and confirm running during scale-up or manual scale-up
            // from ScaledDown. During ScalingDown an intermediate deployment event (pod still
            // running) must not undo the Doorman endpoint that was registered in beginScalingDown.
            if (app.currentState() instanceof ServiceState.ScalingUp
                    || app.currentState() instanceof ServiceState.ScaledDown) {
                var snap = app.snapshot();
                registrar.deregister(snap.namespace(), snap.serviceName());
                if (app.confirmRunning()) {
                    patchStatus(app);
                    recordStateEvent(app, app.currentState());
                }
            }
        }
    }

    // -------------------------------------------------------------------------
    // Proxy entry point
    // -------------------------------------------------------------------------

    /**
     * Called by the HTTP proxy when a request arrives for a managed service.
     * Returns a future that completes with the redirect URL once the service is ready.
     */
    public CompletableFuture<Void> awaitReady(String namespace, String serviceName) {
        var key = serviceIndex.get(serviceKey(namespace, serviceName));
        if (key == null) {
            return CompletableFuture.failedFuture(
                    new IllegalArgumentException("No ScalingPolicy found for " + namespace + "/" + serviceName));
        }
        var app = byPolicyKey.get(key);
        if (app == null) {
            return CompletableFuture.failedFuture(
                    new IllegalStateException("Registry inconsistency for " + namespace + "/" + serviceName));
        }
        var result = app.awaitReady();
        if (result.scaleUpNeeded()) {
            var snap = app.snapshot();
            patchStatus(app);
            scaler.scaleUp(snap.namespace(), snap.deploymentName(), snap.targetReplicas());
            recordStateEvent(app, app.currentState());
        }
        return result.future();
    }

    // -------------------------------------------------------------------------
    // IdleDetector entry point
    // -------------------------------------------------------------------------

    /**
     * Called by the idle detector when a service has been idle long enough to scale down.
     * Transitions {@code Running → ScalingDown} and patches the ScalingPolicy status.
     * No-op (with a warning) if the service is not managed.
     */
    public void beginScalingDown(String namespace, String serviceName) {
        withApp(serviceKey(namespace, serviceName), app -> {
            if (app.beginScalingDown()) {
                patchStatus(app);
                var snap = app.snapshot();
                // Register Doorman as endpoint BEFORE scaling down so Traefik picks it up
                // before the real pod disappears — eliminates the propagation-delay window
                // where Traefik has no backend at all.
                registrar.register(snap.namespace(), snap.serviceName());
                scaler.scaleDown(snap.namespace(), snap.deploymentName());
                recordStateEvent(app, app.currentState());
            }
        }, () -> LOG.warn("beginScalingDown called for unmanaged service {}/{}", namespace, serviceName));
    }

    // -------------------------------------------------------------------------
    // Lookups
    // -------------------------------------------------------------------------

    public Optional<ScaledApplication> byServiceName(String namespace, String serviceName) {
        return Optional.ofNullable(serviceIndex.get(serviceKey(namespace, serviceName)))
                .map(byPolicyKey::get);
    }

    public Optional<ScaledApplication> byDeploymentName(String namespace, String deploymentName) {
        return Optional.ofNullable(deploymentIndex.get(deploymentKey(namespace, deploymentName)))
                .map(byPolicyKey::get);
    }

    public Collection<ScaledApplication> all() {
        return byPolicyKey.values();
    }

    // -------------------------------------------------------------------------
    // Helpers
    // -------------------------------------------------------------------------

    private void patchStatus(ScaledApplication app) {
        var snap = app.snapshot();
        statusPatcher.patch(snap.namespace(), snap.policyName(),
                toPhase(app.currentState()), snap.targetReplicas(), null);
    }

    private void recordStateEvent(ScaledApplication app, ServiceState state) {
        try {
            var snap = app.snapshot();
            String reason = stateReason(state);
            String message = "ScalingPolicy for service " + snap.serviceName() + " transitioned to " + reason;
            eventRecorder.recordEvent(snap.namespace(), snap.policyName(), snap.policyUid(),
                    "Normal", reason, message);
        } catch (Exception e) {
            LOG.warn("Failed to record state transition event for {}/{}: {}",
                    app.snapshot().namespace(), app.snapshot().policyName(), e.getMessage());
        }
    }

    private static String stateReason(ServiceState state) {
        return switch (state) {
            case ServiceState.Running() -> "Running";
            case ServiceState.ScalingDown() -> "ScalingDown";
            case ServiceState.ScaledDown ignored -> "ScaledDown";
            case ServiceState.ScalingUp ignored -> "ScalingUp";
            case ServiceState.Stopped() -> "Stopped";
        };
    }

    private void withApp(String indexKey, java.util.function.Consumer<ScaledApplication> action) {
        withApp(indexKey, action, () -> {
        });
    }

    private void withApp(String indexKey, java.util.function.Consumer<ScaledApplication> action, Runnable notFound) {
        var policyKey = serviceIndex.get(indexKey);
        if (policyKey == null) {
            notFound.run();
            return;
        }
        var app = byPolicyKey.get(policyKey);
        if (app != null) action.accept(app);
    }

    private Duration resolveIdleTimeout(String policyIdleTimeout) {
        if (policyIdleTimeout != null && !policyIdleTimeout.isBlank()) {
            return DurationParser.parse(policyIdleTimeout);
        }
        return globalIdleTimeout;
    }

    private static ScalingPolicyPhase toPhase(ServiceState state) {
        return switch (state) {
            case ServiceState.Running() -> ScalingPolicyPhase.Running;
            case ServiceState.ScalingDown() -> ScalingPolicyPhase.ScalingDown;
            case ServiceState.ScaledDown ignored -> ScalingPolicyPhase.ScaledDown;
            case ServiceState.ScalingUp ignored -> ScalingPolicyPhase.ScalingUp;
            case ServiceState.Stopped() -> ScalingPolicyPhase.Stopped;
        };
    }

    private static String policyKey(String namespace, String name) {
        return namespace + "/" + name;
    }

    private static String deploymentKey(String namespace, String name) {
        return namespace + "/" + name;
    }

    private static String serviceKey(String namespace, String name) {
        return namespace + "/" + name;
    }

    private static ServiceState determineInitialState(
            Optional<DeploymentStateReader.DeploymentState> deployState,
            ScalingPolicyPhase existingPhase) {
        if (deployState.isEmpty()) {
            return new ServiceState.Stopped();
        }
        var ds = deployState.get();
        if (ds.specReplicas() == 0) {
            return (existingPhase == ScalingPolicyPhase.ScaledDown
                    || existingPhase == ScalingPolicyPhase.ScalingUp)
                    ? new ServiceState.ScaledDown(new CompletableFuture<>())
                    : new ServiceState.Stopped();
        }
        return new ServiceState.Running();
    }

    private static int resolveTargetReplicas(
            Integer fromStatus,
            Optional<DeploymentStateReader.DeploymentState> deployState) {
        if (fromStatus != null && fromStatus > 0) return fromStatus;
        return deployState.map(ds -> Math.max(ds.specReplicas(), 1)).orElse(1);
    }
}

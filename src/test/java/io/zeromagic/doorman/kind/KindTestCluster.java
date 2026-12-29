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
package io.zeromagic.doorman.kind;

import io.fabric8.kubernetes.client.KubernetesClient;
import io.zeromagic.doorman.cluster.AbstractTestCluster;
import io.zeromagic.doorman.cli.KubernetesConfig;
import io.zeromagic.doorman.kubeconfig.KubeconfigTestCluster;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

/**
 * Self-contained test cluster backend that creates a kind cluster using either the default
 * runtime ({@code kind}) or Podman ({@code podman-kind}).
 */
public class KindTestCluster extends AbstractTestCluster {

    private static final Logger LOG = LoggerFactory.getLogger(KindTestCluster.class);

    private final String backendName;
    private final Map<String, String> kindEnv;

    private String clusterName;
    private Path tempDir;
    private Path kubeconfigPath;
    private KubeconfigTestCluster delegate;
    private boolean traefikInstalled;

    public KindTestCluster(String backendName) {
        this.backendName = backendName;
        this.kindEnv = "podman-kind".equals(backendName)
                ? Map.of("KIND_EXPERIMENTAL_PROVIDER", "podman")
                : Map.of();
    }

    @Override
    public String name() {
        return backendName;
    }

    Map<String, String> kindEnvironment() {
        return kindEnv;
    }

    @Override
    public void start(String namespace) throws Exception {
        clusterName = clusterName(namespace);
        tempDir = Files.createTempDirectory("doorman-" + backendName + "-");
        kubeconfigPath = tempDir.resolve("kubeconfig");

        LOG.info("Creating kind cluster '{}' via {} backend", clusterName, backendName);
        List<String> command = List.of(
                "kind", "create", "cluster",
                "--name", clusterName,
                "--kubeconfig", kubeconfigPath.toString(),
                "--wait", "120s");
        runCommand(command, kindEnv, "kind");

        String kubeConfigYaml = Files.readString(kubeconfigPath);
        delegate = new KubeconfigTestCluster(backendName, kubeConfigYaml);
        delegate.start(namespace);
    }

    @Override
    public String namespace() {
        return delegate.namespace();
    }

    @Override
    public KubernetesClient client() {
        return delegate.client();
    }

    @Override
    public KubernetesConfig kubernetesConfig() {
        return delegate.kubernetesConfig();
    }

    @Override
    public String hostAddressReachableFromPods() {
        String override = setting(KubeconfigTestCluster.HOST_ADDRESS_PROPERTY,
                KubeconfigTestCluster.HOST_ADDRESS_ENV);
        if (override != null && !override.isBlank()) {
            return override.trim();
        }
        try {
            String node = lastNonBlankLine(runCommand(
                    List.of("kind", "get", "nodes", "--name", clusterName), kindEnv, "kind"));
            String hostname = "podman-kind".equals(backendName)
                    ? "host.containers.internal" : "host.docker.internal";
            String executable = "podman-kind".equals(backendName) ? "podman" : "docker";
            String resolved = firstNonBlankLine(runCommand(
                    List.of(executable, "exec", node, "getent", "hosts", hostname),
                    Map.of(), executable));
            String address = resolved.split("\\s+")[0].trim();
            LOG.info("Resolved cluster-reachable host address {} from {} in node {}", address, hostname, node);
            return address;
        } catch (Exception e) {
            LOG.debug("Could not auto-detect cluster-reachable host address for {}: {}", backendName, e.getMessage());
            return delegate.hostAddressReachableFromPods();
        }
    }

    private static String setting(String property, String env) {
        String fromProperty = System.getProperty(property);
        if (fromProperty != null && !fromProperty.isBlank()) return fromProperty;
        return System.getenv(env);
    }

    private static String firstNonBlankLine(String output) {
        return output.lines().map(String::trim).filter(line -> !line.isEmpty()).findFirst()
                .orElseThrow(() -> new IllegalStateException("Command returned no output"));
    }

    private static String lastNonBlankLine(String output) {
        return output.lines().map(String::trim).filter(line -> !line.isEmpty()).reduce((a, b) -> b)
                .orElseThrow(() -> new IllegalStateException("Command returned no output"));
    }

    @Override
    public int traefikHttpPort() {
        ensureTraefikInstalled();
        return delegate.traefikHttpPort();
    }

    @Override
    public String traefikMetricsUrl() {
        ensureTraefikInstalled();
        return delegate.traefikMetricsUrl();
    }

    private synchronized void ensureTraefikInstalled() {
        if (traefikInstalled) return;
        boolean present = !client().pods().inNamespace("kube-system")
                .withLabel("app.kubernetes.io/name", "traefik")
                .list().getItems().isEmpty();
        if (!present) {
            installTraefik();
        } else {
            LOG.info("Traefik already present in kind cluster '{}'", clusterName);
        }
        traefikInstalled = true;
    }

    private void installTraefik() {
        try {
            Path helmDir = tempDir.resolve("helm");
            Files.createDirectories(helmDir);
            Path valuesFile = tempDir.resolve("traefik-values.yaml");
            try (InputStream is = getClass().getResourceAsStream("/traefik-kind-values.yaml")) {
                if (is == null) {
                    throw new IllegalStateException("traefik-kind-values.yaml not found on classpath");
                }
                Files.writeString(valuesFile, new String(is.readAllBytes(), StandardCharsets.UTF_8));
            }
            Path registryConfig = helmDir.resolve("registry.json");
            Files.writeString(registryConfig, "{\"auths\":{}}\n");
            Map<String, String> helmEnv = Map.of(
                    "KUBECONFIG", kubeconfigPath.toString(),
                    "HELM_REPOSITORY_CONFIG", helmDir.resolve("repositories.yaml").toString(),
                    "HELM_REPOSITORY_CACHE", helmDir.resolve("cache").toString(),
                    "HELM_REGISTRY_CONFIG", registryConfig.toString());

            LOG.info("Installing Traefik via Helm into kind cluster '{}'", clusterName);
            runCommand(List.of("helm", "repo", "add", "traefik", "https://traefik.github.io/charts"),
                    helmEnv, "helm");
            runCommand(List.of("helm", "repo", "update"), helmEnv, "helm");
            runCommand(List.of(
                    "helm", "upgrade", "--install", "traefik", "traefik/traefik",
                    "--namespace", "kube-system",
                    "--create-namespace",
                    "--values", valuesFile.toString(),
                    "--wait", "--timeout", "300s"),
                    helmEnv, "helm");
        } catch (IOException e) {
            throw new IllegalStateException("Failed to prepare Traefik Helm installation", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted while installing Traefik via Helm", e);
        }
    }

    @Override
    public void importImage(Path imageTar, String imageName) throws Exception {
        if (!Files.isRegularFile(imageTar)) {
            throw new IllegalArgumentException("Image tar does not exist: " + imageTar);
        }
        LOG.info("Loading image {} into kind cluster '{}'", imageName, clusterName);
        runCommand(List.of("kind", "load", "image-archive",
                imageTar.toString(), "--name", clusterName), kindEnv, "kind");
    }

    @Override
    public void close() {
        try {
            if (delegate != null) {
                delegate.close();
            }
        } finally {
            if (clusterName != null) {
                try {
                    runCommand(List.of("kind", "delete", "cluster", "--name", clusterName), kindEnv, "kind");
                } catch (Exception e) {
                    LOG.warn("Failed to delete kind cluster '{}': {}", clusterName, e.getMessage());
                }
            }
            deleteRecursively(tempDir);
        }
    }

    private static String clusterName(String namespace) {
        String sanitized = namespace.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9-]", "-")
                .replaceAll("-+", "-").replaceAll("^-|-$", "");
        if (sanitized.length() > 34) {
            sanitized = sanitized.substring(0, 34).replaceAll("-$", "");
        }
        if (sanitized.isEmpty()) sanitized = "test";
        return "doorman-" + sanitized + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    static String runCommand(List<String> command, Map<String, String> extraEnv, String executable)
            throws IOException, InterruptedException {
        ProcessBuilder pb = new ProcessBuilder(new ArrayList<>(command));
        pb.redirectErrorStream(true);
        pb.environment().putAll(extraEnv);
        Process process;
        try {
            process = pb.start();
        } catch (IOException e) {
            throw new IllegalStateException(
                    "Failed to launch '" + executable + "'. Is it installed and on PATH? Command: " + command, e);
        }
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        int exitCode = process.waitFor();
        if (exitCode != 0) {
            throw new IllegalStateException(
                    command.getFirst() + " exited with code " + exitCode + ".\nCommand: " + command
                            + "\nOutput:\n" + output);
        }
        if (!output.isBlank()) {
            LOG.debug("{} output:\n{}", executable, output.trim());
        }
        return output;
    }

    private static void deleteRecursively(Path dir) {
        if (dir == null || !Files.exists(dir)) return;
        try (var paths = Files.walk(dir)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> {
                try {
                    Files.deleteIfExists(path);
                } catch (IOException ignored) {
                }
            });
        } catch (IOException ignored) {
        }
    }
}

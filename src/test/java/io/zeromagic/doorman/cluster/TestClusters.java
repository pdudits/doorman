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

import java.util.ArrayList;
import java.util.List;
import java.util.ServiceLoader;

/**
 * Selects and creates a test cluster backend.
 *
 * <p>The backend name is taken from the {@value #PROPERTY} system property, falling back to the
 * {@value #ENV} environment variable and finally {@value #DEFAULT_BACKEND}. Providers are
 * discovered via {@link ServiceLoader}.
 */
public final class TestClusters {

    public static final String PROPERTY = "doorman.test.cluster";
    public static final String ENV = "DOORMAN_TEST_CLUSTER";
    public static final String DEFAULT_BACKEND = "k3s";

    private TestClusters() {}

    public static String configuredName() {
        return resolveName(System.getProperty(PROPERTY), System.getenv(ENV));
    }

    static String resolveName(String propertyValue, String envValue) {
        if (propertyValue != null && !propertyValue.isBlank()) {
            return propertyValue.trim();
        }
        if (envValue != null && !envValue.isBlank()) {
            return envValue.trim();
        }
        return DEFAULT_BACKEND;
    }

    public static TestCluster create() {
        return create(configuredName());
    }

    public static TestCluster create(String name) {
        List<TestClusterFactory> factories = new ArrayList<>();
        ServiceLoader.load(TestClusterFactory.class).forEach(factories::add);
        return create(name, factories);
    }

    static TestCluster create(String name, Iterable<TestClusterFactory> factories) {
        String requested = name == null ? "" : name.trim();
        List<String> knownFactories = new ArrayList<>();
        for (TestClusterFactory factory : factories) {
            knownFactories.add(factory.getClass().getName());
            if (factory.providesName(requested)) {
                return factory.providerCluster(requested);
            }
        }
        throw new IllegalArgumentException(
                "Unknown test cluster backend '" + requested + "' (configure with -D" + PROPERTY
                        + "=<name> or " + ENV + "=<name>). Registered factories: " + knownFactories);
    }
}

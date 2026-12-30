/*
 * Copyright 2017-2026 OpenAIRE AMKE & Athena Research and Innovation Center
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *      https://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package gr.uoa.di.madgik.resourcecatalogue.integration;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.elasticsearch.ElasticsearchContainer;
import org.testcontainers.postgresql.PostgreSQLContainer;

import java.time.Duration;

/**
 * Shared, JVM-wide containers for the integration tests.
 *
 * <p>They are deliberately <b>not</b> Spring beans ({@code @ImportTestcontainers}) nor JUnit-managed
 * ({@code @Container}): either would stop them when the cached application context closes, and that happens in
 * the JVM shutdown hook while Flowable/Hikari are still shutting down, leaving them with dead connections and
 * stalling the forked JVM exit. Started once here, they are reaped by Testcontainers' Ryuk after the JVM exits.
 */
public final class IntegrationTestConfig {

    static final PostgreSQLContainer postgres = new PostgreSQLContainer("pgvector/pgvector:pg16")
            .withDatabaseName("registry")
            .withUsername("test")
            .withPassword("test");

    static final ElasticsearchContainer elastic =
            new ElasticsearchContainer("docker.elastic.co/elasticsearch/elasticsearch:9.5.7")
                    .withPassword("password")
                    .withStartupTimeout(Duration.ofMinutes(5))
                    .withEnv("discovery.type", "single-node")
                    .withEnv("cluster.routing.allocation.disk.threshold_enabled", "false")
                    .withEnv("node.store.allow_mmap", "false")
                    .withEnv("ES_JAVA_OPTS", "-Xms512m -Xmx512m")
                    // disable SSL
                    .withEnv("xpack.security.transport.ssl.enabled", "false")
                    .withEnv("xpack.security.http.ssl.enabled", "false");

    static {
        postgres.start();
        elastic.start();
    }

    private IntegrationTestConfig() {
    }

    static void configure(DynamicPropertyRegistry registry) {
        // Registry datasource
        registry.add("registry.datasource.url", postgres::getJdbcUrl);
        registry.add("registry.datasource.username", postgres::getUsername);
        registry.add("registry.datasource.password", postgres::getPassword);

        // Registry elastic
        registry.add("registry.elasticsearch.uris", elastic::getHttpHostAddress);
        registry.add("registry.elasticsearch.username", () -> "elastic");
        registry.add("registry.elasticsearch.password", () -> "password");

        // Flowable datasource
        registry.add("flowable.datasource.url", postgres::getJdbcUrl);
        registry.add("flowable.datasource.username", postgres::getUsername);
        registry.add("flowable.datasource.password", postgres::getPassword);
    }
}

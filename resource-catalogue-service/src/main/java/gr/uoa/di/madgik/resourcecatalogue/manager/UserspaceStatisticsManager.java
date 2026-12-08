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

package gr.uoa.di.madgik.resourcecatalogue.manager;

import gr.uoa.di.madgik.registry.domain.FacetFilter;
import gr.uoa.di.madgik.registry.exception.ResourceNotFoundException;
import gr.uoa.di.madgik.resourcecatalogue.config.UserspaceStatisticsProperties;
import gr.uoa.di.madgik.resourcecatalogue.domain.Bundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.ServiceBundle;
import gr.uoa.di.madgik.resourcecatalogue.service.ServiceService;
import gr.uoa.di.madgik.resourcecatalogue.service.UserspaceStatisticsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class UserspaceStatisticsManager implements UserspaceStatisticsService {

    private static final String USER_TOKEN_HEADER = "X-User-Token";
    // Userspace also returns offers, opinions, project items and orders; only views are aggregated for now
    private static final List<String> COUNTS = List.of("usage_counts_views");
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);
    private static final Logger logger = LoggerFactory.getLogger(UserspaceStatisticsManager.class);

    private final UserspaceStatisticsProperties properties;
    private final ServiceService serviceService;
    private final WebClient webClient;
    private final Map<String, CachedStats> cache = new ConcurrentHashMap<>();

    private record CachedStats(Map<String, Object> stats, Instant expiresAt) {
    }

    public UserspaceStatisticsManager(UserspaceStatisticsProperties properties,
                                      ServiceService serviceService,
                                      WebClient.Builder webClientBuilder) {
        this.properties = properties;
        this.serviceService = serviceService;
        this.webClient = webClientBuilder.build();
    }

    @Override
    public Map<String, Object> getServiceStatistics(String id) {
        if (!properties.isEnabled()) {
            return Map.of();
        }
        return fetch(requireBundle(serviceService.getOrElseReturnNull(id), "Service", id));
    }

    @Override
    public Map<String, Object> getProviderStatistics(String providerId) {
        Map<String, Object> result = new LinkedHashMap<>();
        Map<String, Long> totals = new LinkedHashMap<>();
        COUNTS.forEach(count -> totals.put(count, 0L));
        List<Map<String, Object>> services = new ArrayList<>();
        result.put("totals", totals);
        result.put("services", services);
        if (!properties.isEnabled()) {
            return result;
        }

        FacetFilter filter = new FacetFilter();
        filter.addFilter("resource_owner", providerId);
        filter.setQuantity(10000);
        List<ServiceBundle> bundles = serviceService.getAll(filter).getResults();

        // fetched in parallel, as Userspace only offers a per-Service call; results are cached
        List<Map<String, Object>> perService = bundles.parallelStream().map(bundle -> {
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", bundle.getId());
            entry.put("name", bundle.getService().get("name"));
            Map<String, Object> stats = fetch(bundle);
            COUNTS.forEach(count -> entry.put(count, toLong(stats.get(count))));
            return entry;
        }).toList();

        for (Map<String, Object> entry : perService) {
            services.add(entry);
            COUNTS.forEach(count -> totals.merge(count, (Long) entry.get(count), Long::sum));
        }
        return result;
    }

    private <T extends Bundle> T requireBundle(T bundle, String type, String id) {
        if (bundle == null) {
            throw new ResourceNotFoundException(String.format("%s with id [%s] does not exist", type, id));
        }
        return bundle;
    }

    private Map<String, Object> fetch(Bundle bundle) {
        String pid = bundle.getIdentifiers() != null ? bundle.getIdentifiers().getPid() : null;
        if (!StringUtils.hasText(pid)) {
            return Map.of();
        }
        CachedStats cached = cache.get(pid);
        if (cached != null && Instant.now().isBefore(cached.expiresAt())) {
            return cached.stats();
        }
        try {
            // the PID contains a '/', so it is sent percent-encoded as a single path segment
            Map<String, Object> stats = webClient.get()
                    .uri(properties.getUrl() + "/{pid}", pid)
                    .header(USER_TOKEN_HEADER, properties.getToken().trim())
                    .retrieve()
                    .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                    .block();
            if (stats == null) {
                return Map.of();
            }
            cache.put(pid, new CachedStats(stats, Instant.now().plus(CACHE_TTL)));
            return stats;
        } catch (Exception e) {
            logger.warn("Could not retrieve Userspace statistics for [{}] (PID [{}]): {}",
                    bundle.getId(), pid, e.getMessage());
            return Map.of();
        }
    }

    private static long toLong(Object value) {
        return value instanceof Number number ? number.longValue() : 0L;
    }
}

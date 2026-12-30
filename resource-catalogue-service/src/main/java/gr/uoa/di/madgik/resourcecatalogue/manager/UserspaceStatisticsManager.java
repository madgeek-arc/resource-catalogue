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
import gr.uoa.di.madgik.resourcecatalogue.domain.DatasourceBundle;
import gr.uoa.di.madgik.resourcecatalogue.service.DatasourceService;
import gr.uoa.di.madgik.resourcecatalogue.service.OrganisationService;
import gr.uoa.di.madgik.resourcecatalogue.service.PublicResourceService;
import gr.uoa.di.madgik.resourcecatalogue.service.ServiceService;
import gr.uoa.di.madgik.resourcecatalogue.service.UserspaceStatisticsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;
import org.springframework.web.reactive.function.client.WebClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.ConcurrentHashMap;

@Service
public class UserspaceStatisticsManager implements UserspaceStatisticsService {

    private static final String USER_TOKEN_HEADER = "X-User-Token";
    private static final String VIEWS = "usage_counts_views";
    private static final String UNIQUE_VIEWS = "usage_counts_unique_views";
    private static final String SERIES = "series";
    private static final String PERIOD_START = "period_start";
    // Userspace also returns offers, opinions, project items and orders; only views are aggregated for now.
    // They are null (not zero) before this Node started tracking views.
    private static final List<String> COUNTS = List.of(VIEWS, UNIQUE_VIEWS);
    // the page size Userspace allows for a batch of PIDs, and for a batch with a series
    private static final int BATCH_SIZE = 100;
    private static final int MAX_PAGES = 50;
    private static final int CACHE_PRUNE_THRESHOLD = 5000;
    private static final Duration CACHE_TTL = Duration.ofMinutes(5);
    private static final Logger logger = LoggerFactory.getLogger(UserspaceStatisticsManager.class);

    private final UserspaceStatisticsProperties properties;
    private final ServiceService serviceService;
    private final DatasourceService datasourceService;
    private final OrganisationService organisationService;
    private final PublicResourceService<ServiceBundle> publicServiceService;
    private final PublicResourceService<DatasourceBundle> publicDatasourceService;
    private final WebClient webClient;
    private final Map<String, CachedStats> cache = new ConcurrentHashMap<>();

    private record CachedStats(Map<String, Object> stats, Instant expiresAt) {
    }

    public UserspaceStatisticsManager(UserspaceStatisticsProperties properties,
                                      ServiceService serviceService,
                                      DatasourceService datasourceService,
                                      OrganisationService organisationService,
                                      PublicResourceService<ServiceBundle> publicServiceService,
                                      PublicResourceService<DatasourceBundle> publicDatasourceService,
                                      WebClient.Builder webClientBuilder) {
        this.properties = properties;
        this.serviceService = serviceService;
        this.datasourceService = datasourceService;
        this.organisationService = organisationService;
        this.publicServiceService = publicServiceService;
        this.publicDatasourceService = publicDatasourceService;
        this.webClient = webClientBuilder.build();
    }

    @Override
    public Map<String, Object> getServiceStatistics(String id, Query query) {
        if (!properties.isEnabled()) {
            return Map.of();
        }
        Bundle bundle = requireBundle(serviceService.getOrElseReturnNull(id), "Service", id);
        String pid = pidOf(bundle);
        if (pid == null) {
            return Map.of();
        }
        return fetchOne(pid, query);
    }

    @Override
    public Map<String, Object> getDatasourceStatistics(String id, Query query) {
        if (!properties.isEnabled()) {
            return Map.of();
        }
        Bundle bundle = requireBundle(datasourceService.getOrElseReturnNull(id), "Datasource", id);
        String pid = pidOf(bundle);
        if (pid == null) {
            return Map.of();
        }
        return fetchOne(pid, query);
    }

    @Override
    public Map<String, Object> getProviderStatistics(String providerId, Query query) {
        Map<String, Object> totals = new LinkedHashMap<>();
        COUNTS.forEach(count -> totals.put(count, null));
        List<Map<String, Object>> services = new ArrayList<>();
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("totals", totals);
        result.put("services", services);
        if (!properties.isEnabled()) {
            return result;
        }

        // Userspace only knows the public layer, whose resources refer to their Provider by its public id (PID)
        String publicProviderId = organisationService.get(providerId).getIdentifiers().getPid();
        List<Resource> resources = new ArrayList<>();
        publicServiceService.getAllResourcesOfAnOrganisation(publicProviderId, allOf()).getResults().forEach(bundle ->
                resources.add(new Resource(bundle, "service", String.valueOf(bundle.getService().get("name")))));
        publicDatasourceService.getAllResourcesOfAnOrganisation(publicProviderId, allOf()).getResults().forEach(bundle ->
                resources.add(new Resource(bundle, "datasource", String.valueOf(bundle.getDatasource().get("name")))));

        List<String> pids = resources.stream().map(resource -> pidOf(resource.bundle()))
                .filter(java.util.Objects::nonNull).distinct().toList();
        Map<String, Map<String, Object>> statsByPid = fetchMany(pids, query);

        List<List<Map<String, Object>>> allSeries = new ArrayList<>();
        for (Resource resource : resources) {
            String pid = pidOf(resource.bundle());
            // a resource Userspace doesn't know (or without a PID) counts as zero
            Map<String, Object> stats = pid != null ? statsByPid.get(pid) : null;
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("id", resource.bundle().getId());
            entry.put("name", resource.name());
            entry.put("type", resource.type());
            for (String count : COUNTS) {
                entry.put(count, stats != null ? toLong(stats.get(count)) : Long.valueOf(0));
            }
            if (query.interval() != null) {
                // only the summed series is returned; the series of each Service would be a large payload nobody uses
                allSeries.add(stats != null ? seriesOf(stats) : List.of());
            }
            services.add(entry);
            for (String count : COUNTS) {
                totals.put(count, sum((Long) totals.get(count), (Long) entry.get(count)));
            }
        }
        if (query.interval() != null) {
            totals.put(SERIES, sumSeries(allSeries));
        }
        return result;
    }

    private record Resource(Bundle bundle, String type, String name) {
    }

    private static FacetFilter allOf() {
        FacetFilter filter = new FacetFilter();
        filter.setQuantity(10000);
        return filter;
    }

    private static <T extends Bundle> T requireBundle(T bundle, String type, String id) {
        if (bundle == null) {
            throw new ResourceNotFoundException(String.format("%s with id [%s] does not exist", type, id));
        }
        return bundle;
    }

    private static String pidOf(Bundle bundle) {
        String pid = bundle.getIdentifiers() != null ? bundle.getIdentifiers().getPid() : null;
        return StringUtils.hasText(pid) ? pid : null;
    }

    /** The statistics of one PID, from the single-Service call. An empty map when unavailable. */
    private Map<String, Object> fetchOne(String pid, Query query) {
        String key = cacheKey(pid, query);
        Map<String, Object> cached = cached(key);
        if (cached != null) {
            return cached;
        }
        // the PID contains a '/', so it is sent percent-encoded as a single path segment
        UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(properties.getUrl()).pathSegment(pid);
        query.toParams().forEach(uri::queryParam);
        try {
            Map<String, Object> stats = get(uri.build().encode().toUri());
            if (stats == null) {
                return Map.of();
            }
            put(key, stats);
            return stats;
        } catch (Exception e) {
            logger.warn("Could not retrieve Userspace statistics for PID [{}]: {}", pid, e.getMessage());
            return Map.of();
        }
    }

    /**
     * The statistics of many PIDs, from the batch call in chunks of {@value #BATCH_SIZE}.
     * A PID Userspace doesn't publish is absent from the result.
     */
    private Map<String, Map<String, Object>> fetchMany(Collection<String> pids, Query query) {
        Map<String, Map<String, Object>> result = new LinkedHashMap<>();
        List<String> missing = new ArrayList<>();
        for (String pid : pids) {
            Map<String, Object> cached = cached(cacheKey(pid, query));
            if (cached != null) {
                result.put(pid, cached);
            } else {
                missing.add(pid);
            }
        }
        for (int from = 0; from < missing.size(); from += BATCH_SIZE) {
            List<String> chunk = missing.subList(from, Math.min(from + BATCH_SIZE, missing.size()));
            try {
                fetchChunk(chunk, query).forEach((pid, stats) -> {
                    put(cacheKey(pid, query), stats);
                    result.put(pid, stats);
                });
            } catch (Exception e) {
                logger.warn("Could not retrieve Userspace statistics for {} PIDs: {}", chunk.size(), e.getMessage());
            }
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    private Map<String, Map<String, Object>> fetchChunk(List<String> chunk, Query query) {
        Map<String, Map<String, Object>> found = new LinkedHashMap<>();
        Number fromId = null;
        // a chunk fits one page, but follow next_from_id in case Userspace pages it anyway
        for (int page = 0; page < MAX_PAGES; page++) {
            UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(properties.getUrl())
                    .queryParam("limit", BATCH_SIZE);
            chunk.forEach(pid -> uri.queryParam("pid[]", pid));
            query.toParams().forEach(uri::queryParam);
            if (fromId != null) {
                uri.queryParam("from_id", fromId);
            }
            Map<String, Object> response = get(uri.build().encode().toUri());
            if (response == null) {
                break;
            }
            if (response.get("statistics") instanceof List<?> statistics) {
                for (Object item : statistics) {
                    if (item instanceof Map<?, ?> stats && stats.get("pid") instanceof String pid) {
                        found.put(pid, (Map<String, Object>) stats);
                    }
                }
            }
            fromId = response.get("next_from_id") instanceof Number next ? next : null;
            if (fromId == null) {
                break;
            }
        }
        return found;
    }

    private Map<String, Object> get(URI uri) {
        // an already-encoded URI is passed as is: a String would be encoded again (% becomes %25)
        return webClient.get()
                .uri(uri)
                .header(USER_TOKEN_HEADER, properties.getToken().trim())
                .retrieve()
                .bodyToMono(new ParameterizedTypeReference<Map<String, Object>>() {})
                .block();
    }

    private static String cacheKey(String pid, Query query) {
        return pid + "|" + query.toParams();
    }

    private Map<String, Object> cached(String key) {
        CachedStats cached = cache.get(key);
        return cached != null && Instant.now().isBefore(cached.expiresAt()) ? cached.stats() : null;
    }

    private void put(String key, Map<String, Object> stats) {
        if (cache.size() > CACHE_PRUNE_THRESHOLD) {
            Instant now = Instant.now();
            cache.values().removeIf(entry -> !now.isBefore(entry.expiresAt()));
        }
        cache.put(key, new CachedStats(stats, Instant.now().plus(CACHE_TTL)));
    }

    @SuppressWarnings("unchecked")
    private static List<Map<String, Object>> seriesOf(Map<String, Object> stats) {
        return stats.get(SERIES) instanceof List<?> series ? (List<Map<String, Object>>) series : List.of();
    }

    /** Sum the series of several Services period by period; a period is null while all its values are null. */
    private static List<Map<String, Object>> sumSeries(List<List<Map<String, Object>>> allSeries) {
        Map<String, Map<String, Object>> byPeriod = new TreeMap<>();
        for (List<Map<String, Object>> series : allSeries) {
            for (Map<String, Object> item : series) {
                String period = String.valueOf(item.get(PERIOD_START));
                Map<String, Object> total = byPeriod.computeIfAbsent(period, p -> {
                    Map<String, Object> init = new LinkedHashMap<>();
                    init.put(PERIOD_START, p);
                    COUNTS.forEach(count -> init.put(count, null));
                    return init;
                });
                for (String count : COUNTS) {
                    total.put(count, sum((Long) total.get(count), toLong(item.get(count))));
                }
            }
        }
        return new ArrayList<>(byPeriod.values());
    }

    /** Null-aware sum: null only when there is nothing to add. */
    private static Long sum(Long a, Long b) {
        if (a == null) {
            return b;
        }
        return b == null ? a : a + b;
    }

    /** A null stays null: it means "not tracked yet", which a chart shows as a gap, not as zero. */
    private static Long toLong(Object value) {
        return value instanceof Number number ? Long.valueOf(number.longValue()) : null;
    }
}

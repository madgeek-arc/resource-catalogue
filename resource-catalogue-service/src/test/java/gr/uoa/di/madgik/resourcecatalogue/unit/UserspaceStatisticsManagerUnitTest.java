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

package gr.uoa.di.madgik.resourcecatalogue.unit;

import com.github.benmanes.caffeine.cache.Cache;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import gr.uoa.di.madgik.registry.domain.FacetFilter;
import gr.uoa.di.madgik.registry.domain.Paging;
import gr.uoa.di.madgik.registry.exception.ResourceException;
import gr.uoa.di.madgik.resourcecatalogue.config.UserspaceStatisticsProperties;
import gr.uoa.di.madgik.resourcecatalogue.domain.DatasourceBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.Identifiers;
import gr.uoa.di.madgik.resourcecatalogue.domain.ServiceBundle;
import gr.uoa.di.madgik.resourcecatalogue.manager.UserspaceStatisticsManager;
import gr.uoa.di.madgik.resourcecatalogue.domain.OrganisationBundle;
import gr.uoa.di.madgik.resourcecatalogue.service.DatasourceService;
import gr.uoa.di.madgik.resourcecatalogue.service.OrganisationService;
import gr.uoa.di.madgik.resourcecatalogue.service.PublicResourceService;
import gr.uoa.di.madgik.resourcecatalogue.service.ServiceService;
import gr.uoa.di.madgik.resourcecatalogue.service.UserspaceStatisticsService.Interval;
import gr.uoa.di.madgik.resourcecatalogue.service.UserspaceStatisticsService.Query;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;
import org.springframework.core.io.buffer.DataBufferLimitException;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Runs the manager against a local HTTP server standing in for Userspace, so the real requests
 * (path encoding, {@code pid[]}, query params, token header) are checked.
 */
class UserspaceStatisticsManagerUnitTest {

    private HttpServer server;
    private final List<String> requests = new CopyOnWriteArrayList<>();
    private final List<String> tokens = new CopyOnWriteArrayList<>();
    private final List<String> encodings = new CopyOnWriteArrayList<>();
    private final CountDownLatch finished = new CountDownLatch(1);
    private final WebClient.Builder sharedBuilder = WebClient.builder();
    private ExecutorService serverThreads;
    private UserspaceStatisticsProperties properties;
    private volatile Function<String, String> responder = rawUri -> "{}";
    /** Answers instead of the {@link #responder} the requests it returns a handler for. */
    private volatile Function<String, HttpHandler> failure = rawUri -> null;
    private ServiceService serviceService;
    private DatasourceService datasourceService;
    private OrganisationService organisationService;
    private PublicResourceService<ServiceBundle> publicServiceService;
    private PublicResourceService<DatasourceBundle> publicDatasourceService;
    private UserspaceStatisticsManager manager;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        serverThreads = Executors.newCachedThreadPool();
        server.setExecutor(serverThreads);
        server.createContext("/", exchange -> {
            String rawUri = exchange.getRequestURI().getRawPath()
                    + (exchange.getRequestURI().getRawQuery() != null ? "?" + exchange.getRequestURI().getRawQuery() : "");
            requests.add(rawUri);
            tokens.add(exchange.getRequestHeaders().getFirst("X-User-Token"));
            encodings.add(String.valueOf(exchange.getRequestHeaders().getFirst("Accept-Encoding")));
            HttpHandler handler = failure.apply(rawUri);
            (handler != null ? handler : answer(200, "application/json", responder.apply(rawUri))).handle(exchange);
        });
        server.start();

        properties = new UserspaceStatisticsProperties();
        properties.setUrl("http://127.0.0.1:" + server.getAddress().getPort() + "/api/v1/statistics/services");
        properties.setToken(" secret ");
        serviceService = mock(ServiceService.class);
        datasourceService = mock(DatasourceService.class);
        organisationService = mock(OrganisationService.class);
        publicServiceService = mock(PublicResourceService.class);
        publicDatasourceService = mock(PublicResourceService.class);
        OrganisationBundle organisation = new OrganisationBundle();
        Identifiers organisationIdentifiers = new Identifiers();
        organisationIdentifiers.setPid("21.15124/orgpublic");
        organisation.setIdentifiers(organisationIdentifiers);
        when(organisationService.get("prov")).thenReturn(organisation);
        manager = newManager(properties);
    }

    @AfterEach
    void tearDown() {
        finished.countDown();
        server.stop(0);
        serverThreads.shutdownNow();
    }

    private static HttpHandler answer(int status, String contentType, String body) {
        return exchange -> {
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", contentType);
            if (status == 302) {
                exchange.getResponseHeaders().add("Location", "/login");
            }
            exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        };
    }

    /** Accepts the request and never answers. */
    private void stall(HttpExchange exchange) {
        await(Duration.ofMinutes(1));
        exchange.close();
    }

    /** Sends a byte every few milliseconds, without an end. */
    private void drip(HttpExchange exchange) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, 0);
        while (!await(Duration.ofMillis(20))) {
            exchange.getResponseBody().write(' ');
            exchange.getResponseBody().flush();
        }
        exchange.close();
    }

    /** Whether the test finished within the given time. */
    private boolean await(Duration time) {
        try {
            return finished.await(time.toMillis(), TimeUnit.MILLISECONDS);
        } catch (InterruptedException e) {
            return true;
        }
    }

    private UserspaceStatisticsManager newManager(UserspaceStatisticsProperties properties) {
        return new UserspaceStatisticsManager(properties, serviceService, datasourceService, organisationService,
                publicServiceService, publicDatasourceService, sharedBuilder);
    }

    private static ServiceBundle bundle(String id, String name, String pid) {
        ServiceBundle bundle = new ServiceBundle();
        bundle.setId(id);
        LinkedHashMap<String, Object> service = new LinkedHashMap<>();
        service.put("name", name);
        bundle.setService(service);
        Identifiers identifiers = new Identifiers();
        identifiers.setPid(pid);
        bundle.setIdentifiers(identifiers);
        return bundle;
    }

    private static DatasourceBundle datasource(String id, String name, String pid) {
        DatasourceBundle bundle = new DatasourceBundle();
        bundle.setId(id);
        LinkedHashMap<String, Object> datasource = new LinkedHashMap<>();
        datasource.put("name", name);
        bundle.setDatasource(datasource);
        Identifiers identifiers = new Identifiers();
        identifiers.setPid(pid);
        bundle.setIdentifiers(identifiers);
        return bundle;
    }

    @SuppressWarnings("unchecked")
    private void providerHas(ServiceBundle... bundles) {
        providerHas(List.of(bundles), List.of());
    }

    @SuppressWarnings("unchecked")
    private void providerHas(List<ServiceBundle> services, List<DatasourceBundle> datasources) {
        Paging<ServiceBundle> servicePaging = mock(Paging.class);
        when(servicePaging.getResults()).thenReturn(services);
        when(publicServiceService.getAllResourcesOfAnOrganisation(any(), any(FacetFilter.class))).thenReturn(servicePaging);
        Paging<DatasourceBundle> datasourcePaging = mock(Paging.class);
        when(datasourcePaging.getResults()).thenReturn(datasources);
        when(publicDatasourceService.getAllResourcesOfAnOrganisation(any(), any(FacetFilter.class))).thenReturn(datasourcePaging);
    }

    @Test
    void serviceCallEncodesThePidAndSendsTheRangeAndToken() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        responder = uri -> """
                {"pid":"21.15124/abc","usage_counts_views":null,"series":[
                {"period_start":"2026-11-25","usage_counts_views":null},
                {"period_start":"2026-11-30","usage_counts_views":3}]}""";

        Map<String, Object> stats = manager.getServiceStatistics("svc",
                new Query(LocalDate.parse("2026-11-25"), LocalDate.parse("2026-12-10"), Interval.WEEK));

        assertEquals(List.of("/api/v1/statistics/services/21.15124%2Fabc"
                + "?start_date=2026-11-25&end_date=2026-12-10&interval=week"), requests);
        assertEquals(List.of("secret"), tokens);
        assertEquals(List.of("gzip"), encodings);
        assertNull(stats.get("usage_counts_views"), "null views must stay null");
        assertEquals(2, ((List<?>) stats.get("series")).size());
    }

    @Test
    void serviceWithoutPidDoesNotCallUserspace() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", null));
        assertTrue(manager.getServiceStatistics("svc").isEmpty());
        assertTrue(requests.isEmpty());
    }

    @Test
    void identicalRequestsAreServedFromTheCacheButDifferentRangesAreNot() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        responder = uri -> "{\"pid\":\"21.15124/abc\",\"usage_counts_views\":5}";

        manager.getServiceStatistics("svc");
        manager.getServiceStatistics("svc");
        assertEquals(1, requests.size());

        manager.getServiceStatistics("svc", new Query(LocalDate.parse("2026-12-01"), null, null));
        assertEquals(2, requests.size());
    }

    @Test
    void providerUsesOneBatchCallAndCountsMissingPidsAsZero() {
        providerHas(bundle("a", "A", "21.15124/aaa"), bundle("b", "B", "21.15124/bbb"),
                bundle("c", "C", "21.15124/ccc"), bundle("d", "D", null));
        // Userspace silently omits ccc
        responder = uri -> """
                {"statistics":[
                {"pid":"21.15124/aaa","usage_counts_views":4,"usage_counts_unique_views":2},
                {"pid":"21.15124/bbb","usage_counts_views":6,"usage_counts_unique_views":3}],
                "next_from_id":null}""";

        Map<String, Object> result = manager.getProviderStatistics("prov");

        assertEquals(1, requests.size());
        String uri = requests.get(0);
        assertTrue(uri.startsWith("/api/v1/statistics/services?"), uri);
        assertTrue(uri.contains("limit=100"), uri);
        for (String pid : List.of("aaa", "bbb", "ccc")) {
            assertTrue(uri.contains("pid%5B%5D=21.15124/" + pid), uri);
        }
        @SuppressWarnings("unchecked")
        Map<String, Object> totals = (Map<String, Object>) result.get("totals");
        assertEquals(10L, totals.get("usage_counts_views"));
        assertEquals(5L, totals.get("usage_counts_unique_views"));
        List<?> services = (List<?>) result.get("services");
        assertEquals(4, services.size());
        assertEquals(0L, ((Map<?, ?>) services.get(2)).get("usage_counts_views"));
    }

    @Test
    void providerSplitsMoreThan100PidsIntoChunks() {
        List<ServiceBundle> bundles = new ArrayList<>();
        for (int i = 0; i < 230; i++) {
            bundles.add(bundle("id" + i, "S" + i, "21.15124/p" + i));
        }
        providerHas(bundles.toArray(new ServiceBundle[0]));
        responder = uri -> "{\"statistics\":[],\"next_from_id\":null}";

        manager.getProviderStatistics("prov");

        assertEquals(3, requests.size());
    }

    @Test
    void providerFollowsNextFromId() {
        providerHas(bundle("a", "A", "21.15124/aaa"));
        responder = uri -> uri.contains("from_id=7")
                ? "{\"statistics\":[{\"pid\":\"21.15124/aaa\",\"usage_counts_views\":9}],\"next_from_id\":null}"
                : "{\"statistics\":[],\"next_from_id\":7}";

        Map<String, Object> result = manager.getProviderStatistics("prov");

        assertEquals(2, requests.size());
        assertTrue(requests.get(1).contains("from_id=7"));
        @SuppressWarnings("unchecked")
        Map<String, Object> totals = (Map<String, Object>) result.get("totals");
        assertEquals(9L, totals.get("usage_counts_views"));
    }

    @Test
    void providerSumsSeriesPerPeriodKeepingNullBeforeTracking() {
        providerHas(bundle("a", "A", "21.15124/aaa"), bundle("b", "B", "21.15124/bbb"));
        responder = uri -> """
                {"statistics":[
                {"pid":"21.15124/aaa","usage_counts_views":3,"usage_counts_unique_views":3,"series":[
                  {"period_start":"2026-11-16","usage_counts_views":null,"usage_counts_unique_views":null},
                  {"period_start":"2026-11-23","usage_counts_views":1,"usage_counts_unique_views":1},
                  {"period_start":"2026-11-30","usage_counts_views":2,"usage_counts_unique_views":2}]},
                {"pid":"21.15124/bbb","usage_counts_views":4,"usage_counts_unique_views":2,"series":[
                  {"period_start":"2026-11-16","usage_counts_views":null,"usage_counts_unique_views":null},
                  {"period_start":"2026-11-23","usage_counts_views":0,"usage_counts_unique_views":0},
                  {"period_start":"2026-11-30","usage_counts_views":4,"usage_counts_unique_views":2}]}],
                "next_from_id":null}""";

        Map<String, Object> result = manager.getProviderStatistics("prov",
                new Query(LocalDate.parse("2026-11-16"), null, Interval.WEEK));

        assertTrue(requests.get(0).contains("start_date=2026-11-16&interval=week"), requests.get(0));
        @SuppressWarnings("unchecked")
        Map<String, Object> totals = (Map<String, Object>) result.get("totals");
        List<?> series = (List<?>) totals.get("series");
        assertEquals(3, series.size());
        assertNull(((Map<?, ?>) series.get(0)).get("usage_counts_views"));
        assertEquals(1L, ((Map<?, ?>) series.get(1)).get("usage_counts_views"));
        assertEquals(6L, ((Map<?, ?>) series.get(2)).get("usage_counts_views"));
        assertEquals(4L, ((Map<?, ?>) series.get(2)).get("usage_counts_unique_views"));
    }

    @Test
    void datasourceCallUsesItsPid() {
        when(datasourceService.getOrElseReturnNull("ds")).thenReturn(datasource("ds", "D", "21.15124/CWCmGM"));
        responder = uri -> "{\"pid\":\"21.15124/CWCmGM\",\"usage_counts_views\":3,\"usage_counts_unique_views\":1}";

        Map<String, Object> stats = manager.getDatasourceStatistics("ds", Query.ALL_TIME);

        assertEquals(List.of("/api/v1/statistics/services/21.15124%2FCWCmGM"), requests);
        assertEquals(3, stats.get("usage_counts_views"));
    }

    @Test
    void providerTotalsCountPublicServicesAndDatasourcesByThePublicProviderId() {
        providerHas(List.of(bundle("a", "A", "21.15124/aaa")), List.of(datasource("d", "D", "21.15124/ddd")));
        responder = uri -> """
                {"statistics":[
                {"pid":"21.15124/aaa","usage_counts_views":4,"usage_counts_unique_views":2},
                {"pid":"21.15124/ddd","usage_counts_views":3,"usage_counts_unique_views":1}],
                "next_from_id":null}""";

        Map<String, Object> result = manager.getProviderStatistics("prov");

        assertEquals(1, requests.size());
        @SuppressWarnings("unchecked")
        Map<String, Object> totals = (Map<String, Object>) result.get("totals");
        assertEquals(7L, totals.get("usage_counts_views"));
        assertEquals(3L, totals.get("usage_counts_unique_views"));
        List<?> entries = (List<?>) result.get("services");
        assertEquals("service", ((Map<?, ?>) entries.get(0)).get("type"));
        assertEquals("datasource", ((Map<?, ?>) entries.get(1)).get("type"));

        // the public layer refers to the Provider by its public id, not the internal one
        org.mockito.Mockito.verify(publicServiceService).getAllResourcesOfAnOrganisation(org.mockito.ArgumentMatchers.eq("21.15124/orgpublic"), any(FacetFilter.class));
        org.mockito.Mockito.verify(publicDatasourceService).getAllResourcesOfAnOrganisation(org.mockito.ArgumentMatchers.eq("21.15124/orgpublic"), any(FacetFilter.class));
        // the private layer is not used for the Provider's resources
        org.mockito.Mockito.verify(serviceService, org.mockito.Mockito.never()).getAll(any(FacetFilter.class));
        org.mockito.Mockito.verify(datasourceService, org.mockito.Mockito.never()).getAll(any(FacetFilter.class));
    }

    @Test
    void unconfiguredFeatureDoesNotCallUserspace() {
        UserspaceStatisticsManager disabled = newManager(new UserspaceStatisticsProperties());
        assertTrue(disabled.getServiceStatistics("svc").isEmpty());
        assertTrue(((List<?>) disabled.getProviderStatistics("prov").get("services")).isEmpty());
        assertTrue(requests.isEmpty());
    }

    @Test
    void queryValidationMatchesUserspace() {
        LocalDate start = LocalDate.parse("2026-01-01");
        assertThrows(IllegalArgumentException.class, () -> new Query(null, null, Interval.DAY));
        assertThrows(IllegalArgumentException.class, () -> new Query(start, start.minusDays(1), null));
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        new Query(today, null, Interval.DAY);
        assertThrows(IllegalArgumentException.class, () -> new Query(today.plusDays(2), null, null));
        // 366 days is the limit, 367 is too many
        new Query(start, start.plusDays(365), Interval.DAY);
        assertThrows(IllegalArgumentException.class, () -> new Query(start, start.plusDays(366), Interval.DAY));
        // weeks start on Monday: 2026-01-01 is a Thursday, so the first week starts on 2025-12-29
        new Query(start, start.plusWeeks(365), Interval.WEEK);
        assertThrows(IllegalArgumentException.class, () -> new Query(start, start.plusWeeks(366), Interval.WEEK));
        assertThrows(IllegalArgumentException.class, () -> Query.parseInterval("hour"));
        assertEquals(Interval.MONTH, Query.parseInterval("Month"));
        assertNull(Query.parseInterval(null));
    }

    static Stream<Arguments> unusableResponses() {
        String json = "application/json";
        return Stream.of(
                arguments("bad request", answer(400, json, "{}")),
                arguments("bad token", answer(401, json, "{}")),
                arguments("forbidden", answer(403, json, "{}")),
                arguments("too many requests", answer(429, json, "{}")),
                arguments("server error", answer(500, json, "{}")),
                arguments("unavailable", answer(503, "text/html", "<html></html>")),
                arguments("redirect to a login page", answer(302, json, "")),
                arguments("no content", answer(204, json, "")),
                arguments("empty body", answer(200, json, "")),
                arguments("JSON null", answer(200, json, "null")),
                arguments("HTML", answer(200, "text/html", "<html></html>")),
                arguments("truncated JSON", answer(200, json, "{\"statistics\":[")),
                arguments("not an object", answer(200, json, "[]")),
                arguments("without the expected fields", answer(200, json, "{\"error\":\"x\"}")),
                arguments("statistics without a PID", answer(200, json, "{\"statistics\":[{\"usage_counts_views\":1}]}")),
                arguments("closed connection", (HttpHandler) HttpExchange::close));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("unusableResponses")
    void unusableResponseIsAFailureAndNotZeroViews(String description, HttpHandler response) {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        when(datasourceService.getOrElseReturnNull("ds")).thenReturn(datasource("ds", "D", "21.15124/ddd"));
        providerHas(bundle("a", "A", "21.15124/aaa"));
        failure = uri -> response;

        assertUnavailable(() -> manager.getServiceStatistics("svc"));
        assertUnavailable(() -> manager.getDatasourceStatistics("ds", Query.ALL_TIME));
        assertUnavailable(() -> manager.getProviderStatistics("prov"));
    }

    private void assertUnavailable(Executable call) {
        ResourceException e = assertThrows(ResourceException.class, call);
        assertEquals(HttpStatus.BAD_GATEWAY, e.getStatus());
        assertEquals("Usage statistics are temporarily unavailable", e.getMessage());
        assertNotNull(e.getCause(), "the cause is needed in the log");
    }

    @Test
    void unreachableServerIsAFailure() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        server.stop(0);

        assertUnavailable(() -> manager.getServiceStatistics("svc"));
    }

    @Test
    void unknownPidIsEmptyForAServiceAndZeroForAProvider() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        providerHas(bundle("svc", "S", "21.15124/abc"));
        failure = uri -> uri.contains("pid%5B%5D") ? null : answer(404, "application/json", "{}");
        responder = uri -> "{\"statistics\":[],\"next_from_id\":null}";

        assertTrue(manager.getServiceStatistics("svc").isEmpty());
        assertEquals(0L, totalViews(manager.getProviderStatistics("prov")));
    }

    @Test
    void notFoundBatchIsAFailure() {
        providerHas(bundle("a", "A", "21.15124/aaa"));
        failure = uri -> answer(404, "application/json", "{}");

        assertUnavailable(() -> manager.getProviderStatistics("prov"));
    }

    private static Object totalViews(Map<String, Object> providerStatistics) {
        return ((Map<?, ?>) providerStatistics.get("totals")).get("usage_counts_views");
    }

    private void providerHasServices(int count) {
        providerHas(IntStream.range(0, count).mapToObj(i -> bundle("id" + i, "S" + i, pid(i))).toArray(ServiceBundle[]::new));
    }

    private static String pid(int i) {
        return "21.15124/p" + i + "x";
    }

    /** One view for each of the PIDs in the request, plus the given fields. */
    private static String oneViewEach(String uri, String fields) {
        return Stream.of(uri.split("[?&]")).filter(param -> param.startsWith("pid%5B%5D="))
                .map(param -> "{\"pid\":\"" + param.substring("pid%5B%5D=".length())
                        + "\",\"usage_counts_views\":1,\"usage_counts_unique_views\":1" + fields + "}")
                .collect(Collectors.joining(",", "{\"statistics\":[", "],\"next_from_id\":null}"));
    }

    @Test
    void oneFailedBatchFailsTheProviderAndARetryOnlyAsksForTheRest() {
        providerHasServices(150);
        responder = uri -> oneViewEach(uri, "");
        failure = uri -> uri.contains(pid(149)) ? answer(500, "application/json", "{}") : null;

        assertUnavailable(() -> manager.getProviderStatistics("prov"));
        assertEquals(2, requests.size());

        failure = uri -> null;
        assertEquals(150L, totalViews(manager.getProviderStatistics("prov")));
        assertEquals(3, requests.size());
        assertFalse(requests.get(2).contains(pid(0)), "the first batch must come from the cache");
    }

    @Test
    void endlessPagesAreAFailure() {
        providerHas(bundle("a", "A", "21.15124/aaa"));
        responder = uri -> "{\"statistics\":[],\"next_from_id\":7}";

        assertUnavailable(() -> manager.getProviderStatistics("prov"));
        assertEquals(50, requests.size());
    }

    @Test
    void failureIsNotCached() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        responder = uri -> "{\"pid\":\"21.15124/abc\",\"usage_counts_views\":5}";
        failure = uri -> answer(500, "application/json", "{}");
        assertUnavailable(() -> manager.getServiceStatistics("svc"));

        failure = uri -> null;
        assertEquals(5, manager.getServiceStatistics("svc").get("usage_counts_views"));
    }

    @Test
    void onlyViewsAreReturned() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        responder = uri -> """
                {"pid":"21.15124/abc","usage_counts_views":5,"usage_counts_unique_views":2,"orders":9,"owner":"x","series":[
                {"period_start":"2026-11-30","usage_counts_views":5,"usage_counts_unique_views":2,"orders":9}]}""";

        Map<String, Object> stats = manager.getServiceStatistics("svc",
                new Query(LocalDate.parse("2026-11-30"), null, Interval.WEEK));

        assertEquals(Map.of("usage_counts_views", 5, "usage_counts_unique_views", 2, "series", List.of(
                Map.of("period_start", "2026-11-30", "usage_counts_views", 5, "usage_counts_unique_views", 2))), stats);
    }

    @Test
    void stalledServerFailsAfterTheResponseTimeout() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        properties.setResponseTimeout(Duration.ofMillis(200));
        failure = uri -> this::stall;

        assertFailsWithin5Seconds(() -> newManager(properties).getServiceStatistics("svc"));
    }

    @Test
    void slowResponseFailsAfterTheCallTimeout() {
        when(serviceService.getOrElseReturnNull("svc")).thenReturn(bundle("svc", "S", "21.15124/abc"));
        properties.setCallTimeout(Duration.ofMillis(300));
        failure = uri -> this::drip;

        assertFailsWithin5Seconds(() -> newManager(properties).getServiceStatistics("svc"));
    }

    @Test
    void manyBatchesFailAfterTheTotalTimeout() {
        providerHasServices(2000);
        properties.setTotalTimeout(Duration.ofMillis(500));
        responder = uri -> {
            await(Duration.ofMillis(100));
            return oneViewEach(uri, "");
        };

        assertFailsWithin5Seconds(() -> newManager(properties).getProviderStatistics("prov"));
        assertTrue(requests.size() < 20, requests.size() + " of the 20 batches were requested");
    }

    private void assertFailsWithin5Seconds(Executable call) {
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> assertUnavailable(call));
    }

    /** The series of a day-by-day request over 366 days. */
    private static String dailySeries() {
        LocalDate start = LocalDate.parse("2025-01-01");
        return IntStream.range(0, 366)
                .mapToObj(day -> "{\"period_start\":\"" + start.plusDays(day) + "\",\"usage_counts_views\":1,\"usage_counts_unique_views\":1}")
                .collect(Collectors.joining(",", ",\"series\":[", "]"));
    }

    private static Query daily() {
        return new Query(LocalDate.parse("2025-01-01"), LocalDate.parse("2026-01-01"), Interval.DAY);
    }

    @Test
    void fullBatchWithADailySeriesIsReadAndLeavesOtherClientsAlone() {
        providerHasServices(100);
        String series = dailySeries();
        responder = uri -> oneViewEach(uri, series);

        Map<String, Object> result = manager.getProviderStatistics("prov", daily());

        assertEquals(100L, totalViews(result));
        List<?> totals = (List<?>) ((Map<?, ?>) result.get("totals")).get("series");
        assertEquals(366, totals.size());
        assertEquals(100L, ((Map<?, ?>) totals.get(365)).get("usage_counts_views"));

        // the same response is still too large for a client with the default limit
        Exception e = assertThrows(Exception.class, () -> sharedBuilder.build().get()
                .uri(URI.create(properties.getUrl().replaceAll("/api.*", "") + requests.get(0)))
                .retrieve().bodyToMono(String.class).block());
        assertTrue(Stream.iterate((Throwable) e, Objects::nonNull, Throwable::getCause)
                .anyMatch(DataBufferLimitException.class::isInstance), e.toString());
    }

    @Test
    void cacheIsLimitedByTheNumberOfPeriods() {
        providerHasServices(700);
        String series = dailySeries();
        responder = uri -> oneViewEach(uri, series);

        manager.getProviderStatistics("prov", daily());

        Cache<?, ?> cache = (Cache<?, ?>) ReflectionTestUtils.getField(manager, "cache");
        cache.cleanUp();
        // 200000 periods, and each entry counts 366 plus one
        assertTrue(cache.estimatedSize() > 0 && cache.estimatedSize() <= 200_000 / 367, "entries: " + cache.estimatedSize());
    }
}

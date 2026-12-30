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

import com.sun.net.httpserver.HttpServer;
import gr.uoa.di.madgik.registry.domain.FacetFilter;
import gr.uoa.di.madgik.registry.domain.Paging;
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
import org.springframework.web.reactive.function.client.WebClient;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Function;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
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
    private volatile Function<String, String> responder = rawUri -> "{}";
    private ServiceService serviceService;
    private DatasourceService datasourceService;
    private OrganisationService organisationService;
    private PublicResourceService<ServiceBundle> publicServiceService;
    private PublicResourceService<DatasourceBundle> publicDatasourceService;
    private UserspaceStatisticsManager manager;

    @BeforeEach
    void setUp() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", exchange -> {
            String rawUri = exchange.getRequestURI().getRawPath()
                    + (exchange.getRequestURI().getRawQuery() != null ? "?" + exchange.getRequestURI().getRawQuery() : "");
            requests.add(rawUri);
            tokens.add(exchange.getRequestHeaders().getFirst("X-User-Token"));
            byte[] body = responder.apply(rawUri).getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();

        UserspaceStatisticsProperties properties = new UserspaceStatisticsProperties();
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
        server.stop(0);
    }

    private UserspaceStatisticsManager newManager(UserspaceStatisticsProperties properties) {
        return new UserspaceStatisticsManager(properties, serviceService, datasourceService, organisationService,
                publicServiceService, publicDatasourceService, WebClient.builder());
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
}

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
import gr.uoa.di.madgik.registry.domain.Paging;
import gr.uoa.di.madgik.registry.domain.Resource;
import gr.uoa.di.madgik.registry.service.ParserService;
import gr.uoa.di.madgik.registry.service.SearchService;
import gr.uoa.di.madgik.resourcecatalogue.domain.Event;
import gr.uoa.di.madgik.resourcecatalogue.domain.OrganisationBundle;
import gr.uoa.di.madgik.resourcecatalogue.domain.ServiceBundle;
import gr.uoa.di.madgik.resourcecatalogue.dto.MapValues;
import gr.uoa.di.madgik.resourcecatalogue.dto.Value;
import gr.uoa.di.madgik.resourcecatalogue.service.Analytics;
import gr.uoa.di.madgik.resourcecatalogue.service.OrganisationService;
import gr.uoa.di.madgik.resourcecatalogue.service.StatisticsService;
import gr.uoa.di.madgik.resourcecatalogue.service.VocabularyService;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import org.postgresql.jdbc.PgArray;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;

@Component
@Order(Ordered.LOWEST_PRECEDENCE)
@EnableScheduling
public class DefaultStatisticsManager implements StatisticsService {

    private static final Logger logger = LoggerFactory.getLogger(DefaultStatisticsManager.class);
    private final Analytics analyticsService;
    private final OrganisationService organisationService;
    private final SearchService searchService;
    private final ParserService parserService;
    private final ServiceManager serviceBundleManager;
    private final VocabularyService vocabularyService;
    private final DataSource dataSource;

    @org.springframework.beans.factory.annotation.Value("${elastic.index.max_result_window:10000}")
    private int maxQuantity;

    DefaultStatisticsManager(Analytics analyticsService,
                             OrganisationService organisationService,
                             SearchService searchService, ParserService parserService,
                             DataSource dataSource,
                             ServiceManager serviceBundleManager, VocabularyService vocabularyService) {
        this.analyticsService = analyticsService;
        this.organisationService = organisationService;
        this.searchService = searchService;
        this.parserService = parserService;
        this.serviceBundleManager = serviceBundleManager;
        this.vocabularyService = vocabularyService;
        this.dataSource = dataSource;
    }

    @Override
    public Map<String, Integer> addToProject(String id, Interval by) {
        throw new UnsupportedOperationException("Not implemented");
    }

    @Override
    public Map<String, Integer> providerAddToProject(String id, Interval by) {
        FacetFilter filter = new FacetFilter();
        filter.addFilter("resource_owner", id);
        Map<String, Integer> providerAddToProject = serviceBundleManager.getAll(filter).getResults()
                .stream()
                .flatMap(s -> addToProject(s.getId(), by).entrySet().stream())
                .collect(Collectors.groupingBy(Map.Entry::getKey, Collectors.summingInt(Map.Entry::getValue)));

        return new TreeMap<>(providerAddToProject);
    }

    @Override
    public Map<String, Integer> visits(String id, Interval by) {
        throw new UnsupportedOperationException("Method has been removed");
    }

    @Override
    public Map<String, Integer> providerVisits(String id, Interval by) {
        throw new UnsupportedOperationException("Method has been removed");
    }

    @Override
    public Map<String, Float> providerVisitation(String id, Interval by) {
        throw new UnsupportedOperationException("Method has been removed");
    }

    public Map<ZonedDateTime, Map<String, Long>> events(Event.UserActionType type, Instant from, Instant to, Interval by) {
        Map<ZonedDateTime, Map<String, Long>> results = new LinkedHashMap<>();
        Paging<Resource> resources = searchService.cqlQuery(
                String.format("type=\"%s\" AND creation_date > %s AND creation_date < %s",
                        type, from.toEpochMilli(), to.toEpochMilli()), "event",
                maxQuantity, 0, "creation_date", "ASC");
        List<Event> events = resources
                .getResults()
                .stream()
                .map(resource -> parserService.deserialize(resource, Event.class))
                .collect(Collectors.toList());


        ZonedDateTime start = from.atZone(ZoneId.systemDefault());
        ZonedDateTime stop = to.atZone(ZoneId.systemDefault());

        Map<ZonedDateTime, List<Event>> eventsByDate = new LinkedHashMap<>();

        while (!start.isAfter(stop)) {
            ZonedDateTime endDate = addInterval(start, by);
            List<Event> weekEvents = new LinkedList<>();

            events = events
                    .stream()
                    .map(event -> {
                        if (endDate.toInstant().toEpochMilli() > event.getInstant()) {
                            weekEvents.add(event);
                            return null;
                        } else
                            return event;
                    })
                    .filter(Objects::nonNull)
                    .collect(Collectors.toList());
//            weekEvents.sort(Comparator.comparing(Event::getService));
            eventsByDate.put(start, weekEvents);
            start = endDate;
        }

        for (Map.Entry<ZonedDateTime, List<Event>> weekEntry : eventsByDate.entrySet()) {
            Map<String, Long> weekResults = weekEntry.getValue()
                    .stream()
                    .collect(Collectors.groupingBy(Event::getService, Collectors.counting()));

            weekResults = weekResults.entrySet().stream()
                    .sorted(Map.Entry.comparingByKey())
                    .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue,
                            (oldValue, newValue) -> oldValue, LinkedHashMap::new));

            results.put(weekEntry.getKey(), weekResults);
        }


        return results;

    }

    private ZonedDateTime addInterval(ZonedDateTime date, Interval by) {
        return switch (by) {
            case DAY -> date.plusDays(1);
            case WEEK -> date.plusWeeks(1);
            case MONTH -> date.plusMonths(1);
            case YEAR -> date.plusYears(1);
        };
    }

    @Override
    public List<MapValues> mapServicesToProviderCountry() {
        Map<String, Set<Value>> mapValues = new HashMap<>();
        for (String place : vocabularyService.getRegion("WW")) {
            mapValues.put(place, new HashSet<>());
        }
        mapValues.put("OT", new HashSet<>());
        mapValues.put("EL", new HashSet<>());
        mapValues.put("UK", new HashSet<>());
        FacetFilter ff = new FacetFilter();
        ff.setQuantity(maxQuantity);

        Map<String, Set<String>> providerCountries = providerCountriesMap();

        List<ServiceBundle> allServices = serviceBundleManager.getAll(ff, null).getResults();
        for (ServiceBundle serviceBundle : allServices) {
            Value value = new Value(serviceBundle.getId(), (String) serviceBundle.getService().get("name"));

            Set<String> countries = new HashSet<>(providerCountries.get(serviceBundle.getService().get("resourceOwner")));
            for (String country : countries) {
                if (mapValues.get(country) == null) {
                    continue;
                }
                Set<Value> values = mapValues.get(country);
                values.add(value);
                mapValues.put(country, values);
            }
        }

        return toListMapValues(mapValues);
    }

    @Override
    public List<MapValues> mapServicesToVocabulary(String providerId, String vocType) {
        Map<String, Set<Value>> vocabularyServices = new HashMap<>();

        NamedParameterJdbcTemplate namedParameterJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
        MapSqlParameterSource in = new MapSqlParameterSource();
        in.addValue("resourceOwner", providerId);

        String query = "select resource_internal_id,name," + vocType +
                " from service_view where active=true and published=false";
        if (providerId != null) {
            query += " and resource_owner='" + providerId + "'";
        }

        List<Map<String, Object>> records = namedParameterJdbcTemplate.queryForList(query, in);

        try {
            for (Map<String, Object> entry : records) {
                Value value = new Value();
                value.setId(entry.get("resource_internal_id").toString());
                value.setName(entry.get("name").toString());

                // TODO: refactor this code and Vocabulary enum
                String[] vocabularyValues;
                if (!vocType.equals("order_type")) { // because order type is not multivalued
                    PgArray pgArray = ((PgArray) entry.get(vocType));
                    vocabularyValues = ((String[]) pgArray.getArray());
                } else {
                    vocabularyValues = new String[]{((String) entry.get(vocType))};
                }

                for (String voc : vocabularyValues) {
                    Set<Value> values;
                    if (vocabularyServices.containsKey(voc)) {
                        values = vocabularyServices.get(voc);
                    } else {
                        values = new HashSet<>();
                    }
                    values.add(value);
                    vocabularyServices.put(voc, values);
                }
            }
        } catch (SQLException throwables) {
            logger.error(throwables.getMessage(), throwables);
        }

        return toListMapValues(vocabularyServices);
    }

    private Map<String, Set<String>> providerCountriesMap() {
        Map<String, Set<String>> providerCountries = new HashMap<>();
        String[] world = vocabularyService.getRegion("WW");
        String[] eu = vocabularyService.getRegion("EU");

        FacetFilter ff = new FacetFilter();
        ff.setQuantity(maxQuantity);

        for (OrganisationBundle organisationBundle : organisationService.getAll(ff, null).getResults()) {
            Set<String> countries = new HashSet<>();
            String country = (String) organisationBundle.getOrganisation().get("country");
            if (country.equalsIgnoreCase("WW")) {
                countries.addAll(Arrays.asList(world));
            } else if (country.equalsIgnoreCase("EU")) {
                countries.addAll(Arrays.asList(eu));
            } else {
                countries.add(country);
            }
            providerCountries.put(organisationBundle.getId(), countries);
        }
        return providerCountries;
    }

    private List<MapValues> toListMapValues(Map<String, Set<Value>> mapSetValues) {
        List<MapValues> mapValuesList = new ArrayList<>();
        for (Map.Entry<String, Set<Value>> entry : mapSetValues.entrySet()) {
            if (!entry.getValue().isEmpty()) {
                MapValues mapValues = new MapValues();
                mapValues.setKey(entry.getKey());
                mapValues.setValues(new ArrayList<>(entry.getValue()));
                mapValuesList.add(mapValues);
            }
        }
        return mapValuesList;
    }
}

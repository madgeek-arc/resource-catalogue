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

import gr.uoa.di.madgik.resourcecatalogue.dto.MapValues;
import gr.uoa.di.madgik.resourcecatalogue.dto.Value;
import gr.uoa.di.madgik.resourcecatalogue.service.StatisticsService;
import org.postgresql.jdbc.PgArray;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Primary;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

@Component
@Primary
@Order(Ordered.HIGHEST_PRECEDENCE)
public class ElasticStatisticsManager implements StatisticsService {

    private static final Logger logger = LoggerFactory.getLogger(ElasticStatisticsManager.class);

    private final DataSource dataSource;

    ElasticStatisticsManager(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    private static final Set<String> VOCABULARY_COLUMNS =
            Set.of("subcategories", "scientific_subdomains", "order_type");

    @Override
    public List<MapValues> mapServicesToVocabulary(String providerId, String vocType) {
        // vocType is used as a column name, which cannot be bound as a parameter: accept known columns only
        if (!VOCABULARY_COLUMNS.contains(vocType)) {
            throw new IllegalArgumentException("Unknown vocabulary: " + vocType + " ; Valid options: "
                    + String.join(", ", VOCABULARY_COLUMNS));
        }
        Map<String, Set<Value>> vocabularyServices = new HashMap<>();

        NamedParameterJdbcTemplate namedParameterJdbcTemplate = new NamedParameterJdbcTemplate(dataSource);
        MapSqlParameterSource in = new MapSqlParameterSource();

        String query = "select resource_internal_id,name," + vocType +
                " from service_view where active=true and published=false";
        if (providerId != null) {
            query += " and resource_owner=:resourceOwner";
            in.addValue("resourceOwner", providerId);
        }

        List<Map<String, Object>> records = namedParameterJdbcTemplate.queryForList(query, in);

        try {
            for (Map<String, Object> entry : records) {
                Value value = new Value();
                value.setId(entry.get("resource_internal_id").toString());
                value.setName(entry.get("name").toString());

                String[] vocabularyValues;
                if (!vocType.equals("order_type")) {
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

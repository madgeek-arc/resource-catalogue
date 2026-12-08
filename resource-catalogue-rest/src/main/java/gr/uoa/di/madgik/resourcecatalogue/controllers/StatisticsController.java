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

package gr.uoa.di.madgik.resourcecatalogue.controllers;


import gr.uoa.di.madgik.resourcecatalogue.dto.MapValues;
import gr.uoa.di.madgik.resourcecatalogue.service.StatisticsService;
import gr.uoa.di.madgik.resourcecatalogue.service.UserspaceStatisticsService;
import io.swagger.v3.oas.annotations.Hidden;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.context.annotation.Profile;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

@Hidden
@Profile("beyond")
@RestController
@RequestMapping(path = "stats", produces = {MediaType.APPLICATION_JSON_VALUE})
@Tag(name = "statistics", description = "Get information about KPIs usage statistics")
public class StatisticsController {

    private final StatisticsService statisticsService;
    private final UserspaceStatisticsService userspaceStatisticsService;

    StatisticsController(StatisticsService statisticsService,
                         UserspaceStatisticsService userspaceStatisticsService) {
        this.statisticsService = statisticsService;
        this.userspaceStatisticsService = userspaceStatisticsService;
    }

    @GetMapping(path = "provider/usage/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Object>> providerUsage(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                             @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix) {
        return new ResponseEntity<>(userspaceStatisticsService.getProviderStatistics(prefix + "/" + suffix), HttpStatus.OK);
    }

    @GetMapping(path = "service/usage/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Object>> serviceUsage(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                            @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix) {
        return new ResponseEntity<>(userspaceStatisticsService.getServiceStatistics(prefix + "/" + suffix), HttpStatus.OK);
    }

    @Deprecated(forRemoval = true)
    //    @Operation(summary = "Get visits per interval for a service.")
    @GetMapping(path = "service/visits/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Integer>> visits(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                       @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix,
                                                       @RequestParam(defaultValue = "MONTH") StatisticsService.Interval by) {
        String id = prefix + "/" + suffix;
//        return new ResponseEntity<>(statisticsService.visits(id, by), HttpStatus.OK);
        throw new UnsupportedOperationException("Method has been removed");
    }

    //    @Operation(summary = "Get addToProject per interval for a service.")
    @GetMapping(path = "service/addToProject/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Integer>> addToProject(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                             @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix,
                                                             @RequestParam(defaultValue = "MONTH") StatisticsService.Interval by) {
        String id = prefix + "/" + suffix;
        return new ResponseEntity<>(statisticsService.addToProject(id, by), HttpStatus.OK);
    }

    @Deprecated(forRemoval = true)
    //    @Operation(summary = "Get aggregate visits per interval for all services offered by a provider.")
    @GetMapping(path = "provider/visits/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Integer>> pVisits(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                        @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix,
                                                        @RequestParam(defaultValue = "MONTH") StatisticsService.Interval by) {
        String id = prefix + "/" + suffix;
        return new ResponseEntity<>(statisticsService.providerVisits(id, by), HttpStatus.OK);
//        throw new UnsupportedOperationException("Method has been removed");
    }

    //    @Operation(summary = "Get aggregate 'addToProject per interval for all services offered by a provider.")
    @GetMapping(path = "provider/addToProject/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Integer>> pAddToProject(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                              @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix,
                                                              @RequestParam(defaultValue = "MONTH") StatisticsService.Interval by) {
        String id = prefix + "/" + suffix;
        return new ResponseEntity<>(statisticsService.providerAddToProject(id, by), HttpStatus.OK);
    }

    @Deprecated(forRemoval = true)
    //    @Operation(summary = "Get percentage of visits for all services offered by a provider.")
    @GetMapping(path = "provider/visitation/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Float>> pVisitation(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                          @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix,
                                                          @RequestParam(defaultValue = "MONTH") StatisticsService.Interval by) {
        String id = prefix + "/" + suffix;
        return new ResponseEntity<>(statisticsService.providerVisitation(id, by), HttpStatus.OK);
//        throw new UnsupportedOperationException("Method has been removed");
    }

    //    @Operation(summary = "Get a relation between all Services and their Coordinating Country")
    @GetMapping(path = "provider/mapServicesToProviderCountry")
    public ResponseEntity<List<MapValues>> mapServicesToProviderCountry() {
        return new ResponseEntity<>(statisticsService.mapServicesToProviderCountry(), HttpStatus.OK);
    }

    //    @Operation(summary = "Providing the Provider's id, get the relation between all his services and a specific Vocabulary")
    @GetMapping(path = "provider/mapServicesToVocabulary")
    public ResponseEntity<List<MapValues>> mapServicesToVocabulary(@RequestParam(required = false) String providerId,
                                                                   @RequestParam String vocabulary) {
        return new ResponseEntity<>(statisticsService.mapServicesToVocabulary(providerId, vocabulary), HttpStatus.OK);
    }

    @Deprecated(forRemoval = true)
    //    @Operation(summary = "Get visits per interval for a datasource.")
    @GetMapping(path = "datasource/visits/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Integer>> datasourceVisits(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                                 @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix,
                                                                 @RequestParam(defaultValue = "MONTH") StatisticsService.Interval by) {
        String id = prefix + "/" + suffix;
//        return new ResponseEntity<>(statisticsService.visits(id, by), HttpStatus.OK);
        throw new UnsupportedOperationException("Method has been removed");
    }

    //    @Operation(summary = "Get addToProject per interval for a datasource.")
    @GetMapping(path = "datasource/addToProject/{prefix}/{suffix}")
    public ResponseEntity<Map<String, Integer>> datasourceAddToProject(@Parameter(description = "The left part of the ID before the '/'") @PathVariable("prefix") String prefix,
                                                                       @Parameter(description = "The right part of the ID after the '/'") @PathVariable("suffix") String suffix,
                                                                       @RequestParam(defaultValue = "MONTH") StatisticsService.Interval by) {
        String id = prefix + "/" + suffix;
        return new ResponseEntity<>(statisticsService.addToProject(id, by), HttpStatus.OK);
    }

}

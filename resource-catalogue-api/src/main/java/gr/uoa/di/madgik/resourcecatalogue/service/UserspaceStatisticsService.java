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

package gr.uoa.di.madgik.resourcecatalogue.service;

import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Locale;
import java.util.Map;

/**
 * Statistics (views and unique views) from the EOSC Userspace API.
 * All methods return an empty map (or null totals) when the feature is not configured, and throw a
 * {@link gr.uoa.di.madgik.registry.exception.ResourceException} with status 502 when Userspace cannot be reached
 * or its response is unusable, so that a failure is never mistaken for zero views.
 * Views are {@code null}, not zero, for the days before this Node started tracking them.
 */
public interface UserspaceStatisticsService {

    /** The maximum number of periods Userspace returns in a series. */
    int MAX_PERIODS = 366;

    /** The period of a series. */
    enum Interval {
        DAY, WEEK, MONTH, YEAR;

        String value() {
            return name().toLowerCase(Locale.ROOT);
        }
    }

    /**
     * The optional range and series interval of a statistics request. All the fields are in UTC.
     * Without dates the figures are all-time. With an interval, a series per period is also returned.
     *
     * @param startDate the first day to count, inclusive
     * @param endDate   the last day to count, inclusive; today when absent
     * @param interval  the period of the series
     */
    record Query(LocalDate startDate, LocalDate endDate, Interval interval) {

        public static final Query ALL_TIME = new Query(null, null, null);

        /**
         * Validate the same rules as Userspace, and that the range is not in the future, so that a bad request
         * fails here rather than as a Userspace failure.
         *
         * @throws IllegalArgumentException when the combination is not valid
         */
        public Query {
            if (interval != null && startDate == null) {
                throw new IllegalArgumentException("'interval' needs a 'start_date'");
            }
            if (startDate != null && startDate.isAfter(LocalDate.now(ZoneOffset.UTC))) {
                throw new IllegalArgumentException("'start_date' must not be in the future");
            }
            if (startDate != null && endDate != null && endDate.isBefore(startDate)) {
                throw new IllegalArgumentException("'end_date' must not be before 'start_date'");
            }
            if (interval != null && periods(startDate, effectiveEnd(endDate), interval) > MAX_PERIODS) {
                throw new IllegalArgumentException(
                        "'interval' must give at most " + MAX_PERIODS + " periods from 'start_date' to 'end_date' or today");
            }
        }

        /**
         * Parse an interval name, case-insensitively.
         *
         * @throws IllegalArgumentException when the name is not an interval
         */
        public static Interval parseInterval(String interval) {
            if (interval == null || interval.isBlank()) {
                return null;
            }
            try {
                return Interval.valueOf(interval.trim().toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                throw new IllegalArgumentException("'interval' must be one of day, week, month or year");
            }
        }

        /** The query parameters Userspace expects, in a stable order. */
        public Map<String, String> toParams() {
            Map<String, String> params = new java.util.LinkedHashMap<>();
            if (startDate != null) {
                params.put("start_date", startDate.toString());
            }
            if (endDate != null) {
                params.put("end_date", endDate.toString());
            }
            if (interval != null) {
                params.put("interval", interval.value());
            }
            return params;
        }

        private static LocalDate effectiveEnd(LocalDate endDate) {
            return endDate != null ? endDate : LocalDate.now(ZoneOffset.UTC);
        }

        /** The periods from {@code start} to {@code end}; the first one starts on {@code start} even mid-period. */
        private static long periods(LocalDate start, LocalDate end, Interval interval) {
            return switch (interval) {
                case DAY -> ChronoUnit.DAYS.between(start, end) + 1;
                case WEEK -> ChronoUnit.WEEKS.between(
                        start.with(TemporalAdjusters.previousOrSame(java.time.DayOfWeek.MONDAY)), end) + 1;
                case MONTH -> ChronoUnit.MONTHS.between(start.withDayOfMonth(1), end.withDayOfMonth(1)) + 1;
                case YEAR -> ChronoUnit.YEARS.between(start.withDayOfYear(1), end.withDayOfYear(1)) + 1;
            };
        }
    }

    /**
     * Get the statistics of a Service.
     *
     * @param id    the Service id
     * @param query the range and series interval
     * @return the {@code usage_counts_views} and {@code usage_counts_unique_views}, plus their {@code series} when an
     *         interval was asked; an empty map when Userspace doesn't know the PID, or there isn't one
     */
    Map<String, Object> getServiceStatistics(String id, Query query);

    /**
     * Get the statistics of a Datasource. Userspace serves Datasources like Services, by PID.
     *
     * @param id    the Datasource id
     * @param query the range and series interval
     * @return the {@code usage_counts_views} and {@code usage_counts_unique_views}, plus their {@code series} when an
     *         interval was asked; an empty map when Userspace doesn't know the PID, or there isn't one
     */
    Map<String, Object> getDatasourceStatistics(String id, Query query);

    /**
     * Get the statistics of all the Services and Datasources of a Provider.
     *
     * @param providerId the Provider id
     * @param query      the range and series interval
     * @return a map with the keys {@code totals} (counts summed over the Services and Datasources, plus the summed
     *         {@code series} when an interval was asked) and {@code services} (a list with the id, name, type
     *         {@code service} or {@code datasource} and counts of each one)
     */
    Map<String, Object> getProviderStatistics(String providerId, Query query);

    /** The statistics of a Service, all-time. */
    default Map<String, Object> getServiceStatistics(String id) {
        return getServiceStatistics(id, Query.ALL_TIME);
    }

    /** The statistics of the Services of a Provider, all-time. */
    default Map<String, Object> getProviderStatistics(String providerId) {
        return getProviderStatistics(providerId, Query.ALL_TIME);
    }
}

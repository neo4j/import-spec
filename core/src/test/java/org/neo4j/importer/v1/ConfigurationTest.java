/*
 * Copyright (c) "Neo4j"
 * Neo4j Sweden AB [https://neo4j.com]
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
package org.neo4j.importer.v1;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.params.provider.Arguments.argumentSet;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class ConfigurationTest {

    @ParameterizedTest
    @MethodSource("get_cases")
    void get_returns_setting_if_it_matches_type_and_name(
            Map<String, Object> settings, Class<?> type, List<String> names, Optional<?> expected) {
        var configuration = new Configuration(settings);

        Optional<?> result = configuration.get(type, names.get(0), alternativeNames(names));

        assertThat(result).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("has_cases")
    void has_returns_true_if_setting_matches_type_and_name(
            Map<String, Object> settings, Class<?> type, List<String> names, boolean expected) {
        var configuration = new Configuration(settings);

        boolean result = configuration.has(type, names.get(0), alternativeNames(names));

        assertThat(result).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("keySet_cases")
    void keySet_returns_all_setting_names(Map<String, Object> settings, Set<String> expected) {
        var configuration = new Configuration(settings);

        Set<String> result = configuration.keySet();

        assertThat(result).isEqualTo(expected);
    }

    private static Stream<Arguments> get_cases() {
        return Stream.of(
                argumentSet("returns matching element", Map.of("a", 1), Integer.class, List.of("a"), Optional.of(1)),
                argumentSet(
                        "returns element matching alternative name",
                        Map.of("a", 1),
                        Integer.class,
                        List.of("alpha", "α", "a"),
                        Optional.of(1)),
                argumentSet(
                        "does not return element if no names match",
                        Map.of("a", 1),
                        Integer.class,
                        List.of("alpha", "α", "β"),
                        Optional.empty()),
                argumentSet(
                        "does not return element if type does not match",
                        Map.of("a", 1),
                        String.class,
                        List.of("a"),
                        Optional.empty()),
                argumentSet(
                        "returns first matching element among alternatives",
                        Map.of("a", 1, "b", 2),
                        Integer.class,
                        List.of("missing", "b", "a"),
                        Optional.of(2)),
                argumentSet(
                        "does not return element if setting value is null",
                        settingsWithNullValue(),
                        Object.class,
                        List.of("a"),
                        Optional.empty()),
                argumentSet(
                        "does not return element for empty configuration",
                        null,
                        Object.class,
                        List.of("a"),
                        Optional.empty()));
    }

    private static Stream<Arguments> has_cases() {
        return Stream.of(
                argumentSet(
                        "returns true for setting matching primary name",
                        Map.of("a", 1),
                        Integer.class,
                        List.of("a"),
                        true),
                argumentSet(
                        "returns true for setting matching alternative name",
                        Map.of("a", 1),
                        Integer.class,
                        List.of("alpha", "α", "a"),
                        true),
                argumentSet(
                        "returns false if no names match",
                        Map.of("a", 1),
                        Integer.class,
                        List.of("alpha", "α", "β"),
                        false),
                argumentSet("returns false if type does not match", Map.of("a", 1), String.class, List.of("a"), false),
                argumentSet(
                        "returns true if primary name type does not match but alternative does",
                        Map.of("a", 1, "b", "one"),
                        String.class,
                        List.of("a", "b"),
                        true),
                argumentSet(
                        "returns false if setting value is null",
                        settingsWithNullValue(),
                        Object.class,
                        List.of("a"),
                        false),
                argumentSet("returns false for empty configuration", null, Object.class, List.of("a"), false));
    }

    private static Stream<Arguments> keySet_cases() {
        return Stream.of(
                argumentSet("returns all setting names", Map.of("a", 1, "b", "two"), Set.of("a", "b")),
                argumentSet("returns setting names with null values", settingsWithNullValue(), Set.of("a")),
                argumentSet("returns empty set for empty configuration", Map.of(), Set.of()),
                argumentSet("returns empty set for null configuration", null, Set.of()));
    }

    private static Map<String, Object> settingsWithNullValue() {
        Map<String, Object> settings = new HashMap<>();
        settings.put("a", null);
        return settings;
    }

    private static String[] alternativeNames(List<String> names) {
        return names.subList(1, names.size()).toArray(String[]::new);
    }
}

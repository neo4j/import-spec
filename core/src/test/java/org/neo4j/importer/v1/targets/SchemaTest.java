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
package org.neo4j.importer.v1.targets;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;

class SchemaTest {

    private static final Map<String, Object> NO_OPTIONS = null;

    @Nested
    class NodeConstraintTest {
        @Test
        void returns_no_options_for_key_constraint_when_not_defined() {
            var keConstraint = new NodeKeyConstraint("key", "Object", List.of("property1"), NO_OPTIONS);

            assertThat(keConstraint.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_unique_constraint_when_not_defined() {
            var uniqueConstraint = new NodeUniqueConstraint("key", "Object", List.of("property2"), NO_OPTIONS);

            assertThat(uniqueConstraint.getOptions()).isEmpty();
        }
    }

    @Nested
    class NodeIndexTest {
        @Test
        void returns_no_options_for_text_index_when_not_defined() {
            var nodeIndex = new NodeTextIndex("index", "Object", "property1", NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_full_text_index_when_not_defined() {
            var nodeIndex = new NodeFullTextIndex("index", List.of("Object"), List.of("property2"), NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_point_index_when_not_defined() {
            var nodeIndex = new NodePointIndex("index", "Object", "property3", NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_vector_index_when_not_defined() {
            var nodeIndex = new NodeVectorIndex("index", "Object", "property4", NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }
    }

    @Nested
    class RelationshipConstraintTest {
        @Test
        void returns_no_options_for_key_constraint_when_not_defined() {
            var keConstraint = new RelationshipKeyConstraint("key", List.of("property1"), NO_OPTIONS);

            assertThat(keConstraint.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_unique_constraint_when_not_defined() {
            var uniqueConstraint = new RelationshipUniqueConstraint("key", List.of("property2"), NO_OPTIONS);

            assertThat(uniqueConstraint.getOptions()).isEmpty();
        }
    }

    @Nested
    class RelationshipIndexTest {
        @Test
        void returns_no_options_for_text_index_when_not_defined() {
            var nodeIndex = new RelationshipTextIndex("index", "property1", NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_full_text_index_when_not_defined() {
            var nodeIndex = new RelationshipFullTextIndex("index", List.of("property2"), NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_point_index_when_not_defined() {
            var nodeIndex = new RelationshipPointIndex("index", "property3", NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }

        @Test
        void returns_no_options_for_vector_index_when_not_defined() {
            var nodeIndex = new RelationshipVectorIndex("index", "property4", NO_OPTIONS);

            assertThat(nodeIndex.getOptions()).isEmpty();
        }
    }
}

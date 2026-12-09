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
package org.neo4j.importer.v1.cypher;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Fail.fail;

import java.io.InputStreamReader;
import java.io.Reader;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.Nested;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestFactory;
import org.neo4j.importer.v1.ImportSpecification;
import org.neo4j.importer.v1.ImportSpecificationDeserializer;
import org.neo4j.importer.v1.pipeline.ImportPipeline;
import org.neo4j.importer.v1.pipeline.NodeTargetStep;
import org.neo4j.importer.v1.pipeline.RelationshipTargetStep;

class CypherStatementsTest {

    @Nested
    class GraphTypeStatementTest {
        @Test
        void generates_statement_for_node_with_properties() throws Exception {
            var spec = read("/specs/graph-type/one-node.yaml", ImportSpecificationDeserializer::deserialize);

            var result = CypherStatements.generateGraphType(spec);

            assertThat(result)
                    .isEqualTo("ALTER CURRENT GRAPH TYPE SET {\n"
                            + "\t(n1:Movie => :VisualArt&WorkOfArt {identifier :: ANY NOT NULL IS KEY, title :: STRING IS UNIQUE, embeddings :: VECTOR<FLOAT>(42)})\n"
                            + "}");
        }

        @Test
        void generates_statement_for_node_with_composite_constraints() throws Exception {
            var spec = read("/specs/graph-type/one-node-composite.yaml", ImportSpecificationDeserializer::deserialize);

            var result = CypherStatements.generateGraphType(spec);

            assertThat(result)
                    .isEqualTo("ALTER CURRENT GRAPH TYPE SET {\n"
                            + "\t(n1:Movie => {identifier1 :: STRING, identifier2 :: STRING, title :: STRING, release_year :: INTEGER})\n"
                            + "\t\tREQUIRE (n1.identifier1, n1.identifier2) IS KEY\n"
                            + "\t\tREQUIRE (n1.title, n1.release_year) IS UNIQUE\n"
                            + "}");
        }

        @Test
        void generates_statement_for_spec_with_relationship() throws Exception {
            var spec = read("/specs/graph-type/one-rel.yaml", ImportSpecificationDeserializer::deserialize);

            var result = CypherStatements.generateGraphType(spec);

            assertThat(result)
                    .isEqualTo("ALTER CURRENT GRAPH TYPE SET {\n"
                            + "\t(n1:Movie => {identifier :: ANY NOT NULL IS KEY}),\n"
                            + "\t(n2:Actor => {identifier :: ANY NOT NULL IS KEY}),\n"
                            + "\t(:Actor)-[r1:ACTED_IN => {}]->(:Movie)\n"
                            + "}");
        }

        @Test
        void generates_statement_for_spec_with_relationship_with_properties() throws Exception {
            var spec = read("/specs/graph-type/one-rel-props.yaml", ImportSpecificationDeserializer::deserialize);

            var result = CypherStatements.generateGraphType(spec);

            assertThat(result)
                    .isEqualTo("ALTER CURRENT GRAPH TYPE SET {\n"
                            + "\t(n1:Movie => {identifier :: ANY NOT NULL IS KEY}),\n"
                            + "\t(n2:Actor => {identifier :: ANY NOT NULL IS KEY}),\n"
                            + "\t(:Actor)-[r1:ACTED_IN => {role :: STRING NOT NULL, income :: ANY NOT NULL}]->(:Movie)\n"
                            + "}");
        }

        @Test
        void generates_statement_for_spec_with_relationship_with_composite_constraints() throws Exception {
            var spec = read("/specs/graph-type/one-rel-composite.yaml", ImportSpecificationDeserializer::deserialize);

            var result = CypherStatements.generateGraphType(spec);

            assertThat(result)
                    .isEqualTo("ALTER CURRENT GRAPH TYPE SET {\n"
                            + "\t(n1:Movie => {identifier :: ANY NOT NULL IS KEY}),\n"
                            + "\t(n2:Actor => {identifier :: ANY NOT NULL IS KEY}),\n"
                            + "\t(:Actor)-[r1:ACTED_IN => {role :: STRING, role_salary :: INTEGER}]->(:Movie)\n"
                            + "\t\tREQUIRE (r1.role, r1.role_salary) IS UNIQUE\n"
                            + "}");
        }

        @Test
        void rejects_spec_without_enabled_feature() throws Exception {
            var spec = read("/specs/graph-type/invalid.yaml", ImportSpecificationDeserializer::deserialize);

            assertThatThrownBy(() -> CypherStatements.generateGraphType(spec))
                    .isInstanceOf(CypherGenerationPreconditionException.class)
                    .hasMessage("Please set 'enable_graph_type' to true in the 'config' section");
        }
    }

    @Nested
    class ConstraintStatementTest {
        private static final String BASE_PATH = "/specs/constraints/";

        private final Stream<ConstraintTestCase> cases = Stream.of(
                constraintTestCase(
                        "simple cases",
                        "books.yaml",
                        "CREATE CONSTRAINT `book-id-type` IF NOT EXISTS FOR (n:`Book`) REQUIRE n.`id` IS :: INTEGER",
                        "CREATE CONSTRAINT `book-isbn-type` IF NOT EXISTS FOR (n:`Book`) REQUIRE n.`isbn` IS :: STRING",
                        "CREATE CONSTRAINT `book-title-type` IF NOT EXISTS FOR (n:`Book`) REQUIRE n.`title` IS :: STRING",
                        "CREATE CONSTRAINT `book-summary-type` IF NOT EXISTS FOR (n:`Book`) REQUIRE n.`summary` IS :: VECTOR<FLOAT32>(768)",
                        "CREATE CONSTRAINT `book-id-and-isbn-key` IF NOT EXISTS FOR (n:`Book`) REQUIRE (n.`id`, n.`isbn`) IS NODE KEY",
                        "CREATE CONSTRAINT `book-title-must-exist` IF NOT EXISTS FOR (n:`Book`) REQUIRE n.`title` IS NOT NULL",
                        "CREATE CONSTRAINT `book-isbn-unique` IF NOT EXISTS FOR (n:`Book`) REQUIRE (n.`isbn`) IS UNIQUE",
                        "CREATE CONSTRAINT `author-id-type` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`id` IS :: INTEGER",
                        "CREATE CONSTRAINT `author-registration-type` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`registrationNumber` IS :: INTEGER",
                        "CREATE CONSTRAINT `author-full-name-type` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`fullName` IS :: STRING",
                        "CREATE CONSTRAINT `author-initials-type` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`initials` IS :: STRING",
                        "CREATE CONSTRAINT `author-first-published-type` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`firstPublished` IS :: DATE",
                        "CREATE CONSTRAINT `author-id-and-registration-key` IF NOT EXISTS FOR (n:`Author`) REQUIRE (n.`id`, n.`registrationNumber`) IS NODE KEY",
                        "CREATE CONSTRAINT `author-full-name-must-exist` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`fullName` IS NOT NULL",
                        "CREATE CONSTRAINT `author-initials-must-exist` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`initials` IS NOT NULL",
                        "CREATE CONSTRAINT `author-first-published-must-exist` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`firstPublished` IS NOT NULL",
                        "CREATE CONSTRAINT `author-registration-and-name-unique` IF NOT EXISTS FOR (n:`Author`) REQUIRE (n.`registrationNumber`, n.`fullName`) IS UNIQUE",
                        "CREATE CONSTRAINT `chunk-uuid-type` IF NOT EXISTS FOR (n:`Chunk`) REQUIRE n.`uuid` IS :: STRING",
                        "CREATE CONSTRAINT `chunk-content-type` IF NOT EXISTS FOR (n:`Chunk`) REQUIRE n.`content` IS :: VECTOR<FLOAT>(768)",
                        "CREATE CONSTRAINT `chunk-uuid-key` IF NOT EXISTS FOR (n:`Chunk`) REQUIRE (n.`uuid`) IS NODE KEY",
                        "CREATE CONSTRAINT `chunk-content-must-exist` IF NOT EXISTS FOR (n:`Chunk`) REQUIRE n.`content` IS NOT NULL",
                        "CREATE CONSTRAINT `published-issue-id-type` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`id` IS :: INTEGER",
                        "CREATE CONSTRAINT `published-publisher-type` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`publisher` IS :: STRING",
                        "CREATE CONSTRAINT `published-catalog-type` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`catalogId` IS :: STRING",
                        "CREATE CONSTRAINT `published-first-issued-type` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`firstIssued` IS :: DATE",
                        "CREATE CONSTRAINT `published-history-type` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`history` IS :: LIST<DATE NOT NULL>",
                        "CREATE CONSTRAINT `published-id-and-publisher-key` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE (r.`id`, r.`publisher`) IS RELATIONSHIP KEY",
                        "CREATE CONSTRAINT `published-catalog-id-must-exist` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`catalogId` IS NOT NULL",
                        "CREATE CONSTRAINT `published-first-issued-must-exist` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`firstIssued` IS NOT NULL",
                        "CREATE CONSTRAINT `published-publisher-and-catalog-id-unique` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE (r.`publisher`, r.`catalogId`) IS UNIQUE",
                        "CREATE CONSTRAINT `has-content-enumeration-type` IF NOT EXISTS FOR ()-[r:`HAS_CHUNK`]-() REQUIRE r.`enumeration` IS :: INTEGER",
                        "CREATE CONSTRAINT `has-content-example-type` IF NOT EXISTS FOR ()-[r:`HAS_CHUNK`]-() REQUIRE r.`example` IS :: VECTOR<INTEGER16>(8)",
                        "CREATE CONSTRAINT `has-content-enumeration-key` IF NOT EXISTS FOR ()-[r:`HAS_CHUNK`]-() REQUIRE (r.`enumeration`) IS RELATIONSHIP KEY",
                        "CREATE CONSTRAINT `has-content-example-unique` IF NOT EXISTS FOR ()-[r:`HAS_CHUNK`]-() REQUIRE (r.`example`) IS UNIQUE"),
                constraintTestCase(
                        "cases with options",
                        "books-options.yaml",
                        "CREATE CONSTRAINT `book-id-and-isbn-key` IF NOT EXISTS FOR (n:`Book`) REQUIRE (n.`id`, n.`isbn`) IS NODE KEY OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `book-title-must-exist` IF NOT EXISTS FOR (n:`Book`) REQUIRE n.`title` IS NOT NULL",
                        "CREATE CONSTRAINT `book-isbn-unique` IF NOT EXISTS FOR (n:`Book`) REQUIRE (n.`isbn`) IS UNIQUE OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `author-id-and-registration-key` IF NOT EXISTS FOR (n:`Author`) REQUIRE (n.`id`, n.`registrationNumber`) IS NODE KEY OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `author-full-name-must-exist` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`fullName` IS NOT NULL",
                        "CREATE CONSTRAINT `author-initials-must-exist` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`initials` IS NOT NULL",
                        "CREATE CONSTRAINT `author-first-published-must-exist` IF NOT EXISTS FOR (n:`Author`) REQUIRE n.`firstPublished` IS NOT NULL",
                        "CREATE CONSTRAINT `author-registration-and-name-unique` IF NOT EXISTS FOR (n:`Author`) REQUIRE (n.`registrationNumber`, n.`fullName`) IS UNIQUE OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `chunk-uuid-key` IF NOT EXISTS FOR (n:`Chunk`) REQUIRE (n.`uuid`) IS NODE KEY OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `chunk-content-must-exist` IF NOT EXISTS FOR (n:`Chunk`) REQUIRE n.`content` IS NOT NULL",
                        "CREATE CONSTRAINT `published-id-and-publisher-key` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE (r.`id`, r.`publisher`) IS RELATIONSHIP KEY OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `published-catalog-id-must-exist` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`catalogId` IS NOT NULL",
                        "CREATE CONSTRAINT `published-first-issued-must-exist` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE r.`firstIssued` IS NOT NULL",
                        "CREATE CONSTRAINT `published-publisher-and-catalog-id-unique` IF NOT EXISTS FOR ()-[r:`PUBLISHED`]-() REQUIRE (r.`publisher`, r.`catalogId`) IS UNIQUE OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `has-content-enumeration-key` IF NOT EXISTS FOR ()-[r:`HAS_CHUNK`]-() REQUIRE (r.`enumeration`) IS RELATIONSHIP KEY OPTIONS {indexProvider: 'range-1.0'}",
                        "CREATE CONSTRAINT `has-content-example-unique` IF NOT EXISTS FOR ()-[r:`HAS_CHUNK`]-() REQUIRE (r.`example`) IS UNIQUE OPTIONS {indexProvider: 'range-1.0'}"));

        @TestFactory
        Stream<DynamicTest> generates_constraint_statements_when() {
            return cases.map(testCase -> DynamicTest.dynamicTest(testCase.name, () -> {
                var spec = read(BASE_PATH + testCase.inputFile, ImportSpecificationDeserializer::deserialize);
                var result = CypherStatements.generateConstraints(spec);
                assertThat(result).containsExactlyInAnyOrderElementsOf(testCase.expected);
            }));
        }

        private ConstraintTestCase constraintTestCase(String name, String inputFile, String... expected) {
            return new ConstraintTestCase(name, inputFile, List.of(expected));
        }

        private final class ConstraintTestCase {
            private final String name;
            private final String inputFile;
            private final List<String> expected;

            private ConstraintTestCase(String name, String inputFile, List<String> expected) {
                this.name = name;
                this.inputFile = inputFile;
                this.expected = expected;
            }
        }
    }

    @Nested
    class IndexStatementTest {
        private static final String BASE_PATH = "/specs/indexes/";

        private final Stream<IndexTestCase> cases = Stream.of(
                indexTestCase(
                        "range index",
                        "range.yaml",
                        "CREATE RANGE INDEX `node-1` IF NOT EXISTS FOR (n:`Object`) ON (n.`name`)",
                        "CREATE RANGE INDEX `node-2` IF NOT EXISTS FOR (n:`Object`) ON (n.`active`, n.`number`)",
                        "CREATE RANGE INDEX `rel-1` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON (r.`name`)",
                        "CREATE RANGE INDEX `rel-2` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON (r.`active`, r.`number`)"),
                indexTestCase(
                        "text index (with and without options)",
                        "text.yaml",
                        "CREATE TEXT INDEX `node-none` IF NOT EXISTS FOR (n:`Object`) ON n.`id`",
                        "CREATE TEXT INDEX `node-opts` IF NOT EXISTS FOR (n:`Object`) ON n.`name` OPTIONS {indexProvider: 'text-1.0'}",
                        "CREATE TEXT INDEX `rel-none` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON r.`name`",
                        "CREATE TEXT INDEX `rel-opts` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON r.`description` OPTIONS {indexProvider: 'text-1.0'}"),
                indexTestCase(
                        "point index (with and without options)",
                        "point.yaml",
                        "CREATE POINT INDEX `node-none` IF NOT EXISTS FOR (n:`Object`) ON n.`none`",
                        "CREATE POINT INDEX `node-opts` IF NOT EXISTS FOR (n:`Object`) ON n.`opts` OPTIONS {indexConfig: {`spatial.cartesian.min`: [-100.0, -100.0], `spatial.cartesian.max`: [100.0, 100.0]}}",
                        "CREATE POINT INDEX `rel-none` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON r.`none`",
                        "CREATE POINT INDEX `rel-opts` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON r.`opts` OPTIONS {indexConfig: {`spatial.cartesian.min`: [-100.0, -100.0], `spatial.cartesian.max`: [100.0, 100.0]}}"),
                indexTestCase(
                        "fulltext index",
                        "fulltext.yaml",
                        "CREATE FULLTEXT INDEX `node-1-1` IF NOT EXISTS FOR (n:`Flying Object`) ON EACH [n.`summary`]",
                        "CREATE FULLTEXT INDEX `node-2-1` IF NOT EXISTS FOR (n:`Unknown`|`Flying Object`) ON EACH [n.`summary`]",
                        "CREATE FULLTEXT INDEX `node-1-2` IF NOT EXISTS FOR (n:`Flying Object`) ON EACH [n.`summary`, n.`text`]",
                        "CREATE FULLTEXT INDEX `node-2-2` IF NOT EXISTS FOR (n:`Unknown`|`Flying Object`) ON EACH [n.`summary`, n.`text`]",
                        "CREATE FULLTEXT INDEX `rel-1` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON EACH [r.`summary`]",
                        "CREATE FULLTEXT INDEX `rel-2` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON EACH [r.`summary`, r.`text`]"),
                indexTestCase(
                        "fulltext index with options",
                        "fulltext-options.yaml",
                        "CREATE FULLTEXT INDEX `node-1-1-opts` IF NOT EXISTS FOR (n:`Flying Object`) ON EACH [n.`summary`] OPTIONS {indexConfig: {`fulltext.analyzer`: 'english', `fulltext.eventually_consistent`: true}}",
                        "CREATE FULLTEXT INDEX `node-2-1-opts` IF NOT EXISTS FOR (n:`Unknown`|`Flying Object`) ON EACH [n.`summary`] OPTIONS {indexConfig: {`fulltext.analyzer`: 'english', `fulltext.eventually_consistent`: true}}",
                        "CREATE FULLTEXT INDEX `node-1-2-opts` IF NOT EXISTS FOR (n:`Flying Object`) ON EACH [n.`summary`, n.`text`] OPTIONS {indexConfig: {`fulltext.analyzer`: 'english', `fulltext.eventually_consistent`: true}}",
                        "CREATE FULLTEXT INDEX `node-2-2-opts` IF NOT EXISTS FOR (n:`Unknown`|`Flying Object`) ON EACH [n.`summary`, n.`text`] OPTIONS {indexConfig: {`fulltext.analyzer`: 'english', `fulltext.eventually_consistent`: true}}",
                        "CREATE FULLTEXT INDEX `rel-1-opts` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON EACH [r.`summary`] OPTIONS {indexConfig: {`fulltext.analyzer`: 'english', `fulltext.eventually_consistent`: true}}",
                        "CREATE FULLTEXT INDEX `rel-2-opts` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON EACH [r.`summary`, r.`text`] OPTIONS {indexConfig: {`fulltext.analyzer`: 'english', `fulltext.eventually_consistent`: true}}"),
                indexTestCase(
                        "vector index with options",
                        "vector.yaml",
                        "CREATE VECTOR INDEX `node` IF NOT EXISTS FOR (n:`Object`) ON n.`embedding` OPTIONS {indexConfig: {`vector.dimensions`: 1536, `vector.similarity_function`: 'euclidean'}}",
                        "CREATE VECTOR INDEX `rel` IF NOT EXISTS FOR ()-[r:`RELATES_TO`]-() ON r.`embedding` OPTIONS {indexConfig: {`vector.dimensions`: 1536, `vector.similarity_function`: 'euclidean'}}"));

        @TestFactory
        Stream<DynamicTest> generates_index_statements_when() {
            return cases.map(testCase -> DynamicTest.dynamicTest(testCase.name, () -> {
                var spec = read(BASE_PATH + testCase.inputFile, ImportSpecificationDeserializer::deserialize);
                var result = CypherStatements.generateIndexes(spec);
                assertThat(result).containsExactlyInAnyOrderElementsOf(testCase.expected);
            }));
        }

        private IndexTestCase indexTestCase(String name, String inputFile, String... expected) {
            return new IndexTestCase(name, inputFile, List.of(expected));
        }

        private final class IndexTestCase {
            private final String name;
            private final String inputFile;
            private final List<String> expected;

            private IndexTestCase(String name, String inputFile, List<String> expected) {
                this.name = name;
                this.inputFile = inputFile;
                this.expected = expected;
            }
        }
    }

    @Nested
    class SingleEntitySchemaTest {
        private static final String TEST_FILE = "/specs/schema/full.yaml";
        private final ImportSpecification SPEC = read(TEST_FILE, ImportSpecificationDeserializer::deserialize);

        SingleEntitySchemaTest() throws Exception {}

        @Test
        void should_generate_for_selected_node_only() {
            var selected = SPEC.getTargets().getNodes().stream()
                    .filter(node -> node.getLabels().contains("Selected"))
                    .findFirst()
                    .orElseGet(() -> fail("No selected node found"));

            var result = CypherStatements.generateNodeSchema(selected);

            assertThat(result).noneMatch(statement -> statement.contains("Nope"));
            assertThat(result).allMatch(statement -> statement.contains("Selected"));
        }

        @Test
        void should_generate_for_selected_relationship_only() {
            var selected = SPEC.getTargets().getRelationships().stream()
                    .filter(rel -> rel.getType().contains("IS_SELECTED"))
                    .findFirst()
                    .orElseGet(() -> fail("No selected relationship found"));

            var result = CypherStatements.generateRelationshipSchema(selected);

            assertThat(result).noneMatch(statement -> statement.contains("IS_NOPE"));
            assertThat(result).allMatch(statement -> statement.contains("IS_SELECTED"));
        }

        @Test
        void should_generate_for_selected_steps() {
            var plan = ImportPipeline.of(SPEC).executionPlan();

            for (var group : plan.getGroups()) {
                for (var stage : group.getStages()) {
                    for (var step : stage.getSteps()) {
                        if (step instanceof NodeTargetStep) {
                            NodeTargetStep casted = (NodeTargetStep) step;

                            if (casted.labels().contains("Nope")) continue;

                            var schemaStatements = CypherStatements.generateNodeSchema(casted);
                            var composedStatements = CypherStatements.generateNodeConstraints(casted);
                            composedStatements.addAll(CypherStatements.generateNodeIndexes(casted));

                            assertThat(schemaStatements).noneMatch(statement -> statement.contains("Nope"));
                            assertThat(schemaStatements).allMatch(statement -> statement.contains("Selected"));
                            assertThat(schemaStatements).containsExactlyInAnyOrderElementsOf(composedStatements);
                        } else if (step instanceof RelationshipTargetStep) {
                            RelationshipTargetStep casted = (RelationshipTargetStep) step;

                            if (casted.type().equals("IS_NOPE")) continue;

                            var schemaStatements = CypherStatements.generateRelationshipSchema(casted);
                            var composedStatements = CypherStatements.generateRelationshipConstraints(casted);
                            composedStatements.addAll(CypherStatements.generateRelationshipIndexes(casted));

                            assertThat(schemaStatements).noneMatch(statement -> statement.contains("IS_NOPE"));
                            assertThat(schemaStatements).allMatch(statement -> statement.contains("IS_SELECTED"));
                            assertThat(schemaStatements).containsExactlyInAnyOrderElementsOf(composedStatements);
                        }
                    }
                }
            }
        }
    }

    private <T> T read(String classpathResource, ThrowingFunction<Reader, T> fn) throws Exception {
        var stream = this.getClass().getResourceAsStream(classpathResource);
        assertThat(stream).isNotNull();
        try (var reader = new InputStreamReader(stream)) {
            return fn.apply(reader);
        }
    }

    public interface ThrowingFunction<I, O> {
        O apply(I t) throws Exception;
    }
}

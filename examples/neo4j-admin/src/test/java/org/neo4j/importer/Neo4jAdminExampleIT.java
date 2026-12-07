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
package org.neo4j.importer;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URL;
import java.nio.file.Files;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.neo4j.cypherdsl.core.Cypher;
import org.neo4j.driver.AuthTokens;
import org.neo4j.driver.Driver;
import org.neo4j.driver.GraphDatabase;
import org.neo4j.driver.QueryConfig;
import org.neo4j.driver.SessionConfig;
import org.neo4j.importer.v1.ImportSpecification;
import org.neo4j.importer.v1.ImportSpecificationDeserializer;
import org.neo4j.importer.v1.actions.Action;
import org.neo4j.importer.v1.actions.ActionStage;
import org.neo4j.importer.v1.actions.plugin.CypherAction;
import org.neo4j.importer.v1.cypher.CypherStatements;
import org.neo4j.importer.v1.sources.Source;
import org.neo4j.importer.v1.sources.SourceProvider;
import org.neo4j.importer.v1.targets.NodeSchema;
import org.neo4j.importer.v1.targets.NodeTarget;
import org.neo4j.importer.v1.targets.PropertyMapping;
import org.neo4j.importer.v1.targets.RelationshipSchema;
import org.neo4j.importer.v1.targets.RelationshipTarget;
import org.neo4j.importer.v1.targets.Target;
import org.neo4j.importer.v1.targets.Targets;
import org.testcontainers.containers.BindMode;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.neo4j.Neo4jContainer;
import org.testcontainers.utility.DockerImageName;
import org.testcontainers.utility.MountableFile;

@SuppressWarnings({"SameParameterValue"})
@Testcontainers
public class Neo4jAdminExampleIT {

    private static final String SHARED_FOLDER = "/admin-import/";

    @Container
    private static final Neo4jContainer NEO4J = new Neo4jContainer(DockerImageName.parse("neo4j:2025.09-enterprise"))
            .withEnv("NEO4J_ACCEPT_LICENSE_AGREEMENT", "yes")
            .withNeo4jConfig("dbms.integrations.cloud_storage.gs.project_id", "connectors-public")
            .withNeo4jConfig("server.config.strict_validation.enabled", "false")
            .withNeo4jConfig("internal.dbms.cloud.storage.gs.host", "https://storage.googleapis.com")
            .withAdminPassword("letmein!")
            .withCreateContainerCmdModifier(cmd -> cmd.withUser("neo4j"))
            .withFileSystemBind(
                    MountableFile.forClasspathResource(SHARED_FOLDER).getFilesystemPath(),
                    "/import",
                    BindMode.READ_ONLY)
            .withLogConsumer(frame -> System.out.print(frame.getUtf8String()));

    private static final String TARGET_DATABASE = "dvdrental";

    private Driver driver;

    @BeforeEach
    void prepare() {
        driver = GraphDatabase.driver(
                String.format("bolt://%s:%d".formatted(NEO4J.getHost(), NEO4J.getMappedPort(7687))),
                AuthTokens.basic("neo4j", "letmein!"));
        driver.verifyConnectivity();
    }

    @AfterEach
    void cleanUp() {
        driver.close();
    }

    @Test
    void runs_an_offline_import_of_dvd_rental_data_set() throws Exception {
        try (InputStream stream = this.getClass().getResourceAsStream("/specs/dvd_rental.yaml")) {
            assertThat(stream).isNotNull();

            try (var reader = new InputStreamReader(stream)) {
                var specification = ImportSpecificationDeserializer.deserialize(reader);
                var sharedFolder = pathFor(SHARED_FOLDER);
                var neo4jAdmin = new Neo4jAdmin(sharedFolder, driver, TARGET_DATABASE);
                neo4jAdmin.createFiles(specification);
                neo4jAdmin.executeImport(specification, NEO4J);
            }
        }

        assertSchema(driver);
        assertNodeCount(driver, "Actor", 200L);
        assertNodeCount(driver, "Category", 16L);
        assertNodeCount(driver, "Customer", 599L);
        assertNodeCount(driver, "Movie", 1000L);
        assertNodeCount(driver, "Inventory", 0L);
        assertRelationshipCount(driver, "Actor", "ACTED_IN", "Movie", 5462L);
        assertRelationshipCount(driver, "Movie", "IN_CATEGORY", "Category", 1000L);
        assertRelationshipCount(driver, "Customer", "HAS_RENTED", "Movie", 16044L);
    }

    private static void assertNodeCount(Driver driver, String label, long expectedCount) {
        var node = Cypher.node(label).named("n");
        var query = Cypher.match(node)
                .returning(Cypher.count(node.getRequiredSymbolicName()).as("count"))
                .build();
        var records = driver.executableQuery(query.getCypher())
                .withConfig(QueryConfig.builder().withDatabase(TARGET_DATABASE).build())
                .execute()
                .records();
        assertThat(records).hasSize(1);
        assertThat(records.getFirst().get("count").asLong()).isEqualTo(expectedCount);
    }

    private static void assertRelationshipCount(
            Driver driver, String startLabel, String type, String endLabel, long expectedCount) {
        var startNode = Cypher.node(startLabel);
        var endNode = Cypher.node(endLabel);
        var relationship = startNode.relationshipTo(endNode, type).named("r");
        var query = Cypher.match(relationship)
                .returning(Cypher.count(relationship.getRequiredSymbolicName()).as("count"))
                .build();
        var records = driver.executableQuery(query.getCypher())
                .withConfig(QueryConfig.builder().withDatabase(TARGET_DATABASE).build())
                .execute()
                .records();
        assertThat(records).hasSize(1);
        assertThat(records.getFirst().get("count").asLong()).isEqualTo(expectedCount);
    }

    private static void assertSchema(Driver driver) {
        assertNodeConstraint(driver, "NODE_KEY", "Actor", "id");
        assertNodeTypeConstraint(driver, "Actor", "first_name", "STRING");
        assertNodeTypeConstraint(driver, "Actor", "id", "INTEGER");
        assertNodeTypeConstraint(driver, "Actor", "last_name", "STRING");
        assertNodeConstraint(driver, "NODE_KEY", "Category", "id");
        assertNodeTypeConstraint(driver, "Category", "id", "INTEGER");
        assertNodeTypeConstraint(driver, "Category", "name", "STRING");
        assertNodeConstraint(driver, "UNIQUENESS", "Category", "name");
        assertNodeConstraint(driver, "NODE_KEY", "Customer", "id");
        assertNodeTypeConstraint(driver, "Customer", "creation_date", "DATE");
        assertNodeTypeConstraint(driver, "Customer", "email", "STRING");
        assertNodeTypeConstraint(driver, "Customer", "first_name", "STRING");
        assertNodeTypeConstraint(driver, "Customer", "id", "INTEGER");
        assertNodeTypeConstraint(driver, "Customer", "last_name", "STRING");
        assertNodeConstraint(driver, "UNIQUENESS", "Customer", "email");
        assertNodeConstraint(driver, "NODE_KEY", "Inventory", "id");
        assertNodeTypeConstraint(driver, "Inventory", "id", "INTEGER");
        assertNodeTypeConstraint(driver, "Inventory", "movie_id", "INTEGER");
        assertNodeConstraint(driver, "NODE_KEY", "Movie", "id");
        assertNodeTypeConstraint(driver, "Movie", "description", "STRING");
        assertNodeTypeConstraint(driver, "Movie", "id", "INTEGER");
        assertNodeTypeConstraint(driver, "Movie", "title", "STRING");
        assertRelationshipConstraint(driver, "RELATIONSHIP_KEY", "HAS_RENTED", "id");
        assertRelationshipTypeConstraint(driver, "HAS_RENTED", "id", "INTEGER");
    }

    private static void assertNodeConstraint(Driver driver, String constraintType, String label, String property) {
        var records = driver.executableQuery("""
                                SHOW CONSTRAINTS YIELD type, entityType, labelsOrTypes, properties \
                                WHERE type = $constraintType AND entityType = 'NODE' AND labelsOrTypes = [$label] AND properties = [$property] \
                                RETURN count(*) = 1 AS result""")
                .withConfig(QueryConfig.builder().withDatabase(TARGET_DATABASE).build())
                .withParameters(Map.of("constraintType", constraintType, "label", label, "property", property))
                .execute()
                .records();
        assertThat(records).hasSize(1);
        assertThat(records.getFirst().get("result").asBoolean()).isTrue();
    }

    private static void assertNodeTypeConstraint(Driver driver, String label, String property, String propertyType) {
        var records = driver.executableQuery("""
                                SHOW CONSTRAINTS YIELD type, entityType, labelsOrTypes, properties, propertyType \
                                WHERE type = 'NODE_PROPERTY_TYPE' AND entityType = 'NODE' AND labelsOrTypes = [$label] AND properties = [$property] AND propertyType = $propertyType \
                                RETURN count(*) = 1 AS result""")
                .withConfig(QueryConfig.builder().withDatabase(TARGET_DATABASE).build())
                .withParameters(Map.of("label", label, "property", property, "propertyType", propertyType))
                .execute()
                .records();
        assertThat(records).hasSize(1);
        assertThat(records.getFirst().get("result").asBoolean()).isTrue();
    }

    private static void assertRelationshipConstraint(
            Driver driver, String constraintType, String relType, String property) {
        var records = driver.executableQuery("""
                                SHOW CONSTRAINTS YIELD type, entityType, labelsOrTypes, properties \
                                WHERE type = $constraintType AND entityType = 'RELATIONSHIP' AND labelsOrTypes = [$type] AND properties = [$property] \
                                RETURN count(*) = 1 AS result""")
                .withConfig(QueryConfig.builder().withDatabase(TARGET_DATABASE).build())
                .withParameters(Map.of("constraintType", constraintType, "type", relType, "property", property))
                .execute()
                .records();
        assertThat(records).hasSize(1);
        assertThat(records.getFirst().get("result").asBoolean()).isTrue();
    }

    private static void assertRelationshipTypeConstraint(
            Driver driver, String relType, String property, String propertyType) {
        var records = driver.executableQuery("""
                                SHOW CONSTRAINTS YIELD type, entityType, labelsOrTypes, properties, propertyType \
                                WHERE type = 'RELATIONSHIP_PROPERTY_TYPE' AND entityType = 'RELATIONSHIP' AND labelsOrTypes = [$type] AND properties = [$property] AND propertyType = $propertyType \
                                RETURN count(*) = 1 AS result""")
                .withConfig(QueryConfig.builder().withDatabase(TARGET_DATABASE).build())
                .withParameters(Map.of("type", relType, "property", property, "propertyType", propertyType))
                .execute()
                .records();
        assertThat(records).hasSize(1);
        assertThat(records.getFirst().get("result").asBoolean()).isTrue();
    }

    public static class ParquetSourceProvider implements SourceProvider<ParquetSource> {

        @Override
        public String supportedType() {
            return "parquet";
        }

        @Override
        public ParquetSource apply(ObjectNode objectNode) {
            return new ParquetSource(
                    objectNode.get("name").textValue(), objectNode.get("uri").textValue());
        }
    }

    public record ParquetSource(String name, String uri) implements Source {

        @Override
        public String getType() {
            return "parquet";
        }

        @Override
        public String getName() {
            return name;
        }
    }

    @SuppressWarnings("SqlNoDataSourceInspection")
    static class Neo4jAdmin {

        private final File sharedFolder;

        private final Driver driver;

        private final String targetDatabase;

        public Neo4jAdmin(File sharedFolder, Driver driver, String targetDatabase) {
            this.sharedFolder = sharedFolder;
            this.driver = driver;
            this.targetDatabase = targetDatabase;
        }

        public void executeImport(ImportSpecification specification, GenericContainer<?> neo4j) throws Exception {
            // run neo4j-admin database import
            var command = importCommand(specification, targetDatabase);
            var execution = neo4j.execInContainer(command);
            assertThat(execution.getExitCode())
                    .overridingErrorMessage(execution.getStderr())
                    .isZero();
            driver.executableQuery("CREATE DATABASE $name WAIT")
                    .withParameters(Map.of("name", targetDatabase))
                    .withConfig(QueryConfig.builder().withDatabase("system").build())
                    .execute();

            // run post actions
            for (Action action : specification.getActions()) {
                // we only support CYPHER actions that can only run at stage END
                assertThat(action.getType()).isEqualTo("cypher");
                assertThat(action.getStage()).isEqualTo(ActionStage.END);

                try (var session = driver.session(SessionConfig.forDatabase(targetDatabase))) {
                    session.run(((CypherAction) action).getQuery()).consume();
                }
            }
        }

        public void createFiles(ImportSpecification specification) throws Exception {
            createHeaderFiles(specification);
            createSchemaFile(specification);
        }

        private void createHeaderFiles(ImportSpecification specification) throws Exception {
            Map<String, Source> indexedSources =
                    specification.getSources().stream().collect(Collectors.toMap(Source::getName, Function.identity()));
            Map<String, NodeTarget> indexedNodes = specification.getTargets().getNodes().stream()
                    .collect(Collectors.toMap(Target::getName, Function.identity()));
            for (Target target : specification.getTargets().getAllActive()) {
                switch (target) {
                    case NodeTarget nodeTarget -> createHeaderFile(indexedSources, nodeTarget);
                    case RelationshipTarget relationshipTarget ->
                        createHeaderFile(indexedSources, indexedNodes, relationshipTarget);
                    default -> throw new RuntimeException("unsupported target type: %s".formatted(target.getClass()));
                }
            }
        }

        private void createSchemaFile(ImportSpecification specification) throws IOException {
            var schemaStatements = Stream.concat(
                            CypherStatements.generateConstraints(specification).stream(),
                            CypherStatements.generateIndexes(specification).stream())
                    .toList();
            if (schemaStatements.isEmpty()) {
                return;
            }
            var schemaFile = new File(sharedFolder, schemaFileName());
            var content = String.join(";\n", schemaStatements) + ";";
            Files.writeString(schemaFile.toPath(), content);
        }

        private void createHeaderFile(Map<String, Source> sources, NodeTarget nodeTarget) throws Exception {
            // this assertion would be implemented as a custom validation rule
            assertThat(nodeTarget.getSchema().getKeyConstraints())
                    .overridingErrorMessage("At most one group ID can be defined")
                    .hasSizeLessThanOrEqualTo(1);
            var source = sources.get(nodeTarget.getSource());
            assertThat(source).isInstanceOf(ParquetSource.class);
            File parquetFile = new File(sharedFolder, headerFileName(nodeTarget));
            List<String> fields = readFieldNames(source);
            Map<String, String> fieldMappings = computeFieldMappings(fields, nodeTarget);

            generateHeaderFile(parquetFile, fieldMappings);
        }

        private void createHeaderFile(
                Map<String, Source> sources, Map<String, NodeTarget> nodes, RelationshipTarget relationshipTarget)
                throws Exception {
            File parquetFile = new File(sharedFolder, headerFileName(relationshipTarget));

            var source = sources.get(relationshipTarget.getSource());
            assertThat(source).isInstanceOf(ParquetSource.class);

            var startNodeTarget =
                    nodes.get(relationshipTarget.getStartNodeReference().getName());
            var endNodeTarget =
                    nodes.get(relationshipTarget.getEndNodeReference().getName());
            List<String> fields = readFieldNames(source);
            Map<String, String> fieldMappings =
                    computeFieldMappings(fields, relationshipTarget, startNodeTarget, endNodeTarget);

            generateHeaderFile(parquetFile, fieldMappings);
        }

        private void generateHeaderFile(File targetFile, Map<String, String> fieldMappings) throws IOException {
            var originalFields = fieldMappings.keySet().stream().sorted().toList();
            var mappedNames = originalFields.stream().map(fieldMappings::get).toList();
            Files.writeString(
                    targetFile.toPath(),
                    "%s%n%s".formatted(String.join(",", mappedNames), String.join(",", originalFields)));
        }

        private static String[] importCommand(ImportSpecification specification, String database) {
            var command = new StringBuilder();
            command.append("neo4j-admin database import full --verbose --input-type=parquet ");
            command.append(database);

            Targets targets = specification.getTargets();
            for (NodeTarget nodeTarget : targets.getNodes()) {
                command.append(" --nodes=");
                command.append(String.join(":", nodeTarget.getLabels()));
                command.append("=");
                command.append("/import/%s,".formatted(headerFileName(nodeTarget)));
                command.append("%s".formatted(sourceUri(specification, nodeTarget)));
            }

            for (RelationshipTarget relationshipTarget : targets.getRelationships()) {
                command.append(" --relationships=");
                command.append(relationshipTarget.getType());
                command.append("=");
                command.append("/import/%s,".formatted(headerFileName(relationshipTarget)));
                command.append("%s".formatted(sourceUri(specification, relationshipTarget)));
            }

            if (targets.getAllActive().stream().anyMatch(Neo4jAdminExampleIT::hasSchemaOps)) {
                command.append(" --schema=/import/schema.cypher");
            }

            return command.toString().split(" ");
        }

        private static Map<String, String> computeFieldMappings(List<String> fields, NodeTarget nodeTarget) {
            var mappings = indexByField(nodeTarget.getProperties());
            var keyProperties = new HashSet<>(getKeyProperties(nodeTarget));

            for (String field : fields) {
                var property = mappings.get(field);
                if (property != null) {
                    mappings.put(
                            field,
                            String.format(
                                    "%s%s", property, keyProperties.contains(property) ? idSpaceFor(nodeTarget) : ""));
                }
            }

            return mappings;
        }

        // Skipping key properties for relationships as admin import does not support them
        private static Map<String, String> computeFieldMappings(
                List<String> fields,
                RelationshipTarget relationshipTarget,
                NodeTarget startNodeTarget,
                NodeTarget endNodeTarget) {
            var mappings = indexByField(relationshipTarget.getProperties());

            var startNodeKeys = getKeyProperties(startNodeTarget);
            startNodeTarget.getProperties().stream()
                    .filter(m -> fields.contains(m.getSourceField()))
                    .filter(m -> startNodeKeys.contains(m.getTargetProperty()))
                    .forEach(m -> mappings.put(m.getSourceField(), startIdSpaceFor(startNodeTarget)));

            var endNodeKeys = getKeyProperties(endNodeTarget);
            endNodeTarget.getProperties().stream()
                    .filter(m -> fields.contains(m.getSourceField()))
                    .filter(m -> endNodeKeys.contains(m.getTargetProperty()))
                    .forEach(m -> mappings.put(m.getSourceField(), endIdSpaceFor(endNodeTarget)));

            return mappings;
        }

        private static Set<String> getKeyProperties(NodeTarget nodeTarget) {
            return nodeTarget.getSchema().getKeyConstraints().stream()
                    .flatMap(constraint -> constraint.getProperties().stream())
                    .collect(Collectors.toSet());
        }

        // 🐤
        private static List<String> readFieldNames(Source source) throws Exception {
            try (var connection = DriverManager.getConnection("jdbc:duckdb:");
                    var statement = connection.prepareStatement("DESCRIBE (SELECT * FROM read_parquet($1))")) {
                statement.setString(1, ((ParquetSource) source).uri());
                var fields = new ArrayList<String>();
                try (var results = statement.executeQuery()) {
                    while (results.next()) {
                        fields.add(results.getString(1));
                    }
                }
                return fields;
            }
        }

        private static Map<String, String> indexByField(List<PropertyMapping> properties) {
            var result = new HashMap<String, String>(properties.size());
            properties.forEach(mapping -> result.put(mapping.getSourceField(), mapping.getTargetProperty()));
            return result;
        }

        private static String headerFileName(Target target) {
            return "%s_header.csv".formatted(target.getName());
        }

        private static String schemaFileName() {
            return "schema.cypher";
        }

        private static String sourceUri(ImportSpecification specification, Target target) {
            var maybeSource = specification.getSources().stream()
                    .filter(src -> src.getName().equals(target.getSource()))
                    .findFirst();
            assertThat(maybeSource).isPresent();
            var rawSource = maybeSource.get();
            assertThat(rawSource).isInstanceOf(ParquetSource.class);
            var source = (ParquetSource) rawSource;
            return source.uri();
        }

        private static String idSpaceFor(NodeTarget nodeTarget) {
            return idSpaceFor("ID", nodeTarget);
        }

        private static String startIdSpaceFor(NodeTarget nodeTarget) {
            return idSpaceFor("START_ID", nodeTarget);
        }

        private static String endIdSpaceFor(NodeTarget nodeTarget) {
            return idSpaceFor("END_ID", nodeTarget);
        }

        private static String idSpaceFor(String id, NodeTarget nodeTarget) {
            return ":%s(%s-%s)".formatted(id, nodeTarget.getName(), String.join("|", nodeTarget.getLabels()));
        }
    }

    private static boolean hasSchemaOps(Target target) {
        return switch (target) {
            case NodeTarget nodeTarget -> hasSchemaOps(nodeTarget.getSchema());
            case RelationshipTarget relationshipTarget -> hasSchemaOps(relationshipTarget.getSchema());
            default -> false;
        };
    }

    private static boolean hasSchemaOps(NodeSchema schema) {
        return !schema.getTypeConstraints().isEmpty()
                || !schema.getKeyConstraints().isEmpty()
                || !schema.getUniqueConstraints().isEmpty()
                || !schema.getExistenceConstraints().isEmpty()
                || !schema.getRangeIndexes().isEmpty()
                || !schema.getTextIndexes().isEmpty()
                || !schema.getPointIndexes().isEmpty()
                || !schema.getFullTextIndexes().isEmpty()
                || !schema.getVectorIndexes().isEmpty();
    }

    private static boolean hasSchemaOps(RelationshipSchema schema) {
        return !schema.getTypeConstraints().isEmpty()
                || !schema.getKeyConstraints().isEmpty()
                || !schema.getUniqueConstraints().isEmpty()
                || !schema.getExistenceConstraints().isEmpty()
                || !schema.getRangeIndexes().isEmpty()
                || !schema.getTextIndexes().isEmpty()
                || !schema.getPointIndexes().isEmpty()
                || !schema.getFullTextIndexes().isEmpty()
                || !schema.getVectorIndexes().isEmpty();
    }

    private static File pathFor(String classpath) throws Exception {
        URL localVolumeUrl = Neo4jAdminExampleIT.class.getResource(classpath);
        assertThat(localVolumeUrl).isNotNull();
        return new File(localVolumeUrl.toURI());
    }
}

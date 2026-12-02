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

import static org.neo4j.importer.v1.cypher.SpecSupport.compositeConstraintsOf;
import static org.neo4j.importer.v1.cypher.SpecSupport.labels;
import static org.neo4j.importer.v1.cypher.SpecSupport.simpleConstraintTypesOf;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.neo4j.cypherdsl.core.Cypher;
import org.neo4j.cypherdsl.support.schema_name.SchemaNames;
import org.neo4j.importer.v1.ImportSpecification;
import org.neo4j.importer.v1.config.Features;
import org.neo4j.importer.v1.cypher.SpecSupport.CompositeConstraintDefinition;
import org.neo4j.importer.v1.cypher.SpecSupport.SimpleConstraintType;
import org.neo4j.importer.v1.targets.EntityTarget;
import org.neo4j.importer.v1.targets.NodeTarget;
import org.neo4j.importer.v1.targets.PropertyMapping;
import org.neo4j.importer.v1.targets.PropertyType;
import org.neo4j.importer.v1.targets.PropertyTypeName;
import org.neo4j.importer.v1.targets.RelationshipTarget;

/**
 * CypherStatements provides support for the generation
 * of various Cypher statements, based on a provided {@link ImportSpecification}
 * instance
 */
public class CypherStatements {

    private static final String R = "r";
    private static final String N = "n";

    /**
     * Static class - do not call this
     */
    private CypherStatements() {}

    /**
     * Generates a Graph Type creation statement corresponding to the graph
     * shape described by the provided {@link ImportSpecification} instance.
     *
     * @param spec the import specification
     * @return the Graph Type creation Cypher statement
     */
    public static String generateGraphType(ImportSpecification spec) {
        if (!Features.isGraphTypeEnabled(spec.getConfiguration())) {
            throw new CypherGenerationPreconditionException(
                    "Please set 'enable_graph_type' to true in the 'config' section");
        }
        var builder = new StringBuilder("ALTER CURRENT GRAPH TYPE SET {");
        var nodeTargetIndex = new AtomicInteger(1);
        var nodes = spec.getTargets().getNodes();
        var relationships = spec.getTargets().getRelationships();
        for (int i = 0; i < nodes.size(); i++) {
            var nodeTarget = nodes.get(i);
            if (!nodeTarget.isActive()) {
                continue;
            }
            builder.append("\n\t");
            builder.append(nodeExpression(nodeTargetIndex.getAndIncrement(), nodeTarget));
            if (i < nodes.size() - 1 || !relationships.isEmpty()) {
                builder.append(",");
            }
        }
        var relationshipTargetIndex = new AtomicInteger(1);
        for (int i = 0; i < relationships.size(); i++) {
            var target = relationships.get(i);
            if (!target.isActive()) {
                continue;
            }
            builder.append("\n\t");
            builder.append(relationshipExpression(relationshipTargetIndex.getAndIncrement(), target, spec));
            if (i < relationships.size() - 1) {
                builder.append(",");
            }
        }
        return builder.append("\n}").toString();
    }

    private static String nodeExpression(int index, NodeTarget target) {
        var labels = target.getLabels();
        var variable = String.format("n%d", index);
        var primaryLabel = primaryLabelExpression(labels);
        var impliedLabels = impliedLabelExpression(labels);
        var properties = propertiesExpression(target);
        var requireExpressions = requireExpressions(variable, compositeConstraintsOf(target));
        return String.format(
                "(%s%s => %s{%s})%s", variable, primaryLabel, impliedLabels, properties, requireExpressions);
    }

    private static String relationshipExpression(int index, RelationshipTarget target, ImportSpecification spec) {
        var startLabel = labelExpression(labels(spec, target.getStartNodeReference()));
        var variable = String.format("r%d", index);
        var relType = typeExpression(target.getType());
        var properties = propertiesExpression(target);
        var endLabel = labelExpression(labels(spec, target.getEndNodeReference()));
        var requireExpressions = requireExpressions(variable, compositeConstraintsOf(target));
        return String.format(
                "(%s)-[%s%s => {%s}]->(%s)%s", startLabel, variable, relType, properties, endLabel, requireExpressions);
    }

    private static String primaryLabelExpression(List<String> labels) {
        return labelExpression(labels);
    }

    private static String labelExpression(List<String> labels) {
        return String.format(":%s", labels.get(0));
    }

    private static String typeExpression(String type) {
        return String.format(":%s", type);
    }

    private static String impliedLabelExpression(List<String> labels) {
        if (labels.size() <= 1) {
            return "";
        }
        var labelConjunction = String.join("&", labels.subList(1, labels.size()));
        return String.format(":%s ", labelConjunction);
    }

    private static String propertiesExpression(EntityTarget target) {
        return target.getProperties().stream()
                .flatMap(mapping -> {
                    var property = mapping.getTargetProperty();
                    var simpleConstraintTypes = simpleConstraintTypesOf(property, target);
                    if (simpleConstraintTypes.isEmpty()) {
                        return Stream.empty();
                    }
                    return Stream.of(propertyExpression(mapping, simpleConstraintTypes));
                })
                .collect(Collectors.joining(", "));
    }

    private static String propertyExpression(PropertyMapping mapping, Set<SimpleConstraintType> simpleConstraintTypes) {
        return String.format(
                "%s :: %s%s%s%s",
                mapping.getTargetProperty(),
                simpleConstraintTypes.contains(SimpleConstraintType.TYPED) ? propertyType(mapping) : "ANY",
                simpleConstraintTypes.contains(SimpleConstraintType.NOT_NULL) ? " NOT NULL" : "",
                simpleConstraintTypes.contains(SimpleConstraintType.KEY) ? " IS KEY" : "",
                simpleConstraintTypes.contains(SimpleConstraintType.UNIQUE) ? " IS UNIQUE" : "");
    }

    private static String requireExpressions(
            final String variable, Set<CompositeConstraintDefinition> compositeConstraints) {
        var result = new StringBuilder();
        compositeConstraints.forEach(constraint -> {
            var properties = constraint.getProperties().stream()
                    .map(prop -> String.format("%s.%s", variable, prop))
                    .collect(Collectors.joining(", "));
            result.append("\n");
            result.append(String.format("\t\tREQUIRE (%s) IS %s", properties, constraint.getType()));
        });
        return result.toString();
    }

    private static String propertyType(PropertyMapping mapping) {
        var propertyType = mapping.getTargetPropertyType();
        var typeName = propertyType.getName();
        if (typeName.isVector()) {
            return vectorPropertyType(typeName, propertyType);
        }
        return nonVectorPropertyType(typeName, propertyType);
    }

    private static String vectorPropertyType(PropertyTypeName typeName, PropertyType propertyType) {
        switch (typeName) {
            case INTEGER_VECTOR:
                return String.format("VECTOR<INTEGER>(%d)", propertyType.getDimension());
            case FLOAT_VECTOR:
                return String.format("VECTOR<FLOAT>(%d)", propertyType.getDimension());
            case FLOAT32_VECTOR:
                return String.format("VECTOR<FLOAT32>(%d)", propertyType.getDimension());
            case INTEGER8_VECTOR:
                return String.format("VECTOR<INTEGER8>(%d)", propertyType.getDimension());
            case INTEGER16_VECTOR:
                return String.format("VECTOR<INTEGER16>(%d)", propertyType.getDimension());
            case INTEGER32_VECTOR:
                return String.format("VECTOR<INTEGER32>(%d)", propertyType.getDimension());
        }
        throw new IllegalArgumentException(String.format("Unsupported vector property type: %s", propertyType));
    }

    private static String nonVectorPropertyType(PropertyTypeName typeName, PropertyType propertyType) {
        switch (typeName) {
            case BOOLEAN:
                return "BOOLEAN";
            case BOOLEAN_ARRAY:
                return "LIST<BOOLEAN NOT NULL>";
            case DATE:
                return "DATE";
            case DATE_ARRAY:
                return "LIST<DATE NOT NULL>";
            case DURATION:
                return "DURATION";
            case DURATION_ARRAY:
                return "LIST<DURATION NOT NULL>";
            case FLOAT:
                return "FLOAT";
            case FLOAT_ARRAY:
                return "LIST<FLOAT NOT NULL>";
            case INTEGER:
                return "INTEGER";
            case INTEGER_ARRAY:
                return "LIST<INTEGER NOT NULL>";
            case LOCAL_DATETIME:
                return "LOCAL DATETIME";
            case LOCAL_DATETIME_ARRAY:
                return "LIST<LOCAL DATETIME NOT NULL>";
            case LOCAL_TIME:
                return "LOCAL TIME";
            case LOCAL_TIME_ARRAY:
                return "LIST<LOCAL TIME NOT NULL>";
            case POINT:
                return "POINT";
            case POINT_ARRAY:
                return "LIST<POINT NOT NULL>";
            case STRING:
                return "STRING";
            case STRING_ARRAY:
                return "LIST<STRING NOT NULL>";
            case ZONED_DATETIME:
                return "ZONED DATETIME";
            case ZONED_DATETIME_ARRAY:
                return "LIST<ZONED DATETIME NOT NULL>";
            case ZONED_TIME:
                return "ZONED TIME";
            case ZONED_TIME_ARRAY:
                return "LIST<ZONED TIME NOT NULL>";
        }
        throw new IllegalArgumentException(String.format("Unsupported property type: %s", propertyType));
    }

    /**
     * Generates all the CREATE CONSTRAINT statements corresponding to what is declared by the
     * provided {@link ImportSpecification} instance.
     *
     * @param spec the import specification
     * @return list of all CREATE CONSTRAINT statements
     */
    public static List<String> generateConstraints(ImportSpecification spec) {
        List<String> statements = new ArrayList<>();

        spec.getTargets().getNodes().stream()
                .filter(NodeTarget::isActive)
                .forEach(node -> generateNodeConstraints(statements, node));

        spec.getTargets().getRelationships().stream()
                .filter(RelationshipTarget::isActive)
                .forEach(relationship -> generateRelationshipConstraints(statements, relationship));

        return statements;
    }

    private static void generateNodeConstraints(List<String> statements, NodeTarget node) {
        for (var nodeTypeConstraint : node.getSchema().getTypeConstraints()) {
            var property = findPropertyMapping(node, nodeTypeConstraint.getProperty());
            var propertyType = property.getTargetPropertyType();

            statements.add(createNodeConstraintPattern(N, nodeTypeConstraint.getName(), nodeTypeConstraint.getLabel())
                    + constraintProperty(N, property.getTargetProperty())
                    + isType(propertyType.getName(), propertyType));
        }

        for (var c : node.getSchema().getKeyConstraints()) {
            statements.add(createNodeConstraintPattern(N, c.getName(), c.getLabel())
                    + constraintProperties(N, c.getProperties())
                    + isKey("NODE")
                    + constraintOptions(c.getOptions()));
        }

        for (var c : node.getSchema().getExistenceConstraints()) {
            statements.add(createNodeConstraintPattern(N, c.getName(), c.getLabel())
                    + constraintProperty(N, c.getProperty())
                    + isNotNull);
        }

        for (var c : node.getSchema().getUniqueConstraints()) {
            statements.add(createNodeConstraintPattern(N, c.getName(), c.getLabel())
                    + constraintProperties(N, c.getProperties())
                    + isUnique
                    + constraintOptions(c.getOptions()));
        }
    }

    private static void generateRelationshipConstraints(List<String> statements, RelationshipTarget relationship) {
        for (var c : relationship.getSchema().getTypeConstraints()) {
            var property = findPropertyMapping(relationship, c.getProperty());
            var propertyType = property.getTargetPropertyType();

            statements.add(createRelationshipConstraintPattern(R, c.getName(), relationship.getType())
                    + constraintProperty(R, property.getTargetProperty())
                    + isType(propertyType.getName(), propertyType));
        }

        for (var c : relationship.getSchema().getKeyConstraints()) {
            statements.add(createRelationshipConstraintPattern(R, c.getName(), relationship.getType())
                    + constraintProperties(R, c.getProperties())
                    + isKey("RELATIONSHIP")
                    + constraintOptions(c.getOptions()));
        }

        for (var c : relationship.getSchema().getExistenceConstraints()) {
            statements.add(createRelationshipConstraintPattern(R, c.getName(), relationship.getType())
                    + constraintProperty(R, c.getProperty())
                    + isNotNull);
        }

        for (var c : relationship.getSchema().getUniqueConstraints()) {
            statements.add(createRelationshipConstraintPattern(R, c.getName(), relationship.getType())
                    + constraintProperties(R, c.getProperties())
                    + isUnique
                    + constraintOptions(c.getOptions()));
        }
    }

    private static PropertyMapping findPropertyMapping(EntityTarget entity, String property) {
        return entity.getProperties().stream()
                .filter(mapping -> mapping.getTargetProperty().equals(property))
                .findFirst()
                // because if spec validation this should never happen in a valid spec
                .orElseThrow(
                        () -> new IllegalArgumentException("Property " + property + " not found in entity " + entity));
    }

    private static String createNodeConstraintPattern(String variable, String name, String label) {
        return "CREATE CONSTRAINT " + sanitize(name) + " IF NOT EXISTS FOR (" + variable + ":" + sanitize(label)
                + ") REQUIRE ";
    }

    private static String createRelationshipConstraintPattern(String variable, String name, String type) {
        return "CREATE CONSTRAINT " + sanitize(name) + " IF NOT EXISTS FOR ()-[" + variable + ":" + sanitize(type)
                + "]-() REQUIRE ";
    }

    private static String constraintProperty(String on, String property) {
        return on + "." + sanitize(property);
    }

    private static String constraintProperties(String on, List<String> properties) {
        var sb = new StringBuilder("(");

        for (int i = 0; i < properties.size(); i++) {
            sb.append(constraintProperty(on, properties.get(i)));
            if (i < properties.size() - 1) {
                sb.append(", ");
            }
        }

        return sb.append(")").toString();
    }

    private static String isType(PropertyTypeName typeName, PropertyType propertyType) {
        String t;
        if (typeName.isVector()) {
            t = vectorPropertyType(typeName, propertyType);
        } else {
            t = nonVectorPropertyType(typeName, propertyType);
        }

        return " IS :: " + t;
    }

    private static String isKey(String keyConstraintType) {
        return " IS " + keyConstraintType + " KEY";
    }

    private static final String isUnique = " IS UNIQUE";

    private static final String isNotNull = " IS NOT NULL";

    private static String constraintOptions(Map<String, Object> options) {
        if (options.isEmpty()) {
            return "";
        }

        return " OPTIONS " + Cypher.literalOf(options).asString();
    }

    private static String sanitize(String s) {
        return SchemaNames.sanitize(s, true)
                .orElseThrow(() -> new IllegalArgumentException("Invalid schema name: " + s));
    }
}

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
package org.neo4j.importer.v1.validation.plugin;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.neo4j.importer.v1.targets.EntityTarget;
import org.neo4j.importer.v1.targets.NodeTarget;
import org.neo4j.importer.v1.targets.NodeTypeConstraint;
import org.neo4j.importer.v1.targets.PropertyMapping;
import org.neo4j.importer.v1.targets.PropertyType;
import org.neo4j.importer.v1.targets.RelationshipTarget;
import org.neo4j.importer.v1.targets.RelationshipTypeConstraint;
import org.neo4j.importer.v1.validation.SpecificationValidationResult.Builder;
import org.neo4j.importer.v1.validation.SpecificationValidator;

public class NoDimensionlessVectorTypeConstraintValidator implements SpecificationValidator {

    private static final String ERROR_CODE = "TYPE-003";
    private static final int MIN_DIMENSION = 1;
    private static final int MAX_DIMENSION = 4096;

    private final Map<String, String> invalidPaths;

    public NoDimensionlessVectorTypeConstraintValidator() {
        this.invalidPaths = new LinkedHashMap<>();
    }

    @Override
    public Set<Class<? extends SpecificationValidator>> requires() {
        return Set.of(NoDanglingPropertyInTypeConstraintValidator.class);
    }

    @Override
    public void visitNodeTarget(int index, NodeTarget target) {
        var constrainedProperties = target.getSchema().getTypeConstraints().stream()
                .map(NodeTypeConstraint::getProperty)
                .collect(Collectors.toSet());
        visitEntity("nodes", index, target, constrainedProperties);
    }

    @Override
    public void visitRelationshipTarget(int index, RelationshipTarget target) {
        var constrainedProperties = target.getSchema().getTypeConstraints().stream()
                .map(RelationshipTypeConstraint::getProperty)
                .collect(Collectors.toSet());
        visitEntity("relationships", index, target, constrainedProperties);
    }

    @Override
    public boolean report(Builder builder) {
        invalidPaths.forEach((path, message) -> builder.addError(path, ERROR_CODE, message));
        return !invalidPaths.isEmpty();
    }

    private void visitEntity(String group, int index, EntityTarget target, Set<String> constrainedProperties) {
        if (constrainedProperties.isEmpty()) {
            return;
        }
        var mappings = target.getProperties();
        for (int i = 0; i < mappings.size(); i++) {
            PropertyMapping mapping = mappings.get(i);
            PropertyType type = mapping.getTargetPropertyType();
            if (type == null || !type.getName().isVector()) {
                continue;
            }
            String property = mapping.getTargetProperty();
            if (!constrainedProperties.contains(property)) {
                continue;
            }
            var path = String.format("$.targets.%s[%d].properties[%d].target_property_type.dimension", group, index, i);
            Integer dimension = type.getDimension();
            if (dimension == null) {
                invalidPaths.put(
                        path,
                        String.format(
                                "vector property \"%s\" must define a dimension when used in a type constraint",
                                property));
                continue;
            }
            if (dimension < MIN_DIMENSION || dimension > MAX_DIMENSION) {
                invalidPaths.put(
                        path,
                        String.format(
                                "vector property \"%s\" dimension must be between %d and %d but is %d",
                                property, MIN_DIMENSION, MAX_DIMENSION, dimension));
            }
        }
    }
}

package org.maurodata.plugin.sql.database

import java.awt.Color

/** Renders format-neutral query lineage as Mermaid diagrams. */
final class SQLQueryLineageMermaidRenderer {
    private SQLQueryLineageMermaidRenderer() {}

    /** Assigns one stable colour per schema for a complete set of analyses. */
    static Map<String, Map<String, String>> schemaColours(Collection<Map<String, Object>> analyses) {
        Set<String> schemas = new TreeSet<>()
        analyses.each { Map<String, Object> analysis ->
            ((analysis.sourceRelations ?: []) as Collection<String>).each { String relation -> schemas.add(schemaKey(relation)) }
            String target = analysis.targetRelation?.toString()
            if (target) schemas.add(schemaKey(target))
        }
        Map<String, Map<String, String>> colours = new LinkedHashMap<>()
        schemas.eachWithIndex { String schema, int index ->
            float hue = (float) ((index * 0.61803398875d) % 1d)
            Color fill = Color.getHSBColor(hue, 0.18f, 1f)
            Color stroke = Color.getHSBColor(hue, 0.72f, 0.62f)
            colours[schema] = [className: "schema_colour_${index}", fill: hex(fill),
                               stroke: hex(stroke), text: '#172b4d'] as Map<String, String>
        }
        colours
    }

    static Map<String, Map<String, String>> schemaColoursForModels(Collection<SQLQueryLineageModel> models) {
        schemaColours((models ?: []).collect { SQLQueryLineageModel model -> model.analysisView() })
    }

    /** Renders an abstract boundary projection derived from the Component refinements. */
    static String renderAbstractComponent(SQLQueryLineageModel model) {
        if (!model) return 'flowchart LR\n'
        Map<String, Object> projection = model.abstractProjection()
        List<Map<String, Object>> inputs = projection.inputs as List<Map<String, Object>>
        List<Map<String, Object>> outputs = projection.outputs as List<Map<String, Object>>
        Map<String, Map<String, String>> colours = schemaColoursForModels([model])
        LinkedHashMap<String, Map<String, Object>> relationViews = new LinkedHashMap<>()
        inputs.each { Map<String, Object> input ->
            relationViews[input.relation.toString()] = [inputs: input.columns as List<String>, outputs: []] as Map<String, Object>
        }
        outputs.each { Map<String, Object> output ->
            String relation = output.relation.toString()
            if (!relationViews.containsKey(relation)) relationViews[relation] = [inputs: [], outputs: []] as Map<String, Object>
            (relationViews[relation].outputs as List<Map<String, Object>>).add(output)
        }

        Map<String, String> fieldIds = [:]
        Map<String, String> fieldClasses = [:]
        Map<String, String> relationIds = [:]
        Map<String, List<String>> bySchema = relationViews.keySet().toList().groupBy { String relation -> schemaName(relation) }
        StringBuilder mermaid = new StringBuilder('flowchart LR\n')
        bySchema.keySet().toList().sort().eachWithIndex { String schema, int schemaIndex ->
            mermaid.append("  subgraph abstract_schema_${schemaIndex}[\"${escape(schema)}\"]\n")
            bySchema[schema].sort().eachWithIndex { String relation, int relationIndex ->
                String relationId = "abstract_relation_${schemaIndex}_${relationIndex}"
                relationIds[relation] = relationId
                mermaid.append("    subgraph ${relationId}[\"${escape(relation)}\"]\n")
                Map<String, Object> view = relationViews[relation]
                (view.inputs as List<String>).toList().sort().eachWithIndex { String column, int columnIndex ->
                    String fieldId = "abstract_input_${schemaIndex}_${relationIndex}_${columnIndex}"
                    fieldIds["${relation}/input/${column}"] = fieldId
                    fieldClasses[fieldId] = styleFor(relation, colours).className
                    mermaid.append("      ${fieldId}[\"${escape(column)}\"]\n")
                }
                (view.outputs as List<Map<String, Object>>).eachWithIndex { Map<String, Object> output, int columnIndex ->
                    String column = output.column.toString()
                    String fieldId = "abstract_output_${schemaIndex}_${relationIndex}_${columnIndex}"
                    fieldIds["${relation}/output/${column}"] = fieldId
                    fieldClasses[fieldId] = styleFor(relation, colours).className
                    List<String> valueDomain = output.valueDomain as List<String>
                    String hint = valueDomain ? "<br/><i>value domain: ${escape(valueDomain.join(', '))}</i>" : ''
                    mermaid.append("      ${fieldId}[\"${escape(column)}${hint}\"]\n")
                }
                mermaid.append('    end\n')
            }
            mermaid.append('  end\n')
        }
        mermaid.append("  abstract_component[\"${escape(model.abstractComponent?.label ?: 'Data flow')}\"]\n")

        inputs.each { Map<String, Object> input ->
            String relation = input.relation.toString()
            (input.columns as List<String>).toList().sort().each { String column ->
                String fieldId = fieldIds["${relation}/input/${column}"]
                if (fieldId) mermaid.append("  ${fieldId} --> abstract_component\n")
            }
        }
        outputs.each { Map<String, Object> output ->
            String fieldId = fieldIds["${output.relation}/output/${output.column}"]
            if (fieldId) mermaid.append("  abstract_component --> ${fieldId}\n")
        }
        appendSchemaClasses(mermaid, colours)
        fieldClasses.each { String fieldId, String className ->
            mermaid.append("  class ${fieldId} ${className}\n")
        }
        relationViews.keySet().each { String relation ->
            String className = styleFor(relation, colours).className
            mermaid.append("  class ${relationIds[relation]} ${className}\n")
        }
        mermaid.toString()
    }

    static String renderColumnDetail(SQLQueryLineageModel model) {
        model ? renderColumnDetailWithComponent(model.analysisView(), schemaColoursForModels([model]),
            model.abstractComponent?.label ?: 'Data flow') : 'flowchart LR\n'
    }

    static String renderColumnDetail(SQLQueryLineageModel model,
                                     Map<String, Map<String, String>> schemaColours) {
        model ? renderColumnDetailWithComponent(model.analysisView(), schemaColours,
            model.abstractComponent?.label ?: 'Data flow') : 'flowchart LR\n'
    }

    /** Table-level view: direct, unlabelled DataClass-to-DataClass flow edges. */
    static String renderTableOverview(Collection<Map<String, Object>> analyses) {
        Collection<SQLQueryLineageModel> models = analyses.collect { Map<String, Object> analysis ->
            SQLQueryLineageModelBuilder.build(analysis)
        }
        renderTableOverviewFromModels(models, schemaColoursForModels(models))
    }

    static String renderTableOverview(Collection<Map<String, Object>> analyses,
                                      Map<String, Map<String, String>> schemaColours) {
        Collection<SQLQueryLineageModel> models = analyses.collect { Map<String, Object> analysis ->
            SQLQueryLineageModelBuilder.build(analysis)
        }
        renderTableOverviewFromModels(models, schemaColours)
    }

    static String renderTableOverviewFromModels(Collection<SQLQueryLineageModel> models) {
        renderTableOverviewFromModels(models, schemaColoursForModels(models))
    }

    static String renderTableOverviewFromModels(Collection<SQLQueryLineageModel> models,
                                                Map<String, Map<String, String>> schemaColours) {
        LinkedHashSet<String> relations = new LinkedHashSet<>()
        models.each { SQLQueryLineageModel model -> model.relations.each { SQLQueryLineageModel.RelationItem item -> relations.add(item.name) } }

        Map<String, String> nodeIds = [:]
        int relationIndex = 0
        relations.each { String relation -> nodeIds[relation] = "table_${relationIndex++}" }
        Map<String, String> relationNamesByPath = [:]
        models.each { SQLQueryLineageModel model ->
            model.relations.each { SQLQueryLineageModel.RelationItem item -> relationNamesByPath[item.path] = item.name }
        }

        Set<List<String>> tableFlows = new LinkedHashSet<>()
        models.each { SQLQueryLineageModel model ->
            List<String> sourcePaths = model.itemLinks.findAll { SQLQueryLineageModel.ItemLink link ->
                link.targetPath == model.abstractComponent?.path && link.role == 'input'
            }.collect { SQLQueryLineageModel.ItemLink link -> link.sourcePath }
            List<String> targetPaths = model.itemLinks.findAll { SQLQueryLineageModel.ItemLink link ->
                link.sourcePath == model.abstractComponent?.path && link.role == 'output'
            }.collect { SQLQueryLineageModel.ItemLink link -> link.targetPath }
            sourcePaths.each { String sourcePath ->
                targetPaths.each { String targetPath ->
                    String source = relationNamesByPath[sourcePath]
                    String target = relationNamesByPath[targetPath]
                    if (source && target && nodeIds[source] && nodeIds[target]) {
                        tableFlows.add([source, target])
                    }
                }
            }
        }

        StringBuilder mermaid = new StringBuilder('flowchart LR\n')
        Map<String, List<String>> relationsBySchema = relations.groupBy { String relation -> schemaName(relation) }
        relationsBySchema.keySet().toList().sort().eachWithIndex { String schema, int schemaIndex ->
            mermaid.append("  subgraph overview_schema_${schemaIndex}[\"${escape(schema)}\"]\n")
            relationsBySchema[schema].sort().each { String relation ->
                mermaid.append("    ${nodeIds[relation]}[\"${escape(relation)}\"]\n")
            }
            mermaid.append('  end\n')
        }

        tableFlows.each { List<String> endpoints ->
            mermaid.append("  ${nodeIds[endpoints[0]]} --> ${nodeIds[endpoints[1]]}\n")
        }
        appendSchemaClasses(mermaid, schemaColours)
        relations.each { String relation ->
            String className = styleFor(relation, schemaColours).className
            mermaid.append("  class ${nodeIds[relation]} ${className}\n")
        }
        mermaid.toString()
    }

    /** Column-level view of source inputs, query steps, and destination fields. */
    static String renderColumnDetail(Map<String, Object> analysis) {
        SQLQueryLineageModel model = SQLQueryLineageModelBuilder.build(analysis)
        renderColumnDetail(model, schemaColoursForModels([model]))
    }

    static String renderColumnDetail(Map<String, Object> analysis,
                                     Map<String, Map<String, String>> schemaColours) {
        renderColumnDetail(SQLQueryLineageModelBuilder.build(analysis), schemaColours)
    }

    private static String renderColumnDetailWithComponent(Map<String, Object> analysis,
                                                          Map<String, Map<String, String>> schemaColours,
                                                          String componentLabel) {
        String targetRelation = analysis.targetRelation?.toString() ?: 'query result'
        List<Map<String, Object>> outputs = (analysis.outputs ?: []) as List<Map<String, Object>>
        List<String> knownSourceRelations = ((analysis.sourceRelations ?: []) as Collection<String>).toList()
        Set<String> joinedRelationCandidates = ((analysis.joinMatches ?: []) as List<Map<String, Object>>).collectMany { Map<String, Object> match ->
            ((match.rightColumns ?: []) as List<Map<String, String>>).collect { Map<String, String> column -> column.relation }
        }.findAll { it } as Set<String>

        List<Map<String, String>> valueEdges = []
        List<Map<String, String>> joinEdges = []
        List<Map<String, String>> constantEdges = []
        Map<String, LinkedHashSet<String>> fieldsByRelation = [:].withDefault { new LinkedHashSet<String>() }
        LinkedHashSet<String> constants = new LinkedHashSet<>()
        Set<Integer> passThroughOutputs = new LinkedHashSet<>()
        Map<Integer, String> derivationContextRelations = [:]
        outputs.eachWithIndex { Map<String, Object> output, int outputIndex ->
            List<String> contexts = (output.contextRelations ?: []) as List<String>
            if (output.componentRole == 'derivation' && contexts.size() == 1) {
                derivationContextRelations[outputIndex] = contexts[0]
                fieldsByRelation[contexts[0]]
            }
            String contextRelation = derivationContextRelations[outputIndex]
            boolean passThrough = !requiresTransformation(output)
            Collection<Object> sourceColumns = (output.sourceColumns ?: []) as Collection<Object>
            boolean sourceAlreadyInside = sourceColumns && sourceColumns.every { Object locatorValue ->
                Map<String, String> parsed = parseSourceColumn(locatorValue.toString(), knownSourceRelations)
                parsed.relation && joinedRelationCandidates.contains(parsed.relation)
            }
            if (passThrough && !sourceAlreadyInside) passThroughOutputs.add(outputIndex)
            String destination = requiresTransformation(output) ? mappingId(outputIndex) :
                (sourceAlreadyInside ? targetFieldId(outputIndex) : passThroughId(outputIndex))
            (output.sourceColumns ?: []).each { Object locatorValue ->
                Map<String, String> parsed = parseSourceColumn(locatorValue.toString(), knownSourceRelations)
                if (parsed.relation && parsed.column) {
                    fieldsByRelation[parsed.relation].add(parsed.column)
                    if (!(contextRelation && parsed.relation == contextRelation && requiresTransformation(output))) {
                        valueEdges.add([sourceRelation: parsed.relation, sourceColumn: parsed.column,
                                        destination: destination] as Map<String, String>)
                    }
                }
            }
            ((output.constants ?: []) as Collection<String>).each { String literal ->
                if (!contextRelation) {
                    constants.add(literal)
                    constantEdges.add([constant: literal, target: destination] as Map<String, String>)
                }
            }
        }
        ((analysis.joinMatches ?: []) as List<Map<String, Object>>).each { Map<String, Object> match ->
            List<Map<String, String>> leftColumns = match.leftColumns as List<Map<String, String>>
            List<Map<String, String>> rightColumns = match.rightColumns as List<Map<String, String>>
            leftColumns.each { Map<String, String> left ->
                rightColumns.each { Map<String, String> right ->
                    fieldsByRelation[left.relation].add(left.column)
                    fieldsByRelation[right.relation].add(right.column)
                    joinEdges.add([sourceRelation: left.relation, sourceColumn: left.column,
                                   targetRelation: right.relation, targetColumn: right.column,
                                   directional: (match.directional as Boolean)?.toString() ?: 'false',
                                   role: match.role?.toString() ?: ''] as Map<String, String>)
                }
            }
        }

        List<Map<String, Object>> lookupFilters = []
        ((analysis.predicates ?: []) as List<Map<String, Object>>).eachWithIndex { Map<String, Object> predicate, int predicateIndex ->
            if (!(predicate.role in ['selection', 'restriction'])) return
            List<String> literals = ((predicate.constants ?: []) as Collection).collect { it?.toString() ?: 'null' }
            List<String> predicateColumns = (predicate.columns ?: []) as List<String>
            String filterId = lookupFilterId(lookupFilters.size())
            List<Map<String, String>> filterColumns = predicateColumns.collect { String locator ->
                parseSourceColumn(locator, knownSourceRelations)
            }.findAll { Map<String, String> parsed -> parsed.relation && parsed.column }
            filterColumns.each { Map<String, String> parsed -> fieldsByRelation[parsed.relation].add(parsed.column) }
            List<String> scopedRelations = (predicate.scopedRelations ?: []) as List<String>
            scopedRelations.each { String relation -> fieldsByRelation[relation] }
            lookupFilters.add([id: filterId, label: predicate.label?.toString() ?: 'Selection',
                role: predicate.role.toString(), columns: filterColumns, constants: literals,
                scopedRelations: scopedRelations] as Map<String, Object>)
        }

        Map<String, List<Map<String, Object>>> filtersByRelation = [:].withDefault { [] }
        List<Map<String, Object>> componentFilters = []
        lookupFilters.each { Map<String, Object> filter ->
            List<String> scopedRelations = filter.scopedRelations as List<String>
            if (scopedRelations.size() == 1) filtersByRelation[scopedRelations[0]].add(filter)
            else componentFilters.add(filter)
        }
        Map<String, List<Map<String, Object>>> derivationsByRelation = [:].withDefault { [] }
        outputs.eachWithIndex { Map<String, Object> output, int outputIndex ->
            String contextRelation = derivationContextRelations[outputIndex]
            if (!contextRelation || !requiresTransformation(output)) return
            List<Map<String, String>> inputColumns = ((output.sourceColumns ?: []) as Collection).collect { Object locator ->
                parseSourceColumn(locator.toString(), knownSourceRelations)
            }.findAll { Map<String, String> column -> column.relation && column.column }
            derivationsByRelation[contextRelation].add([
                id: mappingId(outputIndex), label: transformationLabel(output, outputIndex),
                columns: inputColumns, constants: ((output.constants ?: []) as Collection).collect { it?.toString() ?: 'null' }
            ] as Map<String, Object>)
        }

        List<String> relations = fieldsByRelation.keySet().toList().sort()
        Set<String> joinedRelations = new LinkedHashSet<>(joinedRelationCandidates)
        joinedRelations.retainAll(relations)
        // The query itself is a component even when every selected value passes
        // through unchanged. Keep those paths inside its boundary in the detail view.
        boolean hasComponent = true

        StringBuilder mermaid = new StringBuilder('flowchart LR\n')
        Map<String, String> sourceFieldIds = [:]
        Map<String, Integer> tableIndexByRelation = [:]
        relations.eachWithIndex { String relation, int index -> tableIndexByRelation[relation] = index }
        relations.findAll { String relation -> !joinedRelations.contains(relation) }.each { String relation ->
            appendSourceTable(mermaid, relation, tableIndexByRelation[relation], fieldsByRelation, sourceFieldIds,
                '  ', filtersByRelation[relation], derivationsByRelation[relation])
        }

        if (hasComponent) {
            mermaid.append("  subgraph query_transform[\"${escape(componentLabel ?: 'Data flow')}\"]\n")
            mermaid.append('    direction LR\n')
            relations.findAll { String relation -> joinedRelations.contains(relation) }.each { String relation ->
                appendSourceTable(mermaid, relation, tableIndexByRelation[relation], fieldsByRelation, sourceFieldIds,
                    '    ', filtersByRelation[relation], derivationsByRelation[relation])
            }
            outputs.eachWithIndex { Map<String, Object> output, int outputIndex ->
                String label = output.name?.toString()?.trim() ?: "output_${outputIndex + 1}"
                if (passThroughOutputs.contains(outputIndex)) {
                    mermaid.append("    ${passThroughId(outputIndex)}(( ))\n")
                    return
                }
                if (!requiresTransformation(output)) return
                if (derivationContextRelations.containsKey(outputIndex)) return
                String stepLabel = transformationLabel(output, outputIndex)
                mermaid.append("    ${mappingId(outputIndex)}[\"${escape(stepLabel)}\"]\n")
            }
            componentFilters.each { Map<String, Object> filter ->
                mermaid.append("    ${filter.id}[\"${escape(filter.label.toString())}\"]\n")
                appendFilterLiterals(mermaid, filter, '    ')
            }
            constants.eachWithIndex { String literal, int constantIndex ->
                mermaid.append("    ${constantId(constantIndex)}[\"${escape(literal)}\"]\n")
            }
            mermaid.append('  end\n')
        }

        mermaid.append("  subgraph target_table[\"${escape(targetRelation)}\"]\n")
        outputs.eachWithIndex { Map<String, Object> output, int outputIndex ->
            String label = output.name?.toString()?.trim() ?: "output_${outputIndex + 1}"
            String hint = outputHint(output)
            String renderedLabel = hint ? "${escape(label)}<br/><i>${escape(hint)}</i>" : escape(label)
            mermaid.append("    ${targetFieldId(outputIndex)}[\"${renderedLabel}\"]\n")
        }
        mermaid.append('  end\n')

        componentFilters.each { Map<String, Object> filter ->
            ((List<Map<String, String>>) filter.columns).each { Map<String, String> column ->
                String sourceId = sourceFieldIds["${column.relation}\u0000${column.column}"]
                if (sourceId) mermaid.append("  ${sourceId} --> ${filter.id}\n")
            }
            appendFilterLiteralEdges(mermaid, filter, '  ')
        }

        // Joined lookup/bridge relations are enclosed by the query Component;
        // the primary FROM relation and destination stay outside as its boundary.
        outputs.eachWithIndex { Map<String, Object> output, int outputIndex ->
            if (requiresTransformation(output)) mermaid.append("  ${mappingId(outputIndex)} --> ${targetFieldId(outputIndex)}\n")
            else if (passThroughOutputs.contains(outputIndex)) mermaid.append("  ${passThroughId(outputIndex)} --> ${targetFieldId(outputIndex)}\n")
        }

        valueEdges.unique { Map<String, String> edge -> "${edge.sourceRelation}\u0000${edge.sourceColumn}\u0000${edge.destination}" }
            .each { Map<String, String> edge ->
                String sourceId = sourceFieldIds["${edge.sourceRelation}\u0000${edge.sourceColumn}"]
                if (sourceId) mermaid.append("  ${sourceId} --> ${edge.destination}\n")
            }
        joinEdges.unique { Map<String, String> edge -> "${edge.sourceRelation}\u0000${edge.sourceColumn}\u0000${edge.targetRelation}\u0000${edge.targetColumn}" }
            .each { Map<String, String> edge ->
                String sourceId = sourceFieldIds["${edge.sourceRelation}\u0000${edge.sourceColumn}"]
                String targetId = sourceFieldIds["${edge.targetRelation}\u0000${edge.targetColumn}"]
                if (sourceId && targetId) {
                    String connector = edge.directional == 'true' ? "-->|${escape(edge.role)}|" : "---|${escape(edge.role)}|"
                    mermaid.append("  ${sourceId} ${connector} ${targetId}\n")
                }
            }
        constantEdges.unique { Map<String, String> edge -> "${edge.constant}\u0000${edge.target}" }
            .each { Map<String, String> edge ->
                int constantIndex = constants.toList().indexOf(edge.constant)
                if (constantIndex >= 0) mermaid.append("  ${constantId(constantIndex)} --> ${edge.target}\n")
        }

        List<String> unresolved = []
        outputs.eachWithIndex { Map<String, Object> output, int index ->
            if (!(output.unresolvedColumns ?: []).isEmpty() || output.wildcard as Boolean) {
                String outputName = output.name?.toString() ?: "output_${index + 1}"
                List<String> reasons = ((output.unresolvedColumns ?: []) as List<Map<String, String>>).collect { it.reason }.findAll { it }
                String reason = output.wildcard ? 'wildcard needs database metadata' : reasons.unique().join('; ')
                unresolved.add("${outputName}: ${reason ?: 'source mapping unresolved'}")
            }
        }
        if (unresolved) {
            String warningId = 'lineage_warning'
            String warningLines = unresolved.collect { String warning -> escape(warning) }.join('<br/>')
            mermaid.append("  ${warningId}[\"Known unresolved mappings:<br/>${warningLines}\"]\n")
            mermaid.append('  classDef warning fill:#fff4d6,stroke:#b7791f,color:#5f370e\n')
            mermaid.append("  class ${warningId} warning\n")
        }

        appendSchemaClasses(mermaid, schemaColours)
        relations.each { String relation ->
            String className = styleFor(relation, schemaColours).className
            fieldsByRelation[relation].each { String column ->
                String fieldId = sourceFieldIds["${relation}\u0000${column}"]
                if (fieldId) mermaid.append("  class ${fieldId} ${className}\n")
            }
        }
        String targetClass = styleFor(targetRelation, schemaColours).className
        outputs.eachWithIndex { Map<String, Object> output, int outputIndex ->
            mermaid.append("  class ${targetFieldId(outputIndex)} ${targetClass}\n")
        }
        mermaid.toString()
    }

    private static void appendSourceTable(StringBuilder mermaid, String relation, Integer sourceTableIndex,
                                          Map<String, LinkedHashSet<String>> fieldsByRelation,
                                          Map<String, String> sourceFieldIds, String indent = '  ',
                                          List<Map<String, Object>> scopedFilters = [],
                                          List<Map<String, Object>> scopedDerivations = []) {
        String tableId = "source_table_${sourceTableIndex}"
        mermaid.append("${indent}subgraph ${tableId}[\"${escape(relation)}\"]\n")
        List<String> columns = fieldsByRelation[relation]?.toList()?.sort() ?: []
        columns.eachWithIndex { String column, int columnIndex ->
            String fieldId = "source_field_${sourceTableIndex}_${columnIndex}"
            sourceFieldIds["${relation}\u0000${column}"] = fieldId
            mermaid.append("${indent}  ${fieldId}[\"${escape(column)}\"]\n")
        }
        scopedFilters.each { Map<String, Object> filter ->
            mermaid.append("${indent}  ${filter.id}[\"${escape(filter.label.toString())}\"]\n")
            appendFilterLiterals(mermaid, filter, "${indent}  ")
        }
        scopedDerivations.each { Map<String, Object> derivation ->
            mermaid.append("${indent}  ${derivation.id}[\"${escape(derivation.label.toString())}\"]\n")
            ((List<String>) derivation.constants).eachWithIndex { String literal, int literalIndex ->
                mermaid.append("${indent}  ${derivation.id}_literal_${literalIndex}[\"${escape(literal)}\"]\n")
            }
        }
        scopedFilters.each { Map<String, Object> filter ->
            ((List<Map<String, String>>) filter.columns).findAll { Map<String, String> column ->
                column.relation == relation
            }.each { Map<String, String> column ->
                String sourceId = sourceFieldIds["${relation}\u0000${column.column}"]
                if (sourceId) mermaid.append("${indent}  ${sourceId} --> ${filter.id}\n")
            }
            appendFilterLiteralEdges(mermaid, filter, "${indent}  ")
        }
        scopedDerivations.each { Map<String, Object> derivation ->
            ((List<Map<String, String>>) derivation.columns).findAll { Map<String, String> column ->
                column.relation == relation
            }.each { Map<String, String> column ->
                String sourceId = sourceFieldIds["${relation}\u0000${column.column}"]
                if (sourceId) mermaid.append("${indent}  ${sourceId} --> ${derivation.id}\n")
            }
            ((List<String>) derivation.constants).eachWithIndex { String literal, int literalIndex ->
                mermaid.append("${indent}  ${derivation.id}_literal_${literalIndex} --> ${derivation.id}\n")
            }
        }
        mermaid.append("${indent}end\n")
    }

    private static void appendFilterLiterals(StringBuilder mermaid, Map<String, Object> filter, String indent) {
        ((List<String>) filter.constants).eachWithIndex { String literal, int literalIndex ->
            mermaid.append("${indent}${filterLiteralId(filter, literalIndex)}[\"${escape(literal)}\"]\n")
        }
    }

    private static void appendFilterLiteralEdges(StringBuilder mermaid, Map<String, Object> filter, String indent) {
        ((List<String>) filter.constants).eachWithIndex { String literal, int literalIndex ->
            mermaid.append("${indent}${filterLiteralId(filter, literalIndex)} --> ${filter.id}\n")
        }
    }

    private static String filterLiteralId(Map<String, Object> filter, int literalIndex) {
        "${filter.id}_literal_${literalIndex}"
    }

    private static void appendSchemaClasses(StringBuilder mermaid, Map<String, Map<String, String>> schemaColours) {
        schemaColours.values().each { Map<String, String> style ->
            mermaid.append("  classDef ${style.className} fill:${style.fill},stroke:${style.stroke},color:${style.text}\n")
        }
    }

    private static Map<String, String> styleFor(String relation, Map<String, Map<String, String>> schemaColours) {
        schemaColours[schemaKey(relation)] ?: [className: 'schema_colour_default', fill: '#f3f4f6',
            stroke: '#6b7280', text: '#374151'] as Map<String, String>
    }

    private static String schemaKey(String relation) { schemaName(relation).toLowerCase(Locale.ROOT) }

    private static String schemaName(String relation) {
        List<String> parts = relation.split(/\./) as List<String>
        parts.size() > 1 ? parts[parts.size() - 2] : 'default'
    }

    private static Map<String, String> parseSourceColumn(String locator, List<String> relations) {
        String relation = relations.toList().sort { String left, String right -> right.length() <=> left.length() }
            .find { String candidate -> locator.startsWith(candidate + '.') }
        if (relation) return [relation: relation, column: locator.substring(relation.length() + 1)] as Map<String, String>
        int delimiter = locator.lastIndexOf('.')
        delimiter > 0 ? [relation: locator.substring(0, delimiter), column: locator.substring(delimiter + 1)] as Map<String, String> :
            [relation: '', column: locator] as Map<String, String>
    }

    private static String outputHint(Map<String, Object> output) {
        Collection<String> valueSources = (output.valueSourceColumns ?: output.sourceColumns ?: []) as Collection<String>
        Collection<String> valueDomain = (output.valueDomain ?: []) as Collection<String>
        if (valueDomain) return "value domain: ${valueDomain.join(', ')}"
        if (output.constants) return 'includes fixed value'
        if (valueSources.isEmpty()) return 'constant or no column input'
        if (valueSources.size() > 1) return 'derived from multiple inputs'
        ''
    }

    private static String targetFieldId(int outputIndex) { "target_field_${outputIndex}" }
    private static String mappingId(int outputIndex) { "output_mapping_${outputIndex}" }
    private static String passThroughId(int outputIndex) { "pass_through_${outputIndex}" }
    private static String constantId(int constantIndex) { "constant_${constantIndex}" }
    private static String lookupFilterId(int filterIndex) { "lookup_filter_${filterIndex}" }

    private static String transformationLabel(Map<String, Object> output, int outputIndex) {
        String label = output.name?.toString()?.trim() ?: "output_${outputIndex + 1}"
        if (!(output.sourceColumns ?: []) && ((output.valueDomain ?: []) || (output.constants ?: []))) {
            return "Fixed output: ${label}"
        }
        String operationLabel = output.componentRole == 'derivation' ? 'Derive' :
            output.componentRole ? output.componentRole.capitalize() : 'Transform'
        "${operationLabel}: ${label}"
    }

    private static boolean requiresTransformation(Map<String, Object> output) {
        if (output.componentRole == 'derivation') return true
        if (!((output.sourceColumns ?: []) as Collection) && !((output.constants ?: []) as Collection) &&
            !((output.valueDomain ?: []) as Collection).isEmpty()) return false
        output.expressionType != 'Column' || ((output.sourceColumns ?: []) as Collection).size() != 1 ||
            !((output.constants ?: []) as Collection).isEmpty() || !((output.valueDomain ?: []) as Collection).isEmpty()
    }

    private static String escape(String value) {
        value.replace('&', '&amp;').replace('"', '&quot;').replace('<', '&lt;').replace('>', '&gt;')
            .replace('\r', ' ').replace('\n', ' ')
    }

    private static String hex(Color colour) {
        String.format(Locale.ROOT, '#%02x%02x%02x', colour.red, colour.green, colour.blue)
    }
}

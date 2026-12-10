package org.maurodata.plugin.sql.database

import groovy.json.JsonOutput

import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/** Builds the shared Component/Item/ItemLink graph from SQL AST analysis facts. */
final class SQLQueryLineageModelBuilder {
    private static final String DATA_FLOW = 'DataFlow'
    private static final String HAS_REFINEMENT = 'has refinement'

    private SQLQueryLineageModelBuilder() {}

    static SQLQueryLineageModel build(Map<String, Object> analysis) {
        String targetRelation = analysis.targetRelation?.toString()
        List<String> sourceRelations = ((analysis.sourceRelations ?: []) as Collection).collect { it.toString() }.unique()
        SQLQueryLineageModel model = new SQLQueryLineageModel(
            warnings: ((analysis.warnings ?: []) as Collection).collect { it.toString() })

        Set<String> relationNames = new LinkedHashSet<>(sourceRelations)
        if (targetRelation) relationNames.add(targetRelation)
        relationNames.each { String relation ->
            model.relations.add(new SQLQueryLineageModel.RelationItem(
                path: relationPath(relation), name: relation, kind: 'DataClass'))
        }

        String targetName = targetRelation ?: 'query result'
        model.abstractComponent = component("DataFlow: ${targetName}", null)
        model.queryRefinement = component("Query detail: ${targetName}", model.abstractComponent.path)
        model.components.addAll([model.abstractComponent, model.queryRefinement])
        model.itemLinks.add(link(model.abstractComponent.path, model.queryRefinement.path, HAS_REFINEMENT,
            ['lineage.level': 'refinement']))

        sourceRelations.each { String source ->
            model.itemLinks.add(link(relationPath(source), model.abstractComponent.path, DATA_FLOW,
                ['lineage.level': 'abstract'], 'input'))
        }
        if (targetRelation) {
            model.itemLinks.add(link(model.abstractComponent.path, relationPath(targetRelation), DATA_FLOW,
                ['lineage.level': 'abstract'], 'output'))
        }

        addTableJoinLinks(model, copyMaps(analysis.joinMatches))
        addTableOutputLinks(model, targetRelation)
        addColumnRefinements(model, copyMaps(analysis.outputs), sourceRelations, targetRelation,
            copyMaps(analysis.joinMatches))
        addPredicateRefinements(model, copyMaps(analysis.predicates), sourceRelations)
        model
    }

    private static void addTableJoinLinks(SQLQueryLineageModel model, List<Map<String, Object>> joinMatches) {
        (joinMatches ?: []).each { Map<String, Object> match ->
            List<Map<String, String>> left = (match.leftColumns ?: []) as List<Map<String, String>>
            List<Map<String, String>> right = (match.rightColumns ?: []) as List<Map<String, String>>
            left.each { Map<String, String> leftColumn ->
                right.each { Map<String, String> rightColumn ->
                    String leftPath = relationPath(leftColumn.relation)
                    String rightPath = relationPath(rightColumn.relation)
                    if (leftPath != rightPath) {
                        model.itemLinks.add(link(leftPath, rightPath, DATA_FLOW, [
                            'lineage.leftColumn': columnPath(leftColumn.relation, leftColumn.column),
                            'lineage.rightColumn': columnPath(rightColumn.relation, rightColumn.column),
                            'lineage.leftRelation': leftColumn.relation,
                            'lineage.leftColumnName': leftColumn.column,
                            'lineage.rightRelation': rightColumn.relation,
                            'lineage.rightColumnName': rightColumn.column,
                            'lineage.predicate': match.predicate?.toString() ?: '',
                            'lineage.directional': (match.directional as Boolean)?.toString() ?: 'false'
                        ], 'join match'))
                    }
                }
            }
        }
    }

    private static void addTableOutputLinks(SQLQueryLineageModel model, String targetRelation) {
        if (!targetRelation) return
        String targetPath = relationPath(targetRelation)
        List<SQLQueryLineageModel.ItemLink> joinLinks = model.itemLinks.findAll { SQLQueryLineageModel.ItemLink link ->
            link.role == 'join match'
        }
        joinLinks.collect { SQLQueryLineageModel.ItemLink link -> link.targetPath }.unique().each { String relationPath ->
            if (relationPath && relationPath != targetPath) {
                SQLQueryLineageModel.ItemLink join = joinLinks.find { SQLQueryLineageModel.ItemLink link -> link.targetPath == relationPath }
                model.itemLinks.add(link(relationPath, targetPath, DATA_FLOW, [
                    'lineage.predicate': join?.metadata['lineage.predicate'] ?: ''
                ], 'contributes to'))
            }
        }
    }

    private static void addColumnRefinements(SQLQueryLineageModel model, List<Map<String, Object>> outputs,
                                              List<String> sourceRelations, String targetRelation,
                                              List<Map<String, Object>> joinMatches) {
        String primarySourceRelation = sourceRelations ? sourceRelations[0] : null
        Map<String, Integer> labelUse = [:].withDefault { 0 }
        outputs.eachWithIndex { Map<String, Object> output, int ordinal ->
            String outputLabel = output.name?.toString()?.trim() ?: "output_${ordinal + 1}"
            String uniqueOutputLabel = uniqueLabel(outputLabel, ordinal, labelUse)
            boolean transformed = requiresTransformation(output)
            SQLQueryLineageModel.Component operation = model.queryRefinement
            if (transformed) {
                operation = component("Derive: ${uniqueOutputLabel}", model.queryRefinement.path, 'derivation')
                model.components.add(operation)
                model.itemLinks.add(link(model.queryRefinement.path, operation.path, HAS_REFINEMENT,
                    ['lineage.level': 'refinement']))
                supportingRelation(output, sourceRelations, joinMatches, primarySourceRelation).each { String relation ->
                    model.itemLinks.add(link(relationPath(relation), operation.path, DATA_FLOW,
                        [:], 'supports'))
                }
            }

            SQLQueryLineageModel.ComponentItem outputPort = componentItem(operation,
                uniqueOutputLabel, 'output_port', null)
            List<String> sourceColumns = ((output.sourceColumns ?: []) as Collection).collect { it.toString() }.unique()
            sourceColumns.eachWithIndex { String locator, int inputIndex ->
                Map<String, String> reference = parseColumn(locator, sourceRelations)
                SQLQueryLineageModel.ComponentItem inputPort = componentItem(operation,
                    "${uniqueOutputLabel}_input_${inputIndex + 1}", 'input_port', null)
                model.itemLinks.add(link(columnPath(reference.relation, reference.column), inputPort.path,
                    DATA_FLOW, ['lineage.role': 'value_input']))
                model.itemLinks.add(link(inputPort.path, outputPort.path, DATA_FLOW,
                    expressionMetadata(output)))
            }

            ((output.constants ?: []) as Collection).eachWithIndex { Object literal, int literalIndex ->
                String value = literal?.toString() ?: 'null'
                SQLQueryLineageModel.ComponentItem literalItem = componentItem(operation,
                    "${uniqueOutputLabel}_literal_${literalIndex + 1}", 'literal', value)
                model.itemLinks.add(link(literalItem.path, outputPort.path, DATA_FLOW,
                    ['lineage.role': 'constant_input']))
            }

            Map<String, String> domainMetadata = [:]
            List<String> domain = ((output.valueDomain ?: []) as Collection).collect { it.toString() }.unique()
            if (domain) domainMetadata['lineage.valueDomain'] = JsonOutput.toJson(domain)
            List<Map<String, String>> unresolved = (output.unresolvedColumns ?: []) as List<Map<String, String>>
            if (unresolved) domainMetadata['lineage.unresolved'] = JsonOutput.toJson(unresolved)
            domainMetadata['lineage.ordinal'] = (ordinal + 1).toString()
            domainMetadata['lineage.expression'] = output.expression?.toString() ?: ''
            domainMetadata['lineage.expressionType'] = output.expressionType?.toString() ?: ''
            domainMetadata['lineage.wildcard'] = (output.wildcard as Boolean)?.toString() ?: 'false'
            if (output.wildcardQualifier != null) domainMetadata['lineage.wildcardQualifier'] = output.wildcardQualifier.toString()
            if (output.wildcardRelation != null) domainMetadata['lineage.wildcardRelation'] = output.wildcardRelation.toString()
            if (output.exclusions) domainMetadata['lineage.exclusions'] = JsonOutput.toJson(output.exclusions)
            String outputPath = columnPath(targetRelation, outputLabel)
            model.itemLinks.add(link(outputPort.path, outputPath, DATA_FLOW,
                domainMetadata + ['lineage.role': 'output']))
        }
    }

    /**
     * A joined relation that contributes multiple inputs to one derivation can
     * provide its context (for example, reference limits used to band a result).
     * Only choose an unambiguous joined relation; otherwise leave the operation
     * at query scope instead of guessing between sources.
     */
    private static List<String> supportingRelation(Map<String, Object> output, List<String> sourceRelations,
                                                   List<Map<String, Object>> joinMatches, String primaryRelation) {
        Map<String, Integer> inputCounts = [:].withDefault { 0 }
        ((output.sourceColumns ?: []) as Collection).collect { it.toString() }.unique().each { String locator ->
            Map<String, String> reference = parseColumn(locator, sourceRelations)
            if (reference.relation) inputCounts[reference.relation] = inputCounts[reference.relation] + 1
        }
        Set<String> joinedRelations = ((joinMatches ?: []) as List<Map<String, Object>>).collectMany { Map<String, Object> match ->
            ((match.leftColumns ?: []) as List<Map<String, String>>).collect { Map<String, String> column -> column.relation } +
                ((match.rightColumns ?: []) as List<Map<String, String>>).collect { Map<String, String> column -> column.relation }
        }.findAll { it } as Set<String>
        List<String> candidates = inputCounts.findAll { String relation, Integer count ->
            relation != primaryRelation && joinedRelations.contains(relation) && count > 1
        }.keySet().toList()
        candidates.size() == 1 ? candidates : []
    }

    private static void addPredicateRefinements(SQLQueryLineageModel model, List<Map<String, Object>> predicates,
                                                 List<String> sourceRelations) {
        predicates.eachWithIndex { Map<String, Object> predicate, int index ->
            String scope = predicate.scope?.toString() ?: 'FILTER'
            String expression = predicate.expression?.toString() ?: ''
            List<String> literals = ((predicate.constants ?: []) as Collection).collect { it?.toString() ?: 'null' }
            // Pure column-to-column join predicates are already represented by
            // the join-match ItemLink; retain JOIN predicates with constants as
            // scoped selections and WHERE/HAVING predicates as restrictions.
            if (scope == 'JOIN' && literals.isEmpty()) return
            String componentRole = scope == 'JOIN' ? 'selection' : 'restriction'
            List<String> columns = ((predicate.columns ?: []) as Collection).collect { it.toString() }
            SQLQueryLineageModel.Component filterComponent = component(
                predicateLabel(componentRole, expression, columns, literals), model.queryRefinement.path,
                componentRole, "predicate_${index + 1}")
            model.components.add(filterComponent)
            model.itemLinks.add(link(model.queryRefinement.path, filterComponent.path, HAS_REFINEMENT,
                ['lineage.level': 'refinement']))
            SQLQueryLineageModel.ComponentItem selection = componentItem(filterComponent,
                "selection_${index + 1}", 'selection', expression)
            Map<String, String> predicateMetadata = [
                'lineage.scope': scope,
                'lineage.expressionType': predicate.expressionType?.toString() ?: ''
            ]
            if (predicate.joinType != null) predicateMetadata['lineage.joinType'] = predicate.joinType.toString()
            Set<String> scopedRelations = new LinkedHashSet<>()
            columns.each { String locator ->
                Map<String, String> reference = parseColumn(locator, sourceRelations)
                if (reference.relation) scopedRelations.add(reference.relation)
                model.itemLinks.add(link(columnPath(reference.relation, reference.column), selection.path,
                    DATA_FLOW, predicateMetadata + ['lineage.role': 'filter_input']))
            }
            literals.eachWithIndex { String literal, int literalIndex ->
                SQLQueryLineageModel.ComponentItem literalItem = componentItem(filterComponent,
                    "selection_${index + 1}_literal_${literalIndex + 1}", 'literal', literal?.toString() ?: 'null')
                model.itemLinks.add(link(literalItem.path, selection.path, DATA_FLOW,
                    predicateMetadata + ['lineage.role': 'filter_literal']))
            }
            scopedRelations.each { String relation ->
                model.itemLinks.add(link(filterComponent.path, relationPath(relation), DATA_FLOW,
                    ['lineage.scope': scope], 'filters'))
            }
        }
    }

    private static String predicateLabel(String role, String expression, List<String> columns, List<String> literals) {
        if (role == 'selection' && columns.size() == 1 && literals.size() == 1) {
            String column = columns[0].tokenize('.').last()
            return "Lookup filter: ${column} = ${literals[0]}"
        }
        String labelRole = role == 'selection' ? 'Selection' : 'Restriction'
        "${labelRole}: ${expression ?: 'predicate'}"
    }

    private static Map<String, String> expressionMetadata(Map<String, Object> output) {
        Map<String, String> result = ['lineage.role': 'transformation']
        if (output.expression != null) result['lineage.expression'] = output.expression.toString()
        if (output.expressionType != null) result['lineage.expressionType'] = output.expressionType.toString()
        List<String> domain = ((output.valueDomain ?: []) as Collection).collect { it.toString() }.unique()
        if (domain) result['lineage.valueDomain'] = JsonOutput.toJson(domain)
        result
    }

    private static boolean requiresTransformation(Map<String, Object> output) {
        Collection sources = (output.sourceColumns ?: []) as Collection
        Collection constants = (output.constants ?: []) as Collection
        Collection domain = (output.valueDomain ?: []) as Collection
        if (!sources && !constants && domain) return false
        output.expressionType != 'Column' || sources.size() != 1 || constants || domain
    }

    private static SQLQueryLineageModel.Component component(String label, String refinesPath,
                                                            String role = '', String pathKey = null) {
        String path = "dcp:${encode(pathKey ?: label)}"
        new SQLQueryLineageModel.Component(path: path, label: label, role: role,
            refinesComponentPath: refinesPath)
    }

    private static SQLQueryLineageModel.ComponentItem componentItem(SQLQueryLineageModel.Component component,
                                                                     String label, String kind, String value) {
        SQLQueryLineageModel.ComponentItem item = new SQLQueryLineageModel.ComponentItem(
            path: "${component.path}/dci:${encode(label)}", label: label, kind: kind, value: value)
        component.items.add(item)
        item
    }

    private static SQLQueryLineageModel.ItemLink link(String source, String target, String type,
                                                       Map<String, String> metadata = [:], String role = '') {
        new SQLQueryLineageModel.ItemLink(type: type, role: role, sourcePath: source, targetPath: target,
            metadata: new LinkedHashMap<>(metadata ?: [:]))
    }

    private static String relationPath(String relation) {
        if (!relation) return 'dc:unknown'
        List<String> parts = relation.split(/\./) as List<String>
        if (parts.size() == 1) return "dc:main/dc:${encode(parts[0])}"
        "dc:${encode(parts[parts.size() - 2])}/dc:${encode(parts.last())}"
    }

    private static String columnPath(String relation, String column) {
        "${relationPath(relation)}/de:${encode(column ?: 'unknown')}"
    }

    private static Map<String, String> parseColumn(String locator, List<String> relations) {
        String relation = relations.sort { String left, String right -> right.length() <=> left.length() }
            .find { String candidate -> locator.startsWith(candidate + '.') }
        if (relation) return [relation: relation, column: locator.substring(relation.length() + 1)]
        int delimiter = locator.lastIndexOf('.')
        delimiter > 0 ? [relation: locator.substring(0, delimiter), column: locator.substring(delimiter + 1)] :
            [relation: '', column: locator]
    }

    private static String uniqueLabel(String label, int ordinal, Map<String, Integer> labelUse) {
        int count = labelUse[label.toLowerCase(Locale.ROOT)]
        labelUse[label.toLowerCase(Locale.ROOT)] = count + 1
        count == 0 ? label : "${label}_${ordinal + 1}"
    }

    private static String encode(String value) {
        URLEncoder.encode(value ?: '', StandardCharsets.UTF_8.name()).replace('+', '%20')
    }

    private static List<Map<String, Object>> copyMaps(Object maps) {
        ((maps ?: []) as Collection).collect { Object map ->
            new LinkedHashMap<String, Object>((Map<String, Object>) map)
        }
    }
}

package org.maurodata.plugin.sql.database

import groovy.json.JsonSlurper

import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Format-neutral lineage for one query. The graph follows the Mauro shape:
 * DataComponents are model-owned, refinements are ItemLinks between Components,
 * component-owned items are pathable ports/literals, and every ItemLink points
 * from its source path to its target item.
 */
final class SQLQueryLineageModel {
    List<String> warnings = []
    List<RelationItem> relations = []
    List<Component> components = []
    List<ItemLink> itemLinks = []
    Component abstractComponent
    Component queryRefinement

    /**
     * Projects the refinement graph onto the abstract component boundary for
     * visualisation. The projected column details are deliberately not stored
     * as ItemLinks on the abstract Component.
     */
    Map<String, Object> abstractProjection() {
        Map<String, String> relationByPath = relations.collectEntries { RelationItem relation ->
            [(relation.path): relation.name]
        }
        Set<String> inputRelationPaths = itemLinks.findAll { ItemLink link ->
            link.targetPath == abstractComponent?.path && link.role == 'input'
        }.collect { ItemLink link -> link.sourcePath } as Set<String>
        Set<String> outputRelationPaths = itemLinks.findAll { ItemLink link ->
            link.sourcePath == abstractComponent?.path && link.role == 'output'
        }.collect { ItemLink link -> link.targetPath } as Set<String>

        Set<String> refinementPaths = refinedComponentPaths()
        Set<String> refinementItemPaths = components.findAll { Component component ->
            refinementPaths.contains(component.path)
        }.collectMany { Component component -> component.items.collect { ComponentItem item -> item.path } } as Set<String>

        Map<String, LinkedHashSet<String>> inputColumns = [:].withDefault { new LinkedHashSet<String>() }
        itemLinks.each { ItemLink link ->
            if (refinementItemPaths.contains(link.targetPath)) {
                addBoundaryColumn(inputColumns, link.sourcePath, inputRelationPaths, relationByPath)
            }
            if (link.role == 'join match') {
                addBoundaryColumn(inputColumns, link.metadata['lineage.leftColumn'], inputRelationPaths, relationByPath)
                addBoundaryColumn(inputColumns, link.metadata['lineage.rightColumn'], inputRelationPaths, relationByPath)
            }
        }

        List<Map<String, Object>> inputs = inputRelationPaths.collect { String relationPath ->
            String relation = relationByPath[relationPath]
            [relation: relation, path: relationPath,
             columns: (inputColumns[relationPath] ?: new LinkedHashSet<String>()).toList()] as Map<String, Object>
        }.findAll { Map<String, Object> input -> input.relation }

        List<Map<String, Object>> outputs = itemLinks.findAll { ItemLink link ->
            refinementItemPaths.contains(link.sourcePath) && link.metadata['lineage.role'] == 'output' &&
                outputRelationPaths.any { String relationPath -> link.targetPath?.startsWith(relationPath + '/de:') }
        }.collect { ItemLink link ->
            String relationPath = outputRelationPaths.find { String candidate -> link.targetPath.startsWith(candidate + '/de:') }
            String encodedColumn = link.targetPath.substring((relationPath + '/de:').length())
            [relation: relationByPath[relationPath], path: relationPath,
             column: decode(encodedColumn), valueDomain: parseJsonList(link.metadata['lineage.valueDomain']),
             ordinal: (link.metadata['lineage.ordinal'] ?: '0') as Integer] as Map<String, Object>
        }.sort { Map<String, Object> left, Map<String, Object> right ->
            (left.ordinal as Integer) <=> (right.ordinal as Integer)
        }

        [inputs: inputs, outputs: outputs] as Map<String, Object>
    }

    private Set<String> refinedComponentPaths() {
        Set<String> paths = new LinkedHashSet<>()
        List<String> frontier = [abstractComponent?.path].findAll { it }
        while (frontier) {
            String parent = frontier.remove(0)
            itemLinks.findAll { ItemLink link -> link.type == 'has refinement' && link.sourcePath == parent }
                .each { ItemLink link ->
                    if (paths.add(link.targetPath)) frontier.add(link.targetPath)
                }
        }
        paths
    }

    private static void addBoundaryColumn(Map<String, LinkedHashSet<String>> columns, String columnPath,
                                          Set<String> inputRelationPaths, Map<String, String> relationByPath) {
        String relationPath = inputRelationPaths.find { String candidate -> columnPath?.startsWith(candidate + '/de:') }
        if (!relationPath || !relationByPath[relationPath]) return
        String encodedColumn = columnPath.substring((relationPath + '/de:').length())
        columns[relationPath].add(decode(encodedColumn))
    }

    Map<String, Object> analysisView() {
        Map<String, String> relationByPath = relations.collectEntries { RelationItem relation ->
            [(relation.path): relation.name]
        }
        List<String> graphSourceRelations = itemLinks.findAll { ItemLink link ->
            link.targetPath == abstractComponent?.path && link.role == 'input'
        }.collect { ItemLink link -> relationByPath[link.sourcePath] }.findAll { it }.unique()
        String graphTargetRelation = itemLinks.find { ItemLink link ->
            link.sourcePath == abstractComponent?.path && link.role == 'output' &&
                link.metadata['lineage.level'] == 'abstract'
        }?.with { ItemLink link -> relationByPath[link.targetPath] }

        Map<String, ComponentItem> itemsByPath = [:]
        Map<String, Component> componentByItemPath = [:]
        components.each { Component component ->
            component.items.each { ComponentItem item ->
                itemsByPath[item.path] = item
                componentByItemPath[item.path] = component
            }
        }
        List<Map<String, Object>> graphOutputs = []
        List<ItemLink> outputLinks = itemLinks.findAll { ItemLink link ->
            link.metadata['lineage.role'] == 'output' && itemsByPath.containsKey(link.sourcePath)
        }.sort { ItemLink link -> (link.metadata['lineage.ordinal'] ?: '0') as Integer }
        outputLinks.each { ItemLink outputLink ->
            ComponentItem outputPort = itemsByPath[outputLink.sourcePath]
            int ordinal = (outputLink.metadata['lineage.ordinal'] ?: '1') as Integer
            List<String> inputPortPaths = itemLinks.findAll { ItemLink link ->
                link.metadata['lineage.role'] == 'transformation' && link.targetPath == outputPort.path
            }.collect { ItemLink link -> link.sourcePath }
            List<String> sourceColumns = itemLinks.findAll { ItemLink link ->
                link.metadata['lineage.role'] == 'value_input' && inputPortPaths.contains(link.targetPath)
            }.collect { ItemLink link -> columnLocator(link.sourcePath, relationByPath) }.findAll { it }.unique()
            List<String> constants = itemLinks.findAll { ItemLink link ->
                link.metadata['lineage.role'] == 'constant_input' && link.targetPath == outputPort.path
            }.collect { ItemLink link -> itemsByPath[link.sourcePath]?.value }.findAll { it != null }
            graphOutputs.add([
                name: outputPort.label,
                componentRole: componentByItemPath[outputPort.path]?.role ?: '',
                contextRelations: itemLinks.findAll { ItemLink link ->
                    link.targetPath == componentByItemPath[outputPort.path]?.path && link.role == 'supports'
                }.collect { ItemLink link -> relationByPath[link.sourcePath] }.findAll { it }.unique(),
                expression: nullIfEmpty(outputLink.metadata['lineage.expression']),
                sourceColumns: sourceColumns,
                valueSourceColumns: sourceColumns,
                constants: constants.unique(),
                valueDomain: parseJsonList(outputLink.metadata['lineage.valueDomain']),
                expressionType: nullIfEmpty(outputLink.metadata['lineage.expressionType']),
                unresolvedColumns: parseJsonListOfMaps(outputLink.metadata['lineage.unresolved']),
                wildcard: outputLink.metadata['lineage.wildcard'] == 'true',
                wildcardQualifier: outputLink.metadata['lineage.wildcardQualifier'],
                wildcardRelation: outputLink.metadata['lineage.wildcardRelation'],
                exclusions: parseJsonList(outputLink.metadata['lineage.exclusions']),
                ordinal: ordinal
            ] as Map<String, Object>)
        }

        List<Map<String, Object>> graphJoinMatches = itemLinks.findAll { ItemLink link ->
            link.role == 'join match'
        }.collect { ItemLink link ->
            [leftColumns: [[relation: link.metadata['lineage.leftRelation'], column: link.metadata['lineage.leftColumnName']]],
             rightColumns: [[relation: link.metadata['lineage.rightRelation'], column: link.metadata['lineage.rightColumnName']]],
             directional: link.metadata['lineage.directional'] == 'true',
             predicate: link.metadata['lineage.predicate'], role: link.role] as Map<String, Object>
        }
        List<Map<String, Object>> graphPredicates = components.collectMany { Component component ->
            if (!(component.role in ['selection', 'restriction'])) return []
            component.items.findAll { ComponentItem item -> item.kind == 'selection' }.collect { ComponentItem selection ->
                List<ItemLink> inputLinks = itemLinks.findAll { ItemLink link ->
                    link.targetPath == selection.path && link.metadata['lineage.role'] in ['filter_input', 'filter_literal']
                }
                ItemLink firstInput = inputLinks ? inputLinks[0] : null
                List<String> scopedRelations = itemLinks.findAll { ItemLink link ->
                    link.sourcePath == component.path && link.role == 'filters'
                }.collect { ItemLink link -> relationByPath[link.targetPath] }.findAll { it }.unique()
                [scope: firstInput?.metadata['lineage.scope'] ?: 'JOIN', expression: selection.value,
                 label: component.label, role: component.role, scopedRelations: scopedRelations,
                 expressionType: nullIfEmpty(firstInput?.metadata['lineage.expressionType']),
                 columns: inputLinks.findAll { it.metadata['lineage.role'] == 'filter_input' }
                     .collect { columnLocator(it.sourcePath, relationByPath) }.findAll { it },
                 constants: inputLinks.findAll { it.metadata['lineage.role'] == 'filter_literal' }
                     .collect { itemsByPath[it.sourcePath]?.value }.findAll { it != null },
                 joinType: firstInput?.metadata['lineage.joinType'],
                 unresolvedColumns: []] as Map<String, Object>
            }
        }
        List<Map<String, String>> tableDependencies = graphSourceRelations.collect { String source ->
            [source: source, target: graphTargetRelation] as Map<String, String>
        }
        [targetRelation: graphTargetRelation, outputs: graphOutputs, sourceRelations: graphSourceRelations,
         tableDependencies: tableDependencies, joinMatches: graphJoinMatches, predicates: graphPredicates,
         warnings: warnings] as Map<String, Object>
    }

    private static String columnLocator(String path, Map<String, String> relationByPath) {
        String relationPath = relationByPath.keySet().find { String candidate -> path?.startsWith(candidate + '/de:') }
        if (!relationPath) return null
        String encodedColumn = path.substring((relationPath + '/de:').length())
        "${relationByPath[relationPath]}.${decode(encodedColumn)}"
    }

    private static List<String> parseJsonList(String json) {
        if (!json) return []
        Object parsed = new JsonSlurper().parseText(json)
        parsed instanceof Collection ? ((Collection) parsed).collect { it?.toString() } : []
    }

    private static List<Map<String, String>> parseJsonListOfMaps(String json) {
        if (!json) return []
        Object parsed = new JsonSlurper().parseText(json)
        parsed instanceof Collection ? ((Collection) parsed).collect { Map item ->
            item.collectEntries { key, value -> [(key.toString()): value?.toString()] }
        } : []
    }

    private static String decode(String value) {
        URLDecoder.decode(value ?: '', StandardCharsets.UTF_8.name())
    }

    private static String nullIfEmpty(String value) { value?.trim() ? value : null }

    static final class RelationItem {
        String path
        String name
        String kind
    }

    static final class Component {
        String path
        String label
        String type = 'DataFlow'
        String role = ''
        String refinesComponentPath
        List<ComponentItem> items = []
    }

    static final class ComponentItem {
        String path
        String label
        String kind
        String dataType
        String value
    }

    /** A target-owned directed link: sourcePath verbs targetPath. */
    static final class ItemLink {
        String type = 'DataFlow'
        String role = ''
        String sourcePath
        String targetPath
        Map<String, String> metadata = [:]
    }
}

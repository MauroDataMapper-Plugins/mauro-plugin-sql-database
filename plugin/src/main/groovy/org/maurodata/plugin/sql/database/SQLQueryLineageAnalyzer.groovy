package org.maurodata.plugin.sql.database

import net.sf.jsqlparser.expression.Expression
import net.sf.jsqlparser.expression.ExpressionVisitorAdapter
import net.sf.jsqlparser.expression.AnyComparisonExpression
import net.sf.jsqlparser.expression.BooleanValue
import net.sf.jsqlparser.expression.CaseExpression
import net.sf.jsqlparser.expression.DateValue
import net.sf.jsqlparser.expression.DateTimeLiteralExpression
import net.sf.jsqlparser.expression.DoubleValue
import net.sf.jsqlparser.expression.HexValue
import net.sf.jsqlparser.expression.LongValue
import net.sf.jsqlparser.expression.NullValue
import net.sf.jsqlparser.expression.StringValue
import net.sf.jsqlparser.expression.TimeValue
import net.sf.jsqlparser.expression.TimestampValue
import net.sf.jsqlparser.expression.WhenClause
import net.sf.jsqlparser.expression.operators.conditional.AndExpression
import net.sf.jsqlparser.expression.operators.relational.EqualsTo
import net.sf.jsqlparser.expression.operators.relational.ExistsExpression
import net.sf.jsqlparser.expression.operators.relational.InExpression
import net.sf.jsqlparser.schema.Column
import net.sf.jsqlparser.schema.Table
import net.sf.jsqlparser.statement.select.AllColumns
import net.sf.jsqlparser.statement.select.AllTableColumns
import net.sf.jsqlparser.statement.select.FromItem
import net.sf.jsqlparser.statement.select.Join
import net.sf.jsqlparser.statement.select.ParenthesedSelect
import net.sf.jsqlparser.statement.select.PlainSelect
import net.sf.jsqlparser.statement.select.Select
import net.sf.jsqlparser.statement.select.SelectItem
import net.sf.jsqlparser.statement.select.SetOperationList
import net.sf.jsqlparser.statement.select.WithItem

import java.sql.ResultSetMetaData

/**
 * Infers query-level source relationships from a parsed SELECT without changing
 * the catalogue model. Results are deliberately partial where SQL metadata is
 * required or a column cannot be assigned to one input relation.
 */
final class SQLQueryLineageAnalyzer {
    private SQLQueryLineageAnalyzer() {}

    static Map<String, Object> analyze(String sql, String targetRelation = null,
                                       boolean squareBracketIdentifiers = false) {
        Select select = SQLReadQueryValidator.validateSelect(sql, squareBracketIdentifiers)
        List<String> warnings = []
        List<Map<String, Object>> joinMatches = []
        List<Map<String, Object>> predicates = []
        List<Map<String, Object>> outputs = analyzeSelect(select, warnings, [:], joinMatches, predicates)
        LinkedHashSet<String> sourceRelations = new LinkedHashSet<>()
        collectRelations(select, sourceRelations, [:])
        collectNestedQueryRelations(select, sourceRelations, [:])
        List<Map<String, String>> tableDependencies = sourceRelations.collect { String source ->
            [source: source, target: targetRelation] as Map<String, String>
        }
        [targetRelation: targetRelation, outputs: outputs, sourceRelations: sourceRelations.toList(),
         tableDependencies: tableDependencies, joinMatches: uniqueJoinMatches(joinMatches), predicates: predicates,
         warnings: warnings.unique()] as Map<String, Object>
    }

    /**
     * Resolve wildcard projections using JDBC result metadata when a database
     * connection is available. Missing origin information remains a warning.
     */
    static Map<String, Object> resolveWildcards(Map<String, Object> analysis, ResultSetMetaData metadata) {
        if (metadata == null) return analysis
        List<Map<String, Object>> outputs = (List<Map<String, Object>>) analysis.outputs
        List<Map<String, Object>> wildcardOutputs = outputs.findAll { Map<String, Object> it -> it.wildcard as Boolean }
        if (!wildcardOutputs) return analysis

        if (wildcardOutputs.size() != 1) {
            ((List<String>) analysis.warnings).add('Multiple wildcard projections cannot yet be divided reliably using JDBC result metadata')
            analysis.warnings = ((List<String>) analysis.warnings).unique()
            return analysis
        }
        int wildcardIndex = outputs.findIndexOf { Map<String, Object> it -> it.wildcard as Boolean }
        int wildcardStart = wildcardIndex + 1
        int wildcardEnd = metadata.columnCount - (outputs.size() - wildcardIndex - 1)
        if (wildcardEnd < wildcardStart) {
            ((List<String>) analysis.warnings).add('JDBC result metadata did not match the static SELECT item count')
            analysis.warnings = ((List<String>) analysis.warnings).unique()
            return analysis
        }
        List<Map<String, Object>> expanded = []
        int jdbcIndex = 1
        outputs.eachWithIndex { Map<String, Object> output, int index ->
            if (index != wildcardIndex) {
                expanded.add(output)
                if (index < wildcardIndex) jdbcIndex++
                return
            }
            jdbcIndex = wildcardStart
            while (jdbcIndex <= wildcardEnd) {
                String label = metadata.getColumnLabel(jdbcIndex)
                if (!label?.trim()) label = metadata.getColumnName(jdbcIndex)
                String tableName = metadata.getTableName(jdbcIndex)
                String schemaName = metadata.getSchemaName(jdbcIndex)
                String catalogName = metadata.getCatalogName(jdbcIndex)
                String source = sourceName(catalogName, schemaName, tableName)
                if (!source?.trim()) source = output.wildcardRelation as String
                String sourceColumn = metadata.getColumnName(jdbcIndex)
                if (!sourceColumn?.trim()) sourceColumn = label
                List<String> sourceColumns = source && sourceColumn ? [source + '.' + sourceColumn] : []
                List<Map<String, String>> unresolved = sourceColumns ? [] : [[column: sourceColumn ?: label ?: "#${jdbcIndex}",
                    reason: 'JDBC metadata did not identify the source relation'] as Map<String, String>]
                expanded.add([name: label, expression: '*', sourceColumns: sourceColumns,
                              valueSourceColumns: sourceColumns,
                              unresolvedColumns: unresolved, wildcard: false, ordinal: jdbcIndex] as Map<String, Object>)
                jdbcIndex++
            }
        }
        analysis.outputs = expanded
        if (expanded.every { Map<String, Object> item -> !item.wildcard && ((List<Map<String, String>>) item.unresolvedColumns).isEmpty() }) {
            ((List<String>) analysis.warnings).removeAll { String warning -> warning.startsWith('Wildcard projection') }
        }
        analysis.warnings = ((List<String>) analysis.warnings).unique()
        analysis
    }

    private static List<Map<String, Object>> analyzeSelect(Select select, List<String> warnings,
                                                           Map<String, Map<String, Object>> inheritedCtes,
                                                           List<Map<String, Object>> joinMatches,
                                                           List<Map<String, Object>> predicates) {
        Map<String, Map<String, Object>> ctes = new LinkedHashMap<>(inheritedCtes)
        (select.withItemsList ?: []).each { WithItem<?> withItem ->
            String cteName = withItem.unquotedAliasName.toLowerCase(Locale.ROOT)
            if (withItem.recursive) ctes[cteName] = [outputs: [], sourceRelations: []] as Map<String, Object>
            List<Map<String, Object>> cteOutputs = analyzeSelect(withItem.select, warnings, ctes, joinMatches, predicates)
            if (withItem.withItemList) {
                withItem.withItemList.eachWithIndex { SelectItem<?> columnAlias, int index ->
                    if (index < cteOutputs.size()) cteOutputs[index].name = columnAlias.expression?.toString()
                }
            }
            ctes[cteName] = [outputs: cteOutputs,
                sourceRelations: collectSelectRelations(withItem.select, ctes)] as Map<String, Object>
            if (withItem.recursive) warnings.add("Recursive CTE '${withItem.unquotedAliasName}' may have unresolved recursive lineage")
        }
        if (select instanceof ParenthesedSelect) return analyzeSelect(((ParenthesedSelect) select).select, warnings, ctes, joinMatches, predicates)
        if (select instanceof SetOperationList) {
            List<Select> branches = ((SetOperationList) select).selects
            List<List<Map<String, Object>>> branchOutputs = branches.collect { Select branch -> analyzeSelect(branch, warnings, ctes, joinMatches, predicates) }
            if (!branchOutputs) return []
            List<Map<String, Object>> merged = []
            int maxOutputs = branchOutputs.collect { it.size() }.max() ?: 0
            for (int index = 0; index < maxOutputs; index++) {
                List<Map<String, Object>> items = branchOutputs.findAll { it.size() > index }.collect { it[index] }
                Map<String, Object> first = items ? new LinkedHashMap<String, Object>(items[0]) : [:]
                LinkedHashSet<String> sources = new LinkedHashSet<>(); LinkedHashSet<String> unresolved = new LinkedHashSet<>()
                items.each { Map<String, Object> item ->
                    sources.addAll((item.sourceColumns ?: []) as Collection<String>)
                    unresolved.addAll(((item.unresolvedColumns ?: []) as Collection<Map<String, String>>).collect { it.column })
                }
                first.sourceColumns = sources.toList()
                first.valueSourceColumns = sources.toList()
                first.constants = items.collectMany { Map<String, Object> item -> (item.constants ?: []) as Collection<String> }.unique()
                first.valueDomain = items.collectMany { Map<String, Object> item -> (item.valueDomain ?: []) as Collection<String> }.unique()
                first.unresolvedColumns = unresolved.collect { String column -> [column: column, reason: 'unresolved in at least one set-operation branch'] }
                first.wildcard = items.any { it.wildcard as Boolean }
                merged.add(first)
            }
            return merged
        }
        if (!(select instanceof PlainSelect)) {
            warnings.add("Unsupported SELECT form for static lineage: ${select.class.simpleName}")
            return []
        }

        PlainSelect plain = (PlainSelect) select
        LinkedHashMap<String, String> relationsByQualifier = new LinkedHashMap<>()
        LinkedHashSet<String> relations = new LinkedHashSet<>()
        Map<String, Map<String, Object>> derivedQueries = new LinkedHashMap<>()
        addFromItem(plain.fromItem, relationsByQualifier, relations, derivedQueries, ctes, warnings, joinMatches, predicates)
        (plain.joins ?: []).each { Join join -> addFromItem(join.fromItem, relationsByQualifier, relations, derivedQueries, ctes, warnings, joinMatches, predicates) }
        joinMatches.addAll(joinMatchesFor(plain.joins ?: [], relationsByQualifier, derivedQueries, ctes))
        Map<String, Set<String>> qualifiedEvidence = qualifiedEvidenceFor(plain, relationsByQualifier)

        (plain.joins ?: []).each { Join join ->
            (join.onExpressions ?: []).each { Expression expression ->
                splitConjunction(expression).each { Expression conjunct ->
                    predicates.add(predicateFor('JOIN', conjunct, relationsByQualifier, relations, derivedQueries, ctes, qualifiedEvidence,
                        join.toString().toUpperCase(Locale.ROOT).contains('LEFT') ? 'LEFT' :
                        (join.toString().toUpperCase(Locale.ROOT).contains('RIGHT') ? 'RIGHT' :
                        (join.toString().toUpperCase(Locale.ROOT).contains('FULL') ? 'FULL' : 'INNER'))))
                }
            }
        }
        if (plain.where) splitConjunction(plain.where).each { Expression expression -> predicates.add(predicateFor('WHERE', expression, relationsByQualifier, relations, derivedQueries, ctes, qualifiedEvidence, null)) }
        if (plain.having) splitConjunction(plain.having).each { Expression expression -> predicates.add(predicateFor('HAVING', expression, relationsByQualifier, relations, derivedQueries, ctes, qualifiedEvidence, null)) }
        if (plain.preWhere) splitConjunction(plain.preWhere).each { Expression expression -> predicates.add(predicateFor('PREWHERE', expression, relationsByQualifier, relations, derivedQueries, ctes, qualifiedEvidence, null)) }
        if (plain.qualify) splitConjunction(plain.qualify).each { Expression expression -> predicates.add(predicateFor('QUALIFY', expression, relationsByQualifier, relations, derivedQueries, ctes, qualifiedEvidence, null)) }

        List<Map<String, Object>> outputs = []
        (plain.selectItems ?: []).eachWithIndex { SelectItem<?> item, int index ->
            Object expression = item.expression
            String label = item.unquotedAliasName
            if (!label && expression instanceof Column) label = ((Column) expression).unquotedColumnName
            if (expression instanceof AllColumns || expression instanceof AllTableColumns) {
                List<String> excludes = expression instanceof AllColumns && ((AllColumns) expression).exceptColumns ?
                    ((AllColumns) expression).exceptColumns.collect { Column column -> column.unquotedColumnName } : []
                String qualifier = expression instanceof AllTableColumns ? ((AllTableColumns) expression).table.unquotedName : null
                String wildcardRelation = qualifier ? resolveRelation(qualifier, relationsByQualifier) : null
                if (wildcardRelation && (derivedQueries.containsKey(wildcardRelation.toLowerCase(Locale.ROOT)) ||
                    ctes.containsKey(wildcardRelation.toLowerCase(Locale.ROOT)))) wildcardRelation = null
                if (!wildcardRelation && !qualifier && relations.size() == 1) {
                    String candidate = relations.first()
                    if (!derivedQueries.containsKey(candidate.toLowerCase(Locale.ROOT)) && !ctes.containsKey(candidate.toLowerCase(Locale.ROOT))) {
                        wildcardRelation = candidate
                    }
                }
                String message = "Wildcard projection${qualifier ? " '${qualifier}.*'" : ''} requires database metadata for column lineage"
                if (excludes) message += " (excluding ${excludes.join(', ')})"
                warnings.add(message)
                outputs.add([name: label, expression: expression.toString(), sourceColumns: [], unresolvedColumns: [],
                             constants: [],
                             wildcard: true, wildcardQualifier: qualifier,
                             wildcardRelation: wildcardRelation,
                             exclusions: excludes, ordinal: index + 1] as Map<String, Object>)
                return
            }
            List<Column> outputColumns = []
            if (expression instanceof Expression) collectColumns((Expression) expression, outputColumns)
            List<String> expressionConstants = expression instanceof Expression ? collectConstants((Expression) expression) : []
            List<String> valueDomain = expression instanceof Expression ? collectOutputDomain((Expression) expression) : []
            List<String> constantInputs = new ArrayList<>(expressionConstants)
            valueDomain.each { String outputValue -> constantInputs.remove(outputValue) }
            LinkedHashSet<String> outputConstants = new LinkedHashSet<String>(constantInputs)
            LinkedHashSet<String> sourceColumns = new LinkedHashSet<>()
            List<Map<String, String>> unresolved = []
            outputColumns.each { Column column ->
                String columnName = column.unquotedColumnName
                String qualifier = column.unquotedTableName
                String relation
                if (qualifier) {
                    relation = resolveRelation(qualifier, relationsByQualifier) ?: qualifier
                } else if (relations.size() == 1) {
                    relation = relations.first()
                } else {
                    Set<String> evidence = qualifiedEvidence[columnName.toLowerCase(Locale.ROOT)]
                    relation = evidence.size() == 1 ? evidence.first() : null
                }
                if (relation) {
                    Map<String, Object> nested = derivedQueries[relation.toLowerCase(Locale.ROOT)] ?: ctes[relation.toLowerCase(Locale.ROOT)]
                    if (nested != null) {
                        Map<String, Object> nestedOutput = ((List<Map<String, Object>>) nested.outputs).find { Map<String, Object> candidate ->
                            candidate.name?.toString()?.equalsIgnoreCase(columnName)
                        }
                        if (nestedOutput == null) {
                            unresolved.add([column: columnName, reason: "nested relation '${relation}' has no matching output"] as Map<String, String>)
                        } else {
                            sourceColumns.addAll((nestedOutput.sourceColumns ?: []) as Collection<String>)
                            outputConstants.addAll((nestedOutput.constants ?: []) as Collection<String>)
                            valueDomain.addAll((nestedOutput.valueDomain ?: []) as Collection<String>)
                            unresolved.addAll((nestedOutput.unresolvedColumns ?: []) as Collection<Map<String, String>>)
                            if (nestedOutput.wildcard as Boolean) unresolved.add([column: columnName, reason: 'nested wildcard output has not been expanded'] as Map<String, String>)
                        }
                    } else sourceColumns.add(relation + '.' + columnName)
                }
                else unresolved.add([column: columnName, reason: 'no unique source relation can be inferred without database metadata'] as Map<String, String>)
            }
            if (expression instanceof Expression && !nestedSelects((Expression) expression).isEmpty()) {
                unresolved.add([column: 'subquery', reason: 'nested expression query lineage is not resolved in this scope'] as Map<String, String>)
            }
            List<String> valueSourceColumns = sourceColumns.toList()
            if (unresolved) {
                String details = unresolved.collect { Map<String, String> issue -> "${issue.column} (${issue.reason})" }.unique().join(', ')
                warnings.add("Output '${label ?: "#${index + 1}"}' has unresolved source column mapping(s): ${details}")
            }
            outputs.add([name: label, expression: expression?.toString(), sourceColumns: sourceColumns.toList(),
                         valueSourceColumns: valueSourceColumns,
                         constants: outputConstants.toList(), valueDomain: valueDomain.unique(),
                         expressionType: expression?.class?.simpleName,
                         unresolvedColumns: unresolved, wildcard: false,
                         ordinal: index + 1] as Map<String, Object>)
        }
        List<Expression> nestedExpressions = []
        (plain.selectItems ?: []).each { SelectItem<?> item -> if (item.expression instanceof Expression) nestedExpressions.add((Expression) item.expression) }
        if (plain.where) nestedExpressions.add(plain.where)
        if (plain.having) nestedExpressions.add(plain.having)
        (plain.joins ?: []).each { Join join -> nestedExpressions.addAll(join.onExpressions ?: []) }
        nestedExpressions.each { Expression expression ->
            nestedSelects(expression).each { Select nested -> analyzeSelect(nested, warnings, ctes, joinMatches, predicates) }
        }
        outputs
    }

    private static void collectColumns(Expression expression, List<Column> columns) {
        expression.accept(new ExpressionVisitorAdapter<Void>() {
            @Override
            <S> Void visit(Column column, S context) { columns.add(column); null }

            @Override
            <S> Void visit(ParenthesedSelect nested, S context) { null }
        }, null)
    }

    private static void addFromItem(FromItem item, Map<String, String> aliases, Set<String> relations,
                                    Map<String, Map<String, Object>> derivedQueries,
                                    Map<String, Map<String, Object>> ctes, List<String> warnings,
                                    List<Map<String, Object>> joinMatches,
                                    List<Map<String, Object>> predicates) {
        if (item instanceof Table) {
            Table table = (Table) item
            String relation = tableName(table)
            Map<String, Object> cte = ctes[table.unquotedName.toLowerCase(Locale.ROOT)]
            relations.add(cte == null ? relation : table.unquotedName)
            String qualifier = table.alias?.unquotedName ?: table.unquotedName
            aliases[qualifier.toLowerCase(Locale.ROOT)] = relation
            aliases[table.unquotedName.toLowerCase(Locale.ROOT)] = relation
        } else if (item instanceof ParenthesedSelect) {
            String alias = item.alias?.unquotedName
            if (alias) {
                aliases[alias.toLowerCase(Locale.ROOT)] = alias
                relations.add(alias)
                derivedQueries[alias.toLowerCase(Locale.ROOT)] = [outputs: analyzeSelect(item.select, warnings, ctes, joinMatches, predicates)] as Map<String, Object>
            }
        } else if (item != null) {
            String alias = item.alias?.unquotedName
            if (alias) {
                aliases[alias.toLowerCase(Locale.ROOT)] = alias
                relations.add(alias)
            }
            warnings.add("Unsupported relation source for static lineage: ${item.class.simpleName}")
        }
    }

    private static String resolveRelation(String qualifier, Map<String, String> aliases) {
        aliases[qualifier.toLowerCase(Locale.ROOT)]
    }

    /** Captures join-key matches independently from value-to-output lineage. */
    private static List<Map<String, Object>> joinMatchesFor(List<Join> joins,
                                                            Map<String, String> aliases,
                                                            Map<String, Map<String, Object>> derivedQueries,
                                                            Map<String, Map<String, Object>> ctes) {
        List<Map<String, Object>> result = []
        joins.each { Join join ->
            String joinedRelation = relationForJoinItem(join.fromItem, aliases)
            (join.onExpressions ?: []).each { Expression expression ->
                splitConjunction(expression).each { Expression conjunct ->
                    if (!(conjunct instanceof EqualsTo)) return
                    EqualsTo equality = (EqualsTo) conjunct
                    List<Map<String, String>> leftColumns = resolveJoinColumns(equality.leftExpression, aliases, derivedQueries, ctes)
                    List<Map<String, String>> rightColumns = resolveJoinColumns(equality.rightExpression, aliases, derivedQueries, ctes)
                    if (!leftColumns || !rightColumns) return
                    Set<String> leftReferences = leftColumns.collect { "${it.relation}.${it.column}" } as Set<String>
                    Set<String> rightReferences = rightColumns.collect { "${it.relation}.${it.column}" } as Set<String>
                    if (leftReferences.intersect(rightReferences).isEmpty()) {
                        boolean leftIsJoined = joinedRelation && leftColumns.any { Map<String, String> column -> column.relation == joinedRelation }
                        boolean rightIsJoined = joinedRelation && rightColumns.any { Map<String, String> column -> column.relation == joinedRelation }
                        List<Map<String, String>> sourceColumns = leftIsJoined && !rightIsJoined ? rightColumns : leftColumns
                        List<Map<String, String>> joinedColumns = leftIsJoined && !rightIsJoined ? leftColumns : rightColumns
                        result.add([leftColumns: sourceColumns, rightColumns: joinedColumns,
                                    directional: leftIsJoined != rightIsJoined,
                                    predicate: conjunct.toString()] as Map<String, Object>)
                    }
                }
            }
        }
        result
    }

    private static String relationForJoinItem(FromItem item, Map<String, String> aliases) {
        if (item instanceof Table) {
            Table table = (Table) item
            String qualifier = table.alias?.unquotedName ?: table.unquotedName
            return resolveRelation(qualifier, aliases) ?: tableName(table)
        }
        String alias = item?.alias?.unquotedName
        alias ? (resolveRelation(alias, aliases) ?: alias) : null
    }

    private static List<Map<String, String>> resolveJoinColumns(Expression expression,
                                                                Map<String, String> aliases,
                                                                Map<String, Map<String, Object>> derivedQueries,
                                                                Map<String, Map<String, Object>> ctes) {
        List<Column> columns = []
        collectColumns(expression, columns)
        LinkedHashSet<String> resolved = new LinkedHashSet<>()
        columns.each { Column column ->
            String qualifier = column.unquotedTableName
            if (!qualifier) return
            String relation = resolveRelation(qualifier, aliases) ?: qualifier
            Map<String, Object> nested = derivedQueries[relation.toLowerCase(Locale.ROOT)] ?: ctes[relation.toLowerCase(Locale.ROOT)]
            if (nested == null) {
                resolved.add(relation + '.' + column.unquotedColumnName)
            } else {
                Map<String, Object> nestedOutput = ((List<Map<String, Object>>) (nested.outputs ?: [])).find { Map<String, Object> candidate ->
                    candidate.name?.toString()?.equalsIgnoreCase(column.unquotedColumnName)
                }
                resolved.addAll((nestedOutput?.sourceColumns ?: []) as Collection<String>)
            }
        }
        resolved.collect { String locator ->
            int delimiter = locator.lastIndexOf('.')
            [relation: locator.substring(0, delimiter), column: locator.substring(delimiter + 1)] as Map<String, String>
        }
    }

    private static Map<String, Object> predicateFor(String scope, Expression expression,
                                                    Map<String, String> aliases, Set<String> relations,
                                                    Map<String, Map<String, Object>> derivedQueries,
                                                    Map<String, Map<String, Object>> ctes,
                                                    Map<String, Set<String>> qualifiedEvidence, String joinType) {
        List<Column> columns = []
        collectColumns(expression, columns)
        LinkedHashSet<String> resolved = new LinkedHashSet<>()
        List<Map<String, String>> unresolved = []
        columns.each { Column column ->
            String qualifier = column.unquotedTableName
            String relation = qualifier ? (resolveRelation(qualifier, aliases) ?: qualifier) :
                (relations.size() == 1 ? relations.first() :
                    (qualifiedEvidence[column.unquotedColumnName.toLowerCase(Locale.ROOT)]?.size() == 1 ?
                        qualifiedEvidence[column.unquotedColumnName.toLowerCase(Locale.ROOT)].first() : null))
            if (!relation) {
                unresolved.add([column: column.unquotedColumnName, reason: 'no unique source relation can be inferred without database metadata'] as Map<String, String>)
                return
            }
            Map<String, Object> nested = derivedQueries[relation.toLowerCase(Locale.ROOT)] ?: ctes[relation.toLowerCase(Locale.ROOT)]
            if (nested == null) {
                resolved.add(relation + '.' + column.unquotedColumnName)
            } else {
                Map<String, Object> nestedOutput = ((List<Map<String, Object>>) (nested.outputs ?: [])).find { Map<String, Object> candidate ->
                    candidate.name?.toString()?.equalsIgnoreCase(column.unquotedColumnName)
                }
                resolved.addAll((nestedOutput?.sourceColumns ?: []) as Collection<String>)
                if (nestedOutput == null) unresolved.add([column: column.unquotedColumnName,
                    reason: "nested relation '${relation}' has no matching output"] as Map<String, String>)
            }
        }
        Map<String, Object> result = [scope: scope, operation: scope == 'JOIN' ? 'match rows' : 'filter rows',
            columns: resolved.toList(), constants: collectConstants(expression),
            expressionType: expression.class.simpleName, expression: expression.toString(),
            unresolvedColumns: unresolved] as Map<String, Object>
        if (joinType) result.joinType = joinType
        result
    }

    private static Map<String, Set<String>> qualifiedEvidenceFor(PlainSelect plain, Map<String, String> relationsByQualifier) {
        List<Column> scopeColumns = []
        (plain.selectItems ?: []).each { SelectItem<?> item ->
            if (item.expression instanceof Expression) collectColumns((Expression) item.expression, scopeColumns)
        }
        if (plain.where) collectColumns(plain.where, scopeColumns)
        if (plain.having) collectColumns(plain.having, scopeColumns)
        (plain.joins ?: []).each { Join join ->
            join.onExpressions?.each { Expression expression -> collectColumns(expression, scopeColumns) }
        }
        plain.groupBy?.groupByExpressionList?.each { Expression expression -> collectColumns(expression, scopeColumns) }
        plain.orderByElements?.each { it.expression instanceof Expression ? collectColumns((Expression) it.expression, scopeColumns) : null }
        if (plain.preWhere) collectColumns(plain.preWhere, scopeColumns)
        if (plain.qualify) collectColumns(plain.qualify, scopeColumns)

        Map<String, Set<String>> evidence = [:].withDefault { new LinkedHashSet<String>() }
        scopeColumns.each { Column column ->
            String qualifier = column.unquotedTableName
            if (qualifier) {
                String resolvedRelation = resolveRelation(qualifier, relationsByQualifier)
                evidence[column.unquotedColumnName.toLowerCase(Locale.ROOT)].add(resolvedRelation ?: qualifier)
            }
        }
        evidence
    }

    private static List<String> collectConstants(Expression expression) {
        List<String> constants = []
        expression.accept(new ExpressionVisitorAdapter<Void>() {
            @Override <S> Void visit(StringValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(LongValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(DoubleValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(DateValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(TimeValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(TimestampValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(BooleanValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(NullValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(HexValue value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(DateTimeLiteralExpression value, S context) { constants.add(value.toString()); null }
            @Override <S> Void visit(ParenthesedSelect nested, S context) { null }
        }, null)
        constants
    }

    /** Values returned by CASE branches describe the output domain, not derivation inputs. */
    private static List<String> collectOutputDomain(Expression expression) {
        if (expression instanceof CaseExpression) {
            CaseExpression caseExpression = (CaseExpression) expression
            List<String> values = []
            (caseExpression.whenClauses ?: []).each { WhenClause whenClause ->
                values.addAll(outputBranchValues(whenClause.thenExpression))
            }
            values.addAll(outputBranchValues(caseExpression.elseExpression))
            return values.unique()
        }
        isLiteral(expression) ? [expression.toString()] : []
    }

    private static List<String> outputBranchValues(Expression expression) {
        if (expression instanceof CaseExpression) return collectOutputDomain(expression)
        isLiteral(expression) ? [expression.toString()] : []
    }

    private static boolean isLiteral(Expression expression) {
        expression instanceof StringValue || expression instanceof LongValue || expression instanceof DoubleValue ||
            expression instanceof DateValue || expression instanceof DateTimeLiteralExpression ||
            expression instanceof TimeValue || expression instanceof TimestampValue ||
            expression instanceof BooleanValue || expression instanceof NullValue || expression instanceof HexValue
    }

    private static List<Map<String, Object>> uniqueJoinMatches(List<Map<String, Object>> joinMatches) {
        joinMatches.unique { Map<String, Object> match ->
            String left = ((List<Map<String, String>>) match.leftColumns).collect { "${it.relation}.${it.column}" }.join(',')
            String right = ((List<Map<String, String>>) match.rightColumns).collect { "${it.relation}.${it.column}" }.join(',')
            [left, right].sort().join('=')
        }
    }

    private static List<Expression> splitConjunction(Expression expression) {
        if (expression instanceof AndExpression) {
            AndExpression andExpression = (AndExpression) expression
            return splitConjunction(andExpression.leftExpression) + splitConjunction(andExpression.rightExpression)
        }
        [expression]
    }

    private static String tableName(Table table) {
        [table.unquotedCatalogName, table.unquotedSchemaName, table.unquotedName].findAll { it }.join('.')
    }

    private static void collectRelations(Select select, Set<String> relations, Map<String, Map<String, Object>> inheritedCtes) {
        Map<String, Map<String, Object>> ctes = new LinkedHashMap<>(inheritedCtes)
        (select.withItemsList ?: []).each { WithItem<?> withItem ->
            String cteName = withItem.unquotedAliasName.toLowerCase(Locale.ROOT)
            if (withItem.recursive) ctes[cteName] = [outputs: [], sourceRelations: []] as Map<String, Object>
            ctes[cteName] = [outputs: [], sourceRelations: collectSelectRelations(withItem.select, ctes)] as Map<String, Object>
        }
        if (select instanceof ParenthesedSelect) {
            collectRelations(((ParenthesedSelect) select).select, relations, ctes)
        } else if (select instanceof PlainSelect) {
            PlainSelect plain = (PlainSelect) select
            collectRelationItem(plain.fromItem, relations, ctes)
            (plain.joins ?: []).each { Join join -> collectRelationItem(join.fromItem, relations, ctes) }
        } else if (select instanceof SetOperationList) {
            ((SetOperationList) select).selects.each { Select branch -> collectRelations(branch, relations, ctes) }
        }
    }

    private static List<String> collectSelectRelations(Select select, Map<String, Map<String, Object>> ctes) {
        LinkedHashSet<String> relations = new LinkedHashSet<>()
        collectRelations(select, relations, ctes)
        relations.toList()
    }

    private static void collectRelationItem(FromItem item, Set<String> relations, Map<String, Map<String, Object>> ctes) {
        if (item instanceof Table) {
            Table table = (Table) item
            Map<String, Object> cte = ctes[table.unquotedName.toLowerCase(Locale.ROOT)]
            if (cte != null) relations.addAll((cte.sourceRelations ?: []) as Collection<String>)
            else relations.add(tableName(table))
        } else if (item instanceof ParenthesedSelect) collectRelations(((ParenthesedSelect) item).select, relations, ctes)
    }

    private static List<Select> nestedSelects(Expression expression) {
        LinkedHashSet<Select> found = new LinkedHashSet<>()
        expression.accept(new ExpressionVisitorAdapter<Void>() {
            @Override
            <S> Void visit(ExistsExpression exists, S context) {
                if (exists.rightExpression instanceof ParenthesedSelect) found.add(((ParenthesedSelect) exists.rightExpression).select)
                super.visit(exists, context)
            }

            @Override
            <S> Void visit(InExpression inExpression, S context) {
                if (inExpression.rightExpression instanceof ParenthesedSelect) found.add(((ParenthesedSelect) inExpression.rightExpression).select)
                super.visit(inExpression, context)
            }

            @Override
            <S> Void visit(AnyComparisonExpression anyComparison, S context) {
                if (anyComparison.select != null) found.add(anyComparison.select)
                null
            }

            @Override
            <S> Void visit(ParenthesedSelect nested, S context) { found.add(nested.select); null }
        }, null)
        found.toList()
    }

    private static void collectNestedQueryRelations(Select select, Set<String> relations,
                                                    Map<String, Map<String, Object>> inheritedCtes) {
        Map<String, Map<String, Object>> ctes = new LinkedHashMap<>(inheritedCtes)
        (select.withItemsList ?: []).each { WithItem<?> withItem ->
            String cteName = withItem.unquotedAliasName.toLowerCase(Locale.ROOT)
            if (withItem.recursive) ctes[cteName] = [outputs: [], sourceRelations: []] as Map<String, Object>
            ctes[cteName] = [outputs: [], sourceRelations: collectSelectRelations(withItem.select, ctes)] as Map<String, Object>
        }
        if (select instanceof ParenthesedSelect) {
            collectNestedQueryRelations(((ParenthesedSelect) select).select, relations, ctes)
        } else if (select instanceof SetOperationList) {
            ((SetOperationList) select).selects.each { Select branch -> collectNestedQueryRelations(branch, relations, ctes) }
        } else if (select instanceof PlainSelect) {
            PlainSelect plain = (PlainSelect) select
            List<Expression> expressions = []
            (plain.selectItems ?: []).each { SelectItem<?> item -> if (item.expression instanceof Expression) expressions.add((Expression) item.expression) }
            if (plain.where) expressions.add(plain.where)
            if (plain.having) expressions.add(plain.having)
            (plain.joins ?: []).each { Join join -> expressions.addAll(join.onExpressions ?: []) }
            expressions.each { Expression expression ->
                nestedSelects(expression).each { Select nested ->
                    SQLQueryLineageAnalyzer.collectRelations(nested, relations, ctes)
                    SQLQueryLineageAnalyzer.collectNestedQueryRelations(nested, relations, ctes)
                }
            }
        }
    }

    private static String sourceName(String catalog, String schema, String table) {
        [catalog, schema, table].findAll { it?.trim() }.join('.')
    }
}

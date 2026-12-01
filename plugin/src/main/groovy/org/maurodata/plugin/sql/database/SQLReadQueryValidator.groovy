package org.maurodata.plugin.sql.database

import groovy.transform.CompileStatic
import net.sf.jsqlparser.parser.CCJSqlParserUtil
import net.sf.jsqlparser.statement.Statement
import net.sf.jsqlparser.statement.ParenthesedStatement
import net.sf.jsqlparser.statement.delete.ParenthesedDelete
import net.sf.jsqlparser.statement.insert.ParenthesedInsert
import net.sf.jsqlparser.statement.select.PlainSelect
import net.sf.jsqlparser.statement.select.ParenthesedSelect
import net.sf.jsqlparser.statement.select.Select
import net.sf.jsqlparser.statement.select.SetOperationList
import net.sf.jsqlparser.statement.select.WithItem
import net.sf.jsqlparser.statement.update.ParenthesedUpdate

/** Parses and restricts caller-provided lookup SQL to one read query. */
@CompileStatic
final class SQLReadQueryValidator {
    private SQLReadQueryValidator() {}

    static String validate(String sql, boolean squareBracketIdentifiers = false) {
        if (!sql?.trim()) throw invalid('query is empty')

        List<Statement> statements
        try {
            if (squareBracketIdentifiers) {
                statements = CCJSqlParserUtil.parseStatements(sql, parser -> parser.withSquareBracketQuotation(true)).statements
            } else {
                statements = CCJSqlParserUtil.parseStatements(sql).statements
            }
        } catch (Exception exception) {
            throw new IllegalArgumentException("Invalid lookup query: ${exception.message}", exception)
        }

        if (statements.size() != 1 || !(statements[0] instanceof Select)) {
            throw invalid('exactly one SELECT or WITH query is required')
        }

        Select select = (Select) statements[0]
        if (!isSafeSelect(select)) throw invalid('data-changing, locking, or SELECT INTO clauses are not allowed')

        // Re-render the parsed statement so trailing comments or separators cannot escape the derived table.
        select.toString()
    }

    private static boolean isSafeSelect(Select select) {
        if (select.forMode != null) return false

        if (select instanceof ParenthesedSelect) {
            if (!isSafeSelect(((ParenthesedSelect) select).select)) return false
        } else if (select instanceof PlainSelect) {
            PlainSelect plainSelect = (PlainSelect) select
            if (plainSelect.intoTables || plainSelect.intoTempTable || plainSelect.mySqlSelectIntoClause) return false
        } else if (select instanceof SetOperationList) {
            for (Select child : ((SetOperationList) select).selects) {
                if (!isSafeSelect(child)) return false
            }
        }

        List<WithItem<?>> withItems = select.withItemsList
        if (withItems != null) {
            for (WithItem<?> withItem : withItems) {
                ParenthesedStatement statement = withItem.parenthesedStatement
                if (statement != null && !(statement instanceof ParenthesedSelect)) return false
                if (statement instanceof ParenthesedSelect && !isSafeSelect((ParenthesedSelect) statement)) return false
            }
        }
        true
    }

    private static IllegalArgumentException invalid(String reason) {
        new IllegalArgumentException("Lookup SQL must be a single parsed SELECT or WITH query: ${reason}")
    }
}

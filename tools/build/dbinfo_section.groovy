// BEGIN included '3_database_info.groovy'

// Imports for '3_database_info.groovy'
import com.liferay.portal.kernel.dao.db.DB
import com.liferay.portal.kernel.dao.db.DBManagerUtil
import com.liferay.portal.kernel.dao.db.DBType
import com.liferay.portal.kernel.dao.jdbc.DataAccess
import java.sql.Connection
import java.sql.DatabaseMetaData
import java.sql.ResultSet

// Wrapper function for '3_database_info.groovy'
def invoke__3_database_info_groovy(Map<String, Object> uasContext) {

    try {
        // Rows of every table, read-only. Each count has its own statement (always closed) and a timeout, so one
        // very large or locked table cannot block the report; tables that cannot be counted are listed separately.
        int queryTimeoutSeconds = (uasContext['tableCountTimeoutSeconds'] ?: 120) as int

        Connection connection = null
        ResultSet rs = null

        try {
            DB db = DBManagerUtil.getDB()
            DBType dbType = db.getDBType()

            connection = uasProtectConnection(DataAccess.getConnection())

            DatabaseMetaData metadata = connection.getMetaData()

            String catalog = connection.getCatalog()
            String schema = null

            if ((catalog == null) && (dbType.equals(DBType.ORACLE))) {
                catalog = metadata.getUserName()
                schema = catalog
            }

            rs = metadata.getTables(catalog, schema, "%", null)

            def tableNames = []
            while (rs.next()) {
                String tableType = rs.getString("TABLE_TYPE")
                if ("TABLE".equals(tableType) || "BASE TABLE".equals(tableType)) {
                    tableNames << rs.getString("TABLE_NAME")
                }
            }

            def tables = []
            def unreadable = []

            // Row estimates from the database statistics (no table scan). Tables with at least exactLimit estimated
            // rows are not counted with count(*), which can take minutes on tables with tens of millions of rows and
            // made the run time out; their estimate is reported instead. After budgetSeconds of exact counting, the
            // remaining tables also use their estimate (when there is one).
            long exactLimit = (uasContext['tableCountExactLimit'] ?: 1000000L) as long
            long budgetMillis = ((uasContext['tableCountBudgetSeconds'] ?: 120) as long) * 1000L
            def estimates = [:]
            try {
                estimates = uasQueryRowEstimates(connection)
            } catch (Throwable ignored) {
            }
            def estimated = []
            long countingStart = System.currentTimeMillis()

            tableNames.each { String tableName ->
                Long estimate = estimates[tableName.toLowerCase()]
                if (estimate != null && (estimate >= exactLimit || System.currentTimeMillis() - countingStart > budgetMillis)) {
                    tables << [name: tableName, rows: estimate]
                    estimated << tableName
                    return
                }
                // not safe to count (low memory, time limit or stopped): the estimate if there is one, otherwise not counted
                String skip = uasSafetyCheck(true)
                if (skip != null) {
                    uasSafetySkipped(skip, 'exact row counts of data_tables_info', true)
                    if (estimate != null) {
                        tables << [name: tableName, rows: estimate]
                        estimated << tableName
                    } else {
                        unreadable << "${tableName}: not counted to protect the server (${uasSafetyReason(skip)})"
                    }
                    return
                }
                def statement = null
                ResultSet countResult = null
                try {
                    statement = connection.createStatement()
                    try {
                        statement.setQueryTimeout(queryTimeoutSeconds)
                    } catch (Throwable ignored) {
                    }
                    countResult = statement.executeQuery("select count(*) from " + tableName)
                    if (countResult.next()) {
                        tables << [name: tableName, rows: countResult.getLong(1)]
                    }
                } catch (Throwable t) {
                    unreadable << "${tableName}: ${t.class.simpleName}${t.message ? ' - ' + t.message.readLines().find() : ''}"
                } finally {
                    DataAccess.cleanUp(statement, countResult)
                }
            }

            // Same order as before: most rows first, then by name
            tables.sort { a, b -> a.rows == b.rows ? a.name <=> b.name : b.rows <=> a.rows }

            def tableDetails = new StringBuilder("tableName, rowsCount\n")
            tables.each { tableDetails.append("${it.name}, ${it.rows}\n") }

            println UASUtils.toCSVLine('data_tables_count', "${tables.size()}", "")
            println UASUtils.toCSVLine('data_tables_info', "", "${tableDetails.toString()}")
            println UASUtils.toCSVLine('data_tables_unreadable_count', unreadable.size(),
                    "Tables that could not be counted (query timeout ${queryTimeoutSeconds}s, error, or not counted to protect the server):\n${unreadable.collect { " - ${it}" }.join('\n')}")
            def estimatedCounts = [:]
            try {
                estimatedCounts.putAll(_uasEstimatedCounts)
            } catch (Throwable ignored) {
            }
            println UASUtils.toCSVLine('data_tables_estimated_count', estimated.size(),
                    "Tables with ${exactLimit} or more rows: row count estimated from the database statistics instead of count(*), so that very large tables cannot make the run time out" +
                            (estimatedCounts ? " (the data_* counts of the tables ${estimatedCounts.keySet().join(', ')} use the same estimates)" : '') +
                            ":\n${estimated.collect { " - ${it}" }.join('\n')}")
        }
        finally {
            DataAccess.cleanUp(connection, null, rs)
        }

        println ""
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '3_database_info.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')

        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__3_database_info_groovy()

// the function 'invoke__3_database_info_groovy' will be invoked at the very end of the '@@FILE_NAME@@'
// invoke__3_database_info_groovy([ debug: false ])
// END included '3_database_info.groovy'

"""Large installations (idempotent): row estimates from the database statistics, the background option
(UAS_RUN_IN_BACKGROUND) and, for the EE 6.x scripts, estimated row counts of very large tables.

usage: scale.py <file> ...

- Adds uasQueryRowEstimates(connection): table name (lower case) -> estimated rows, read from the database
  statistics (PostgreSQL, MySQL / MariaDB, SQL Server, Oracle, DB2) without scanning any table.
- Adds the UAS_RUN_IN_BACKGROUND option at the top and wraps the report run, so that it can run in a background
  thread of the server when a proxy / load balancer in front of Liferay cuts off the Script console request.
- EE 6.x: tables with 1 million or more estimated rows are not counted with count(*) (see dbinfo_section.groovy
  for 7.x).
"""
import sys

ANCHOR = "// invoke the topic scripts' wrapper functions"
FOOTER_IMPORTS = 'import groovy.time.TimeCategory \nimport groovy.time.TimeDuration\n'
FOOTER_END = '// END common/_combined-footer.groovy'
WRAP_START = '// BEGIN report run (UAS_RUN_IN_BACKGROUND)\ndef uasRunReport = {\n'
WRAP_END = ('\n}\n\nif (UAS_RUN_IN_BACKGROUND) {\n    uasRunInBackground(uasRunReport, uasMetadata)\n} else {\n    uasRunReport()\n}\n'
            '// END report run (UAS_RUN_IN_BACKGROUND)\n')

FLAG_AFTER = 'def UAS_MASK_PRIVATE_DATA = false\n// ---------------------------------------------------------------------------------------------------------------\n'
FLAG = '''
// ---------------------------------------------------------------------------------------------------------------
// BACKGROUND OPTION
// Set to true if running the script ends with a time-out error. On large installations the run can take longer
// than a proxy or load balancer in front of Liferay allows for one request. The report then runs in the background
// on this server: run the script again (with this option still true) after a few minutes to see the progress and,
// once it is finished, the report. In a cluster, run it on the same node both times.
def UAS_RUN_IN_BACKGROUND = false
// ---------------------------------------------------------------------------------------------------------------
'''

FUNCTIONS = r'''// BEGIN included '_uas_large_installations.groovy'

// Estimated rows per table from the database statistics (no table scan): table name in lower case -> rows.
// Empty for databases without statistics (e.g. HSQL) or when they cannot be read.
def uasQueryRowEstimates(java.sql.Connection connection) {
    def estimates = [:]
    def statement = null
    def resultSet = null
    try {
        String product = (connection.getMetaData().getDatabaseProductName() ?: '').toLowerCase()
        String sql = null
        if (product.contains('postgres')) {
            sql = "select c.relname, greatest(c.reltuples::bigint, coalesce(s.n_live_tup, 0)) from pg_class c " +
                    "join pg_namespace n on n.oid = c.relnamespace left join pg_stat_user_tables s on s.relid = c.oid " +
                    "where c.relkind in ('r', 'p') and n.nspname = current_schema()"
        } else if (product.contains('mysql') || product.contains('mariadb')) {
            sql = "select table_name, table_rows from information_schema.tables where table_schema = database() and table_type = 'BASE TABLE'"
        } else if (product.contains('microsoft') || product.contains('sql server')) {
            sql = "select t.name, sum(p.rows) from sys.tables t join sys.partitions p on p.object_id = t.object_id and p.index_id in (0, 1) " +
                    "where t.schema_id = schema_id() group by t.name"
        } else if (product.contains('oracle')) {
            sql = "select table_name, num_rows from user_tables"
        } else if (product.contains('db2')) {
            sql = "select tabname, card from syscat.tables where tabschema = current schema and type = 'T'"
        }
        if (sql != null) {
            statement = connection.createStatement()
            try {
                statement.setQueryTimeout(60)
            } catch (Throwable ignored) {
            }
            resultSet = statement.executeQuery(sql)
            while (resultSet.next()) {
                def name = resultSet.getString(1)
                def rows = resultSet.getObject(2)
                if (name != null && rows instanceof Number && ((Number) rows).longValue() >= 0) {
                    estimates[name.toLowerCase()] = ((Number) rows).longValue()
                }
            }
        }
    } catch (Throwable ignored) {
    } finally {
        try { resultSet?.close() } catch (Throwable ignored) {}
        try { statement?.close() } catch (Throwable ignored) {}
    }
    return estimates
}

// Background option (UAS_RUN_IN_BACKGROUND): runs the report in a background thread of this server and keeps the
// output in memory; the next run of the script shows the progress or, once it is finished, the report.
// Nothing is written to the database or to files.
def uasRunInBackground(Closure report, Map metadata) {
    def jobs = System.getProperties()
    String key = 'uas.background.' + metadata['sourceSetLabel']
    def job = jobs.get(key)
    if (job instanceof Map && job['status'] == 'running') {
        long seconds = (System.currentTimeMillis() - ((Date) job['started']).getTime()).intdiv(1000)
        def lines = job['output'].toString().readLines()
        def lastKey = lines.reverse().find { it.startsWith('"') }?.tokenize('"')?.find()
        println "The upgrade assessment report is still running in the background on this server (started ${seconds} seconds ago, " +
                "${lines.size()} lines so far${lastKey ? ', last item: ' + lastKey : ''})."
        println "Run the script again in a few minutes to get the report."
        return
    }
    if (job instanceof Map && job['status'] == 'done') {
        jobs.remove(key)
        print job['output'].toString()
        return
    }

    def output = new StringWriter()
    job = java.util.Collections.synchronizedMap([status: 'running', started: new Date(), output: output])
    jobs.put(key, job)

    def loadClass = { String name ->
        try {
            return this.getClass().getClassLoader().loadClass(name)
        } catch (Throwable ignored) {
            return null
        }
    }
    def companyThreadLocal = loadClass('com.liferay.portal.kernel.security.auth.CompanyThreadLocal') ?:
            loadClass('com.liferay.portal.security.auth.CompanyThreadLocal')
    def principalThreadLocal = loadClass('com.liferay.portal.kernel.security.auth.PrincipalThreadLocal') ?:
            loadClass('com.liferay.portal.security.auth.PrincipalThreadLocal')
    def permissionThreadLocal = loadClass('com.liferay.portal.kernel.security.permission.PermissionThreadLocal') ?:
            loadClass('com.liferay.portal.security.permission.PermissionThreadLocal')
    def companyId = null
    def userName = null
    def permissionChecker = null
    try { companyId = companyThreadLocal?.getCompanyId() } catch (Throwable ignored) {}
    try { userName = principalThreadLocal?.getName() } catch (Throwable ignored) {}
    try { permissionChecker = permissionThreadLocal?.getPermissionChecker() } catch (Throwable ignored) {}
    def contextClassLoader = Thread.currentThread().getContextClassLoader()
    def script = this

    println "The upgrade assessment report has started in the background on this server (UAS_RUN_IN_BACKGROUND = true)."
    println "Run the script again in a few minutes: it then shows the progress or, once it is finished, the report."
    println "In a cluster, run it on the same node both times."

    def thread = new Thread({
        Thread.currentThread().setContextClassLoader(contextClassLoader)
        try { if (companyId != null) companyThreadLocal.setCompanyId(companyId) } catch (Throwable ignored) {}
        try { if (userName != null) principalThreadLocal.setName(userName) } catch (Throwable ignored) {}
        try { if (permissionChecker != null) permissionThreadLocal.setPermissionChecker(permissionChecker) } catch (Throwable ignored) {}
        def writer = new PrintWriter(output, true)
        script.getBinding().setVariable('out', writer)
        try {
            report()
        } catch (Throwable t) {
            writer.println "UAS ERROR: the background run failed: ${t}"
        } finally {
            writer.flush()
            job['finished'] = new Date()
            job['status'] = 'done'
        }
    } as Runnable, 'uas-upgrade-assessment')
    thread.setDaemon(true)
    thread.start()
}

// END included '_uas_large_installations.groovy'

'''

OLD_6X_COUNT = '''            try {
                ps = connection.prepareStatement(
                    "select count(*) from " + tableName);

                rs2 = ps.executeQuery();

                if (rs2.next()) {
                    tables.add(new TableInfo(tableName, rs2.getInt(1)));
                }
            }'''
NEW_6X_COUNT = '''            try {
                Long uasEstimate = uasEstimates[tableName.toLowerCase()]
                if (uasEstimate != null && uasEstimate >= 1000000L) {
                    // very large table: estimate from the database statistics instead of count(*)
                    tables.add(new TableInfo(tableName, (int) Math.min(uasEstimate, (long) Integer.MAX_VALUE)));
                    uasEstimated << tableName
                    continue
                }

                ps = connection.prepareStatement(
                    "select count(*) from " + tableName);

                rs2 = ps.executeQuery();

                if (rs2.next()) {
                    tables.add(new TableInfo(tableName, rs2.getInt(1)));
                }
            }'''
OLD_6X_LIST = '''        List<TableInfo> tables = new ArrayList<TableInfo>();
'''
NEW_6X_LIST = '''        List<TableInfo> tables = new ArrayList<TableInfo>();

        def uasEstimates = uasQueryRowEstimates(connection)
        def uasEstimated = []
'''
OLD_6X_PRINT = '''        println UASUtils.toCSVLine('data_tables_info', "", "${tableDetails.toString()}");
'''
NEW_6X_PRINT = OLD_6X_PRINT + '''        println UASUtils.toCSVLine('data_tables_estimated_count', uasEstimated.size(),
                "Tables with 1000000 or more rows: row count estimated from the database statistics instead of count(*), so that very large tables cannot make the run time out:\\n${uasEstimated.collect { " - ${it}" }.join('\\n')}");
'''


def apply(path):
    s = open(path).read()
    orig = s

    if 'def UAS_RUN_IN_BACKGROUND' not in s:
        assert s.count(FLAG_AFTER) == 1, path
        s = s.replace(FLAG_AFTER, FLAG_AFTER + FLAG, 1)

    if "BEGIN included '_uas_large_installations.groovy'" not in s:
        assert s.count(ANCHOR) == 1, path
        s = s.replace(ANCHOR, FUNCTIONS + ANCHOR, 1)

    if WRAP_START not in s:
        assert s.count(FOOTER_IMPORTS) == 1 and s.count(FOOTER_END) == 1, path
        s = s.replace(FOOTER_IMPORTS, '', 1)
        start = s.index('\n', s.index(ANCHOR)) + 1
        end = s.index(FOOTER_END) + len(FOOTER_END)
        body = s[start:end]
        s = s[:start] + FOOTER_IMPORTS + WRAP_START + body + WRAP_END + s[end:]

    if OLD_6X_COUNT in s and 'uasEstimates[tableName.toLowerCase()]' not in s:
        assert s.count(OLD_6X_COUNT) == 1 and s.count(OLD_6X_LIST) == 1 and s.count(OLD_6X_PRINT) == 1, path
        s = s.replace(OLD_6X_LIST, NEW_6X_LIST, 1).replace(OLD_6X_COUNT, NEW_6X_COUNT, 1).replace(OLD_6X_PRINT, NEW_6X_PRINT, 1)

    if s != orig:
        open(path, 'w').write(s)
        print('updated', path)


for p in sys.argv[1:]:
    apply(p)

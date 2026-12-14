"""Large installations (idempotent): row estimates from the database statistics, the background report run
(UAS_WAIT_SECONDS) and, for the EE 6.x scripts, estimated row counts of very large tables.

usage: scale.py <file> ...

- Adds uasQueryRowEstimates(connection): table name (lower case) -> estimated rows, read from the database
  statistics (PostgreSQL, MySQL / MariaDB, SQL Server, Oracle, DB2) without scanning any table.
- Adds the UAS_WAIT_SECONDS setting at the top and wraps the report run: the report always runs in a background
  thread of the server and the Script console request waits up to UAS_WAIT_SECONDS for it, so that a proxy / load
  balancer in front of Liferay cannot cut it off; later runs show the progress or the report. Replaces the earlier
  UAS_RUN_IN_BACKGROUND option. The section count passed to the run is set by sections.py.
- EE 6.x: tables with 1 million or more estimated rows are not counted with count(*) (see dbinfo_section.groovy
  for 7.x).
"""
import sys

ANCHOR = "// invoke the topic scripts' wrapper functions"
FOOTER_IMPORTS = 'import groovy.time.TimeCategory \nimport groovy.time.TimeDuration\n'
FOOTER_END = '// END common/_combined-footer.groovy'
OLD_WRAP_START = '// BEGIN report run (UAS_RUN_IN_BACKGROUND)\ndef uasRunReport = {\n'
OLD_WRAP_END = ('\n}\n\nif (UAS_RUN_IN_BACKGROUND) {\n    uasRunInBackground(uasRunReport, uasMetadata)\n} else {\n    uasRunReport()\n}\n'
                '// END report run (UAS_RUN_IN_BACKGROUND)\n')
WRAP_START = '// BEGIN report run (in the background, see UAS_WAIT_SECONDS)\ndef uasRunReport = {\n'
WRAP_END = ('\n}\n\nuasRunReportInBackground(uasRunReport, uasMetadata, UAS_MASK_PRIVATE_DATA, UAS_WAIT_SECONDS, 0)\n'
            '// END report run (in the background, see UAS_WAIT_SECONDS)\n')

FLAG_AFTER = 'def UAS_MASK_PRIVATE_DATA = false\n// ---------------------------------------------------------------------------------------------------------------\n'
OLD_FLAG = '''
// ---------------------------------------------------------------------------------------------------------------
// BACKGROUND OPTION
// Set to true if running the script ends with a time-out error. On large installations the run can take longer
// than a proxy or load balancer in front of Liferay allows for one request. The report then runs in the background
// on this server: run the script again (with this option still true) after a few minutes to see the progress and,
// once it is finished, the report. In a cluster, run it on the same node both times.
def UAS_RUN_IN_BACKGROUND = false
// ---------------------------------------------------------------------------------------------------------------
'''
FLAG = '''
// ---------------------------------------------------------------------------------------------------------------
// WAITING TIME
// The report runs in the background on this server, and clicking Execute waits up to this many seconds for it. On
// large installations it takes longer: the Output then says that the report is still running, and clicking Execute
// again a few minutes later shows the progress or, once it is finished, the report. Lower this value only if a
// proxy or load balancer in front of Liferay ends requests in less than 30 seconds.
def UAS_WAIT_SECONDS = 25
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

// Liferay 6.1 keeps one script object per script text and gives it the variables (binding) of each new click, so
// a click while the report runs would take over its output (out) and its job (uasJob). The report thread therefore
// reads and writes the script variables in its own copy, found through this thread-local; other threads are not
// affected.
def uasThreadBindings() {
    def props = System.getProperties()
    def holder = props.get('uas.report.threadBindings')
    if (!(holder instanceof Object[]) || ((Object[]) holder).length != 1 || !(((Object[]) holder)[0] instanceof ThreadLocal)) {
        synchronized (props) {
            holder = props.get('uas.report.threadBindings')
            if (!(holder instanceof Object[]) || ((Object[]) holder).length != 1 || !(((Object[]) holder)[0] instanceof ThreadLocal)) {
                holder = [new ThreadLocal()] as Object[]
                props.put('uas.report.threadBindings', holder)
            }
        }
    }
    return (ThreadLocal) ((Object[]) holder)[0]
}

Object getProperty(String name) {
    def threadBinding = uasThreadBindings().get()
    if (threadBinding == null) {
        return super.getProperty(name)
    }
    if (name == 'binding') {
        return threadBinding
    }
    if (threadBinding.getVariables().containsKey(name)) {
        return threadBinding.getVariable(name)
    }
    return getMetaClass().getProperty(this, name)
}

void setProperty(String name, Object value) {
    def threadBinding = uasThreadBindings().get()
    if (threadBinding == null || name == 'binding' || name == 'metaClass') {
        super.setProperty(name, value)
    } else {
        threadBinding.setVariable(name, value)
    }
}

// Report run: the report runs in a background thread of this server and this request waits up to UAS_WAIT_SECONDS
// for it, so that a proxy or load balancer in front of Liferay cannot end it with a time-out error. When it is
// finished in time, the Output shows the report as usual. Otherwise the Output says that it is still running, and
// the next runs of the script show the progress or, once it is finished, the report (shown again on every run for
// one hour after it finished). Nothing is written to the database or to files: the report is kept in memory.
def uasRunReportInBackground(Closure report, Map metadata, boolean masked, int waitSeconds, int sectionCount, boolean stop = false) {
    def pageOut = binding.variables.containsKey('out') ? binding.getVariable('out') : null
    def say = { text ->
        if (pageOut != null) {
            pageOut.print(text.toString())
            pageOut.flush()
        } else {
            print(text.toString())
        }
    }
    def duration = { long millis ->
        long seconds = Math.max(0L, millis).intdiv(1000L)
        if (seconds < 60L) {
            return "${seconds} seconds"
        }
        if (seconds < 3600L) {
            return "${seconds.intdiv(60L)} min ${seconds % 60L} s"
        }
        return "${seconds.intdiv(3600L)} h ${String.format('%02d', (seconds % 3600L).intdiv(60L))} min"
    }
    def labels = ['1_infra': 'infrastructure', '1_hosting': 'hosting', '1_compatibility': 'compatibility', '2_data': 'data',
                  '3_database_info': 'database', '4_custom_code': 'custom code', '5_new_items': 'new items',
                  '6_deprecations': 'deprecations', '7_additional_info': 'additional information', 'ce_edition': 'CE edition']

    def props = System.getProperties()
    String key = 'uas.report.' + metadata['sourceSetLabel'] + ' ' + metadata['projectVersion']
    String options = masked ? 'ON' : 'OFF'
    String server = 'this server'
    if (!masked) {
        try {
            server = java.net.InetAddress.getLocalHost().getHostName()
        } catch (Throwable ignored) {
        }
    }
    long now = System.currentTimeMillis()
    long keepMillis = 3600000L
    Map job = null
    boolean started = false
    synchronized (props) {
        def holder = props.get(key)
        def existing = (holder instanceof Object[] && ((Object[]) holder).length == 1) ? ((Object[]) holder)[0] : null
        if (existing instanceof Map) {
            job = (Map) existing
            if (job['status'] == 'done' && (now - (job['finished'] as long) > keepMillis || job['options'] != options)) {
                props.remove(key)
                job = null
            }
        }
        if (job == null && !stop) {
            job = java.util.Collections.synchronizedMap([status: 'running', started: now, options: options, server: server,
                    output: new StringWriter(), section: '', sectionIndex: 0, sectionStarted: now, lastLength: 0, lastGrowth: now])
            // Kept in an Object[] so that Server Administration > Properties > System Properties does not list the report
            props.put(key, [job] as Object[])
            started = true
        }
    }

    def progress = { boolean withLastItem ->
        def lines = job['output'].toString().readLines()
        def lastLine = lines.reverse().find { it.startsWith('"') }
        // tokenize(...)[0], not find() without a closure: that fails on the Groovy of Liferay 6.x
        def lastKey = lastLine ? lastLine.tokenize('"')[0] : null
        int index = job['sectionIndex'] as int
        String text
        if (sectionCount > 0 && index > 0) {
            text = "section ${Math.min(index, sectionCount)} of ${sectionCount} (${labels[job['section']] ?: job['section']})"
            if (withLastItem && lastKey) {
                text += ", last item: ${lastKey}"
            }
        } else {
            text = "${lines.size()} lines so far${lastKey ? ', last item: ' + lastKey : ''}"
        }
        return text
    }

    // UAS_STOP = true: stop the report that is running on this server. Its running database statement is cancelled
    // and the remaining parts are skipped; the parts already finished are shown once, as a light report.
    if (stop) {
        if (job == null) {
            say("""No upgrade assessment report is running on this server, so there is nothing to stop.

What to do: set UAS_STOP back to false at the top of the script to run the report.
""")
            return
        }
        boolean finishedBefore = job['status'] == 'done' && job['stop'] != true
        if (!finishedBefore) {
            job['stop'] = true
            def statements = job['statements']
            if (statements instanceof Collection) {
                def running = []
                synchronized (statements) {
                    running.addAll(statements)
                }
                running.each { statement ->
                    try {
                        statement.cancel()
                    } catch (Throwable ignored) {
                    }
                }
            }
            long stopDeadline = System.currentTimeMillis() + Math.max(5, waitSeconds) * 1000L
            while (job['status'] != 'done' && System.currentTimeMillis() < stopDeadline) {
                try {
                    def thread = job['thread']
                    if (thread instanceof Thread) {
                        ((Thread) thread).join(500L)
                    } else {
                        Thread.sleep(500L)
                    }
                } catch (InterruptedException ignored) {
                    break
                }
            }
        }
        if (job['status'] == 'done') {
            synchronized (props) {
                def holder = props.get(key)
                if (holder instanceof Object[] && ((Object[]) holder).length == 1 && ((Object[]) holder)[0].is(job)) {
                    props.remove(key)
                }
            }
            if (finishedBefore) {
                say("""The upgrade assessment report on this server had already finished, so there was nothing to stop. Below is
the report: you can save and send it as it is. Set UAS_STOP back to false to run the report again later.

""")
            } else {
                say("""The upgrade assessment report on this server was stopped. Below are the parts it had finished (a light
report): you can save and send it as it is. Set UAS_STOP back to false to run the full report again later.

""")
            }
            say(job['output'].toString())
        } else {
            say("""The upgrade assessment report on this server is stopping: it skips all remaining parts.

What to do: wait a minute, then click Execute again with UAS_STOP = true to see the parts it had finished.
""")
        }
        return
    }

    if (job['options'] != options) {
        say("""A report started with different options is still running on this server, so this script does not show it:

  Running report:  private data masking ${job['options']}, started ${duration(now - (job['started'] as long))} ago, ${progress(false)}
  This script:     private data masking ${options}

What to do: wait a few minutes, then click Execute again with this script. Once the earlier run has
finished, it is discarded and a new run with masking ${options == 'ON' ? 'on' : 'off'} starts.
""")
        return
    }

    if (started) {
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
        // the report thread has its own copy of the script variables (see uasThreadBindings)
        def jobBinding = new Binding(new LinkedHashMap(this.getBinding().getVariables()))
        def thread = new Thread({
            Thread.currentThread().setContextClassLoader(contextClassLoader)
            try { if (companyId != null) companyThreadLocal.setCompanyId(companyId) } catch (Throwable ignored) {}
            try { if (userName != null) principalThreadLocal.setName(userName) } catch (Throwable ignored) {}
            try { if (permissionChecker != null) permissionThreadLocal.setPermissionChecker(permissionChecker) } catch (Throwable ignored) {}
            def writer = new PrintWriter(job['output'] as Writer, true)
            jobBinding.setVariable('uasJob', job)
            jobBinding.setVariable('out', writer)
            def threadBindings = uasThreadBindings()
            threadBindings.set(jobBinding)
            try {
                report()
            } catch (Throwable t) {
                writer.println "UAS ERROR: the report run failed: ${t}"
            } finally {
                threadBindings.remove()
                writer.flush()
                job['finished'] = System.currentTimeMillis()
                job['status'] = 'done'
                job.remove('thread')
            }
        } as Runnable, 'uas-upgrade-assessment')
        thread.setDaemon(true)
        // low priority: the users' requests on this server come first
        thread.setPriority(Thread.MIN_PRIORITY)
        job['thread'] = thread
        thread.start()
    }

    // Wait up to waitSeconds for the report (on every run, so that a run shortly before the end gets the report)
    long deadline = now + Math.max(0, waitSeconds) * 1000L
    while (job['status'] != 'done' && System.currentTimeMillis() < deadline) {
        long slice = Math.max(1L, Math.min(500L, deadline - System.currentTimeMillis()))
        def thread = job['thread']
        try {
            if (thread instanceof Thread) {
                ((Thread) thread).join(slice)
            } else {
                Thread.sleep(slice)
            }
        } catch (InterruptedException ignored) {
            break
        }
    }

    if (job['status'] == 'done') {
        say(job['output'].toString())
        boolean stoppedJob = job['stop'] == true
        if (started || stoppedJob) {
            // finished within this request, or stopped with UAS_STOP: shown once, so that the next click starts a new run
            if (stoppedJob && !started) {
                say(UASUtils.toCSVLine('uas_run', 'background',
                        "Ran in the background on ${job['server']} and was stopped with UAS_STOP, so this is a light report. It is shown once: the next click starts a new full run.") + '\n')
            }
            synchronized (props) {
                def holder = props.get(key)
                if (holder instanceof Object[] && ((Object[]) holder).length == 1 && ((Object[]) holder)[0].is(job)) {
                    props.remove(key)
                }
            }
        } else {
            long finished = job['finished'] as long
            def formatTime = { long millis, String pattern -> new Date(millis).format(pattern) }
            say(UASUtils.toCSVLine('uas_run', 'background',
                    "Ran in the background on ${job['server']}: finished at ${formatTime(finished, 'yyyy-MM-dd HH:mm Z')} after ${duration(finished - (job['started'] as long))}.\n" +
                    "Shown again on every click until ${formatTime(finished + keepMillis, 'HH:mm Z')} (one hour after it finished); a click after that starts a new run.") + '\n')
        }
        return
    }

    now = System.currentTimeMillis()
    int length = job['output'].toString().length()
    if (length != (job['lastLength'] as int)) {
        job['lastLength'] = length
        job['lastGrowth'] = now
    }
    long elapsed = now - (job['started'] as long)
    long idle = now - Math.max(job['lastGrowth'] as long, job['sectionStarted'] as long)
    if (elapsed >= 2L * 3600000L && idle >= 3600000L) {
        say("""The upgrade assessment report has been running for ${duration(elapsed)} and has not moved on for
${duration(idle)}. It may be stuck, for example waiting for the database.

  Started:   ${new Date(job['started'] as long).format('yyyy-MM-dd HH:mm Z')}
  Progress:  ${progress(true)}
  Server:    ${job['server']}

What to do: copy this message and send it to Liferay. A restart of this server stops the run; after that,
clicking Execute starts a new one.
""")
    } else if (started) {
        say("""The upgrade assessment report is still running. Nothing is wrong: on large installations the report takes
longer than one page request is allowed, so it continues in the background on this server.

  Started:   ${duration(elapsed)} ago
  Progress:  ${progress(false)}
  Server:    ${job['server']}

What to do: wait a few minutes, then click Execute again with the same script. You then see the progress
or, once it is finished, the full report.
  - If a Text Verification image is shown, type its characters again before you click Execute.
  - In a cluster, make sure you are on the same server (${job['server']}).
  - Nothing is written to the database or to files.
""")
    } else {
        say("""The upgrade assessment report is still running in the background on this server.

  Started:   ${duration(elapsed)} ago
  Progress:  ${progress(false)}
  Server:    ${job['server']}

What to do: wait a few minutes, then click Execute again with the same script.
""")
    }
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

    if OLD_FLAG in s:
        s = s.replace(OLD_FLAG, FLAG, 1)
    if 'def UAS_WAIT_SECONDS' not in s:
        assert s.count(FLAG_AFTER) == 1, path
        s = s.replace(FLAG_AFTER, FLAG_AFTER + FLAG, 1)

    begin, end = "// BEGIN included '_uas_large_installations.groovy'", "// END included '_uas_large_installations.groovy'\n"
    if begin in s:
        i = s.index(begin)
        j = s.index(end, i) + len(end)
        s = s[:i] + FUNCTIONS.rstrip('\n') + '\n' + s[j:]
    else:
        assert s.count(ANCHOR) == 1, path
        s = s.replace(ANCHOR, FUNCTIONS + ANCHOR, 1)

    if OLD_WRAP_START in s:
        assert s.count(OLD_WRAP_END) == 1, path
        s = s.replace(OLD_WRAP_START, WRAP_START, 1).replace(OLD_WRAP_END, WRAP_END, 1)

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

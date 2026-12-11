// BEGIN included '_uas_safety.groovy'
// Server protection, shared by all scripts. The report never asks for a "quick" or "full" mode: it always starts
// with the cheap parts, and every part checks first whether it is safe to run. Parts that could put load on the
// server are skipped when it is not, so the report degrades to a light report instead of hurting the server:
// - memory: heavy parts are skipped when the live data in the Java heap is above 70% of the maximum heap (or less
//   than 256 MB is left), all remaining parts above 85%, and after an OutOfMemoryError (see uasSafetyLimits).
// - time: heavy parts are skipped once the report has run for 30 minutes.
// - stop: running the script with UAS_STOP = true stops a report that is running on this server.
// - database: every statement gets a time-out (60 s unless the part sets its own), running statements are cancelled when the
//   report is stopped, and on SQL Server and DB2 the report reads without taking locks (read uncommitted), so that
//   it cannot block the users' changes.
// The last line of the report, uas_report_completeness, says whether the report is full or light, and what was
// skipped and why.

// (no @Field: kept in the binding, so that it also works with the Groovy version of Liferay 6.1)
def uasSafetyLimits() {
    return [heapLimitHeavy: 0.70d, heapLimitAll: 0.85d, heapMinFreeMb: 256L, timeLimitMinutes: 30L, queryTimeoutSeconds: 60]
}

def uasSafetyState() {
    def state = binding.variables.containsKey('_uasSafetyState') ? binding.getVariable('_uasSafetyState') : null
    if (!(state instanceof Map)) {
        state = [started: System.currentTimeMillis(), skipped: new LinkedHashMap(), partial: new LinkedHashMap(), outOfMemory: false]
        binding.setVariable('_uasSafetyState', state)
    }
    return state
}

def uasSafetyJob() {
    def job = binding.variables.containsKey('uasJob') ? binding.getVariable('uasJob') : null
    return job instanceof Map ? (Map) job : null
}

// Live data in the Java heap as a share of the maximum heap: the heap pools after their last collection (young
// pools are almost empty after a collection), or the current use of a pool that was not collected yet.
def uasHeapUse() {
    long max = Runtime.getRuntime().maxMemory()
    long live = 0L
    boolean measured = false
    try {
        for (pool in java.lang.management.ManagementFactory.getMemoryPoolMXBeans()) {
            if (pool.getType() != java.lang.management.MemoryType.HEAP) {
                continue
            }
            String name = (pool.getName() ?: '').toLowerCase()
            def afterCollection = null
            try {
                afterCollection = pool.getCollectionUsage()
            } catch (Throwable ignored) {
            }
            boolean young = name.contains('eden') || name.contains('survivor') || name.contains('young') || name.contains('nursery')
            long used = afterCollection != null ? afterCollection.getUsed() : 0L
            if (!young && used == 0L) {
                used = pool.getUsage()?.getUsed() ?: 0L
            }
            live += used
            measured = true
        }
    } catch (Throwable ignored) {
    }
    if (!measured || max <= 0L) {
        Runtime runtime = Runtime.getRuntime()
        live = runtime.totalMemory() - runtime.freeMemory()
    }
    return [live: live, max: max, share: max > 0L ? (live as double) / max : 0d]
}

// Null when it is safe to run the part, otherwise the reason ('stopped', 'memory' or 'time'). Heavy parts (scans of
// large tables, counts of every table) are skipped earlier than light ones.
def uasSafetyCheck(boolean heavy) {
    def state = uasSafetyState()
    def job = uasSafetyJob()
    if (job != null && job['stop']) {
        return 'stopped'
    }
    if (state['outOfMemory']) {
        return 'memory'
    }
    def limits = uasSafetyLimits()
    def heap = uasHeapUse()
    if ((heap['share'] as double) >= (limits['heapLimitAll'] as double)) {
        return 'memory'
    }
    if (heavy) {
        if ((heap['share'] as double) >= (limits['heapLimitHeavy'] as double) ||
                (heap['max'] as long) - (heap['live'] as long) < (limits['heapMinFreeMb'] as long) * 1048576L) {
            return 'memory'
        }
        if (System.currentTimeMillis() - (state['started'] as long) >= (limits['timeLimitMinutes'] as long) * 60000L) {
            return 'time'
        }
    }
    return null
}

def uasSafetyReason(String reason) {
    if (reason == 'stopped') {
        return 'a stop request (UAS_STOP = true)'
    }
    if (reason == 'memory') {
        def heap = uasHeapUse()
        return "low free memory on the server (Java heap: ${(heap['live'] as long).intdiv(1048576L)} MB of ${(heap['max'] as long).intdiv(1048576L)} MB in use)"
    }
    if (reason == 'time') {
        return "the time limit (the report had already run for ${uasSafetyLimits()['timeLimitMinutes']} minutes)"
    }
    return reason
}

// Records a part that was skipped (or stopped early: partial = true) and returns the description for its keys.
def uasSafetySkipped(String reason, String part, boolean partial = false) {
    def state = uasSafetyState()
    def map = (partial ? state['partial'] : state['skipped']) as Map
    if (!map.containsKey(reason)) {
        map[reason] = []
    }
    if (!(part in map[reason])) {
        map[reason] << part
    }
    return partial ? "partial - stopped early to protect the server: ${uasSafetyReason(reason)}".toString() :
            "n/a - skipped to protect the server: ${uasSafetyReason(reason)}".toString()
}

def uasSafetyOutOfMemory(Throwable t) {
    Throwable cause = t
    for (int depth = 0; cause != null && depth < 10; depth++) {
        if (cause instanceof OutOfMemoryError) {
            uasSafetyState()['outOfMemory'] = true
            return true
        }
        cause = cause.getCause()
    }
    return false
}

// Database connection for the report: every statement gets a time-out and can be cancelled when the report is
// stopped; on SQL Server and DB2 it reads without taking locks. The connection is restored before it goes back to
// the pool.
def uasProtectConnection(java.sql.Connection connection) {
    // (Liferay's own connection can be a proxy too, so the wrapper is recognised by its toString marker)
    if (connection == null || (java.lang.reflect.Proxy.isProxyClass(connection.getClass()) &&
            String.valueOf(connection).startsWith('UAS protected connection: '))) {
        return connection
    }
    Integer originalIsolation = null
    try {
        String product = (connection.getMetaData().getDatabaseProductName() ?: '').toLowerCase()
        if (product.contains('microsoft') || product.contains('sql server') || product.contains('db2')) {
            int isolation = connection.getTransactionIsolation()
            if (isolation != java.sql.Connection.TRANSACTION_READ_UNCOMMITTED) {
                connection.setTransactionIsolation(java.sql.Connection.TRANSACTION_READ_UNCOMMITTED)
                originalIsolation = isolation
            }
        }
    } catch (Throwable ignored) {
    }
    def job = uasSafetyJob()
    def statements = null
    if (job != null) {
        synchronized (job) {
            if (!(job['statements'] instanceof Set)) {
                job['statements'] = java.util.Collections.synchronizedSet(java.util.Collections.newSetFromMap(new java.util.WeakHashMap()))
            }
            statements = job['statements']
        }
    }
    int timeout = uasSafetyLimits()['queryTimeoutSeconds'] as int
    def handler = { proxy, java.lang.reflect.Method method, Object[] args ->
        if (method.getName() == 'toString' && !args) {
            return 'UAS protected connection: ' + connection.toString()
        }
        if (method.getName() == 'close' && originalIsolation != null) {
            try {
                connection.setTransactionIsolation(originalIsolation)
            } catch (Throwable ignored) {
            }
            originalIsolation = null
        }
        def result
        try {
            result = method.invoke(connection, args)
        } catch (java.lang.reflect.InvocationTargetException e) {
            throw e.getCause()
        }
        if (result instanceof java.sql.Statement) {
            try {
                if (result.getQueryTimeout() == 0) {
                    result.setQueryTimeout(timeout)
                }
            } catch (Throwable ignored) {
            }
            statements?.add(result)
        }
        return result
    } as java.lang.reflect.InvocationHandler
    return java.lang.reflect.Proxy.newProxyInstance(java.sql.Connection.class.getClassLoader(), [java.sql.Connection] as Class[], handler)
}

def uasCompletenessLine() {
    def state = uasSafetyState()
    def skipped = state['skipped'] as Map
    def partial = state['partial'] as Map
    if (skipped.isEmpty() && partial.isEmpty()) {
        return UASUtils.toCSVLine('uas_report_completeness', 'full', 'Full report: no part was skipped.')
    }
    def lines = []
    skipped.each { reason, parts -> lines << " - skipped because of ${uasSafetyReason(reason as String)}: ${(parts as List).join(', ')}" }
    partial.each { reason, parts -> lines << " - stopped early because of ${uasSafetyReason(reason as String)}: ${(parts as List).join(', ')}" }
    return UASUtils.toCSVLine('uas_report_completeness', 'light',
            "Light report: some parts were skipped to protect the server. Everything else is complete and can be used.\n${lines.join('\n')}")
}

// END included '_uas_safety.groovy'

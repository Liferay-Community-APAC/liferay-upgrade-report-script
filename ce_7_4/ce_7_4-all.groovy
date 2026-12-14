// Liferay Portal Community Edition (CE) 7.4 - upgrade assessment script (read-only)
// Run on a UAT / test copy of Liferay Portal CE 7.4 (any GA), never on production, at your own risk.
// Control Panel > Server Administration > Script (language: Groovy). Save the output as a .txt file.
// Output is CSV: "Key", "Value", "Description" - same keys as dxp_7_4-all.groovy, plus ce_* keys.

// BEGIN common/_combined-header.groovy

def DEFAULT_DATE_FORMAT = "yyyy-MM-dd HH.mm.ss.SSSSS Z"

// ---------------------------------------------------------------------------------------------------------------
// PRIVACY OPTION
// Set to true to mask site names, site URLs, virtual instance names / web IDs, virtual hosts, host names in URLs,
// e-mail addresses, IP addresses, the database location and installation paths in the output. All counts and
// technical details are kept, so the report can still be assessed.
def UAS_MASK_PRIVATE_DATA = false
// ---------------------------------------------------------------------------------------------------------------

// ---------------------------------------------------------------------------------------------------------------
// WAITING TIME
// The report runs in the background on this server, and clicking Execute waits up to this many seconds for it. On
// large installations it takes longer: the Output then says that the report is still running, and clicking Execute
// again a few minutes later shows the progress or, once it is finished, the report. Lower this value only if a
// proxy or load balancer in front of Liferay ends requests in less than 30 seconds.
def UAS_WAIT_SECONDS = 25
// ---------------------------------------------------------------------------------------------------------------

// ---------------------------------------------------------------------------------------------------------------
// STOP
// Set to true and click Execute to stop a report that is running in the background on this server, for example
// when the server is busy. The parts it had finished are shown as a light report. Set it back to false to run the
// report again. (The report also protects the server by itself: it skips heavy parts when memory or time runs
// short, and says so in its last line, uas_report_completeness.)
def UAS_STOP = false
// ---------------------------------------------------------------------------------------------------------------

// the @...@ tokens can in theory contain ' or ", so use a safe way to write these as Groovy String literals
def uasMetadata = [
        projectVersion: """\
                0.12.0
            """.trim(),
        sourceSetLabel: """\
                Liferay DXP 7.4
            """.trim(),
        startDate: new Date()
]
uasMetadata['startDateFormatted'] = uasMetadata['startDate'].format(DEFAULT_DATE_FORMAT)

// END common/_combined-header.groovy

// BEGIN included '_utils.groovy'  

// Any common scripts, as utils.groovy, should only have function definitions in them
// The content of any src/common/* script (top-level only!) will be include in the *-all.groovy files
// generated for every Liferay version.

/**
 * All utility methods from <code>src/common/_utils.groovy</code>.
 */
class UASUtils {

    // ---- Privacy option: see UAS_MASK_PRIVATE_DATA at the top of the script and '_uas_privacy.groovy' ----
    static boolean maskEnabled = false
    static Map<String, String> maskTokens = [:]
    static Map<String, String> maskPseudonyms = [:]
    static Map<String, Integer> maskCounters = [:]
    static java.util.regex.Pattern maskTokenPattern = null
    private static final List<String> _MASK_IGNORED = [
            'guest', 'global', '/guest', '/global', 'liferay', 'liferay.com', 'liferay dxp', 'liferay portal',
            'localhost', 'control panel', '/control_panel', 'true', 'false', 'null', 'default']

    static String pseudonym(String category, String value) {
        def key = category + '|' + value
        if (!maskPseudonyms.containsKey(key)) {
            def n = (maskCounters[category] ?: 0) + 1
            maskCounters[category] = n
            maskPseudonyms[key] = (category + '-' + n).toString()
        }
        return maskPseudonyms[key]
    }

    // entity: groupId / companyId, so that all names of one site (all languages, raw / localized) get the same placeholder
    static void addMaskToken(String category, Object value, Object entity = null) {
        def text = value?.toString()?.trim()
        if (!text || text.length() < 3 || (text.toLowerCase() in _MASK_IGNORED) || maskTokens.containsKey(text)) {
            return
        }
        maskTokens[text] = pseudonym(category, entity != null ? 'id:' + entity : text)
    }

    static void compileMaskTokens() {
        if (maskTokens) {
            def alternatives = maskTokens.keySet().sort { -it.length() }.collect { token ->
                def quoted = java.util.regex.Pattern.quote(token)
                (Character.isLetterOrDigit(token.charAt(0)) ? '(?<![\\w-])' : '') + quoted + '(?![\\w-])'
            }
            maskTokenPattern = java.util.regex.Pattern.compile(alternatives.join('|'))
        }
    }

    static String mask(String text) {
        if (!maskEnabled || !text) {
            return text
        }
        String result = text
        // database URLs: keep the database type only
        result = result.replaceAll(/(jdbc:[A-Za-z0-9]+:)[^\s"]*/, '$1[masked]')
        // host names in URLs
        result = result.replaceAll(/(?i)\b((?:https?|ftps?|wss?):\/\/)([^\/\s:"'<>?#]+)/) { all, scheme, host ->
            scheme + pseudonym('host', host.toLowerCase())
        }
        // e-mail addresses and IP:port
        result = result.replaceAll(/[\w.+-]+@[\w-]+(?:\.[\w-]+)+/) { all -> pseudonym('email', all.toLowerCase()) }
        result = result.replaceAll(/\b(?:\d{1,3}\.){3}\d{1,3}(?=:\d+)/) { all -> pseudonym('ip', all) }
        // site names, site URLs, instances, virtual hosts, database names, paths
        if (maskTokenPattern != null) {
            def matcher = maskTokenPattern.matcher(result)
            def buffer = new StringBuffer()
            while (matcher.find()) {
                matcher.appendReplacement(buffer, java.util.regex.Matcher.quoteReplacement(maskTokens[matcher.group()] ?: matcher.group()))
            }
            matcher.appendTail(buffer)
            result = buffer.toString()
        }
        return result
    }

    private final Script _script
    private final Map<String, Object> _uasContext
    private static final String _DEBUG_MESSAGE_PREFIX = 'DEBUG UAS: '

    UASUtils(Script script, Map<String, Object> uasContext) {
        if (script == null) {
            throw new IllegalArgumentException("'script' argument cannot be null (1st arg).")
        }
        if (uasContext == null) {
            throw new IllegalArgumentException("'uasContext' argument cannot be null (2nd arg).")
        }

        _script = script
        _uasContext = uasContext
    }

    /**
     * Prints given message to stdout if 'debug' was set to <code>true<code>
     * in the context.
     * @param message
     */
    void debug(Object message) {
        def printDebugMessages = (_uasContext['debug'] as String).toBoolean()

        if (printDebugMessages && message != null) {
            _script.println "${(message as String).readLines().collect {"${_DEBUG_MESSAGE_PREFIX}${it}"}.join('\n')}"
        }
    }

    /**
     * Prints given message to stdout (as a single CSV line, one cell per part) if 'debug' was set to <code>true<code>
     * in the context.
     * @param message
     */
    void debugCSVLine(Object... messageParts) {
        def printDebugMessages = (_uasContext['debug'] as String).toBoolean()
        
        if (printDebugMessages && messageParts != null && messageParts.size() > 0) {
            // prefix just the content in the first cell, and only first line
            messageParts[0] = "${_DEBUG_MESSAGE_PREFIX}${messageParts[0]}"

            printlnCSV(messageParts)
        }
    }
    
    /**
     * Replaces encloser character for CSV (" by default) with its escaped value ("" by default).
     *
     * @param raw content (typically a String) you want to write into a CSV cell
     * @return same as raw, but with any encloser char escaped;
     *          edge cases: null -> '', '' -> '', <any> -> <any_escaped>.
     */
    static String escapeCSV(Object raw) {
        def encloser = '"'

        return (raw ? raw.toString() : '').replace(encloser, "${encloser}${encloser}")
    }

    /**
     * Returns a single line of CSV, taking care of the necessary escaping. The result can be output
     * by the script using for example the `println` function.
     *
     * @param key the raw key of the CSV line
     * @param value the raw value of the CSV line
     * @param comment the raw comment of the CSV line (optional)
     * @return
     */
    static String toCSVLine(Object... cells) {
        def csvLine =
                cells.collect {
                    '"' + escapeCSV(mask(it?.toString() ?: '')) + '"'
                }.join(', ')

        return csvLine
    }

    /**
     * Prints one CSV line to stdout, using 'println'.
     * @param cells
     * @return
     */
    void printlnCSV(Object... cells) {
        _script.println(toCSVLine(cells))
    }
}

String.metaClass.escapeCSV = { return UASUtils.escapeCSV(delegate) }
// just in case someone invokes on any other type -- don't fail the script, convert to String instead
Object.metaClass.escapeCSV = { return UASUtils.escapeCSV(delegate) }

class TableInfo implements Comparable<TableInfo> {
    private int rows;
    private String name;

    TableInfo(String name, int rows) {
        this.name = name;
        this.rows = rows;
    }

    public String toString() {
        return this.name + ", " + rows;
    }

    public int compareTo(TableInfo other) {
        if (this.rows == other.rows) {
            return this.name.compareTo(other.name);
        }
        else {
            return other.rows - this.rows;
        }
    }
}


// END included '_utils.groovy'

// BEGIN included '_uas_plugins.groovy'
// PluginPackageUtil.getInstalledPluginPackages() sorts the installed plugin packages and fails with a
// NullPointerException when one of them has no package information (seen while a plugin is being deployed).
// uasInstalledPluginPackages() retries, then falls back to the unsorted list, so the custom code section completes.
def uasInstalledPluginPackages() {
    def util = null
    try {
        util = Class.forName('com.liferay.portal.plugin.PluginPackageUtil', true, this.getClass().getClassLoader())
    } catch (Throwable ignored) {
        return []
    }
    Throwable error = null
    for (int attempt = 0; attempt < 3; attempt++) {
        try {
            return (util.getInstalledPluginPackages() ?: []).findAll { it != null }
        } catch (Throwable t) {
            error = t
            try {
                Thread.sleep(2000)
            } catch (Throwable ignored) {
            }
        }
    }
    // fallback: read the repository of installed plugin packages without sorting it
    try {
        def repository = null
        def holders = [null]
        util.declaredFields.each { field ->
            if (java.lang.reflect.Modifier.isStatic(field.modifiers) && field.type.name == 'com.liferay.portal.plugin.PluginPackageUtil') {
                field.accessible = true
                holders << field.get(null)
            }
        }
        holders.each { holder ->
            util.declaredFields.each { field ->
                if (repository == null && field.type.name == 'com.liferay.portal.plugin.LocalPluginPackageRepository' &&
                        (holder != null || java.lang.reflect.Modifier.isStatic(field.modifiers))) {
                    field.accessible = true
                    repository = field.get(holder)
                }
            }
        }
        def mapField = repository?.class?.declaredFields?.find { Map.isAssignableFrom(it.type) }
        if (mapField != null) {
            mapField.accessible = true
            return (mapField.get(repository)?.values()?.toList() ?: []).findAll { it != null }
        }
    } catch (Throwable ignored) {
    }
    throw error
}
// END included '_uas_plugins.groovy'


// BEGIN included '_uas_privacy.groovy'
// Privacy option (UAS_MASK_PRIVATE_DATA at the top of the script). When it is true, names and addresses that
// identify the organization are replaced in the output with stable placeholders (site-1, url-1, instance-1,
// host-1, db-1, email-1, path-1, ...). Counts, versions and technical details are kept, so the report can
// still be assessed. Read-only; works on Liferay 6.1 and later.

def uasInitPrivacy(boolean enabled) {
    UASUtils.maskEnabled = enabled
    if (!enabled) {
        return
    }
    def load = { String className ->
        try {
            return Class.forName(className, true, this.getClass().getClassLoader())
        } catch (Throwable ignored) {
            return null
        }
    }
    def propsUtil = load('com.liferay.portal.kernel.util.PropsUtil')
    def restrictions = load('com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil')

    // Virtual instances
    try {
        def companyService = load('com.liferay.portal.kernel.service.CompanyLocalServiceUtil') ?: load('com.liferay.portal.service.CompanyLocalServiceUtil')
        companyService.getCompanies().each { company ->
            UASUtils.addMaskToken('instance', company.webId, company.companyId)
            try { UASUtils.addMaskToken('instance', company.name, company.companyId) } catch (Throwable ignored) {}
            try { UASUtils.addMaskToken('host', company.virtualHostname) } catch (Throwable ignored) {}
            try { UASUtils.addMaskToken('host', company.mx) } catch (Throwable ignored) {}
        }
    } catch (Throwable ignored) {
    }

    // Sites: names (all languages) and friendly URLs
    try {
        def groupService = load('com.liferay.portal.kernel.service.GroupLocalServiceUtil') ?: load('com.liferay.portal.service.GroupLocalServiceUtil')
        def query = groupService.dynamicQuery()
        query.add(restrictions.eq('site', true))
        groupService.dynamicQuery(query).each { group ->
            try { group.getNameMap().values().each { UASUtils.addMaskToken('site', it, group.groupId) } } catch (Throwable ignored) {}
            try { UASUtils.addMaskToken('site', group.nameCurrentValue, group.groupId) } catch (Throwable ignored) {}
            try { UASUtils.addMaskToken('site', group.getName(), group.groupId) } catch (Throwable ignored) {}
            try { UASUtils.addMaskToken('site', group.getDescriptiveName(), group.groupId) } catch (Throwable ignored) {}
            try { UASUtils.addMaskToken('url', group.friendlyURL, group.groupId) } catch (Throwable ignored) {}
        }
    } catch (Throwable ignored) {
    }

    // Virtual hosts (7.x)
    try {
        load('com.liferay.portal.kernel.service.VirtualHostLocalServiceUtil')?.getVirtualHosts(-1, -1)?.each {
            UASUtils.addMaskToken('host', it.hostname)
        }
    } catch (Throwable ignored) {
    }

    // Database location and installation paths
    try {
        def jdbcUrl = propsUtil?.get('jdbc.default.url')
        def hostMatcher = (jdbcUrl ?: '') =~ /\/\/([^\/:;?]+)/
        if (hostMatcher.find()) {
            UASUtils.addMaskToken('host', hostMatcher.group(1))
        }
        def dbMatcher = (jdbcUrl ?: '') =~ /\/([A-Za-z0-9_\-]+)(?:\?|;|$)/
        if (dbMatcher.find()) {
            UASUtils.addMaskToken('db', dbMatcher.group(1))
        }
        UASUtils.addMaskToken('db', propsUtil?.get('jdbc.default.username'))
        UASUtils.addMaskToken('db', propsUtil?.get('jdbc.default.jndi.name'))
    } catch (Throwable ignored) {
    }
    try {
        [propsUtil?.get('liferay.home'), System.getProperty('catalina.home'), System.getProperty('catalina.base')].each {
            UASUtils.addMaskToken('path', it)
        }
    } catch (Throwable ignored) {
    }
    UASUtils.compileMaskTokens()
}

// END included '_uas_privacy.groovy'


// BEGIN included '_uas_helpers.groovy'
// Robustness helpers shared by all topic scripts:
// - uasClass: loads classes of OSGi modules at runtime instead of importing them, so a module that is not active
//   (deactivated, blacklisted, or left unresolved by a failed upgrade, e.g. Commerce) cannot stop the whole script
//   from compiling. Returns null when the class is not available.
// - uasGuard: runs one block of the report; if it fails, the keys of that block that were not printed yet are
//   reported with an empty value and an 'n/a - <error>' description, and the script continues with the next block.
// - uasTimed: measures how long each topic script takes (reported as uas_section_durations).

@groovy.transform.Field Map<String, Object> _uasClassCache = [:]

def uasClass(String className) {
    if (_uasClassCache.containsKey(className)) {
        return _uasClassCache[className]
    }
    def clazz = null
    try {
        clazz = this.getClass().getClassLoader().loadClass(className)
    } catch (Throwable ignored) {
    }
    if (clazz == null) {
        try {
            def bundleContext = uasBundleContext()
            def parts = className.tokenize('.')
            def appPrefix = parts.size() > 3 ? parts[0..3].join('.') : className
            for (bundle in (bundleContext?.bundles ?: []).findAll {
                it.state == org.osgi.framework.Bundle.ACTIVE && it.symbolicName && it.symbolicName.startsWith(appPrefix)
            }) {
                try {
                    clazz = bundle.loadClass(className)
                    break
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
    }
    _uasClassCache[className] = clazz
    return clazz
}

def uasBundleContext() {
    try {
        return com.liferay.portal.kernel.module.util.SystemBundleUtil.getBundleContext()
    } catch (Throwable ignored) {
    }
    // 7.0: no SystemBundleUtil, use the bundle of a core module API class
    for (className in ['com.liferay.dynamic.data.mapping.service.DDMStructureLocalService', 'com.liferay.journal.service.JournalArticleLocalService']) {
        try {
            def bundle = org.osgi.framework.FrameworkUtil.getBundle(this.getClass().getClassLoader().loadClass(className))
            if (bundle?.getBundleContext() != null) {
                return bundle.getBundleContext()
            }
        } catch (Throwable ignored) {
        }
    }
    return null
}

// - uasHeavyGuard: as uasGuard, for parts that scan large tables: skipped earlier (see _uas_safety.groovy).
def uasHeavyGuard(List<String> keys, Closure body) {
    uasGuard(keys, true, body)
}

def uasGuard(List<String> keys, Closure body) {
    uasGuard(keys, false, body)
}

def uasGuard(List<String> keys, boolean heavy, Closure body) {
    String skip = uasSafetyCheck(heavy)
    if (skip != null) {
        String message = uasSafetySkipped(skip, keys.join(', '))
        keys.each { key -> println UASUtils.toCSVLine(key, '', message) }
        return
    }
    def originalOut = binding.variables.containsKey('out') ? binding.getVariable('out') : null
    def buffer = new StringWriter()
    Throwable error = null
    try {
        if (originalOut != null) {
            binding.setVariable('out', new PrintWriter(buffer, true))
        }
        body()
    } catch (Throwable t) {
        error = t
    } finally {
        if (originalOut != null) {
            binding.setVariable('out', originalOut)
        }
    }
    def text = buffer.toString()
    if (originalOut != null) {
        originalOut.print(text)
    } else {
        print(text)
    }
    if (error != null) {
        def message = uasSafetyOutOfMemory(error) ? uasSafetySkipped('memory', keys.join(', ')) :
                "n/a - ${error.class.name}: ${error.message}".toString()
        keys.findAll { key -> !text.contains('"' + key + '", ') }.each { key ->
            println UASUtils.toCSVLine(key, '', message)
        }
    }
}

def uasTimed(Map<String, Object> timings, String name, Closure body) {
    long start = System.currentTimeMillis()
    // progress shown while the report runs in the background (see uasRunReportInBackground)
    def job = binding.variables.containsKey('uasJob') ? binding.getVariable('uasJob') : null
    if (job instanceof Map) {
        job['section'] = name
        job['sectionIndex'] = timings.size() + 1
        job['sectionStarted'] = start
    }
    // a section is skipped only when the report was stopped or the server is very low on memory; heavy parts
    // inside the sections check for themselves (uasHeavyGuard, uasSafetyCheck(true))
    String skip = uasSafetyCheck(false)
    if (skip != null) {
        println UASUtils.toCSVLine("uas_skipped_${name}".toString(), '', uasSafetySkipped(skip, "section ${name}".toString()))
        timings[name] = 0L
        return
    }
    try {
        body()
    } catch (Throwable t) {
        if (uasSafetyOutOfMemory(t)) {
            println UASUtils.toCSVLine("uas_skipped_${name}".toString(), '', uasSafetySkipped('memory', "rest of section ${name}".toString(), true))
        } else {
            println "UAS ERROR: '${name}' failed: ${t}"
        }
    } finally {
        timings[name] = System.currentTimeMillis() - start
    }
}

// - uasCount: counts the rows of a whole table. Exact (the given counter) for tables with fewer than
//   UAS_EXACT_COUNT_LIMIT rows according to the database statistics, or when there are no statistics; for bigger
//   tables the statistics estimate is used, so that tables with tens of millions of rows cannot make the run time
//   out. The estimated counts are listed in data_tables_estimated_count.

@groovy.transform.Field long UAS_EXACT_COUNT_LIMIT = 1000000L
@groovy.transform.Field Map<String, Long> _uasRowEstimates = null
@groovy.transform.Field Map<String, Long> _uasEstimatedCounts = [:]

def uasRowEstimates() {
    if (_uasRowEstimates == null) {
        def connection = null
        try {
            connection = uasProtectConnection(com.liferay.portal.kernel.dao.jdbc.DataAccess.getConnection())
            _uasRowEstimates = uasQueryRowEstimates(connection)
        } catch (Throwable ignored) {
            _uasRowEstimates = [:]
        } finally {
            com.liferay.portal.kernel.dao.jdbc.DataAccess.cleanUp(connection)
        }
    }
    return _uasRowEstimates
}

def uasCount(String tableName, Closure exactCounter) {
    Long estimate = uasRowEstimates()[tableName.toLowerCase()]
    if (estimate != null && estimate >= UAS_EXACT_COUNT_LIMIT) {
        _uasEstimatedCounts[tableName] = estimate
        return estimate
    }
    return exactCounter()
}

// END included '_uas_helpers.groovy'

// BEGIN included '1_infra.groovy'  

// Imports for '1_infra.groovy' 
import com.liferay.portal.kernel.dao.jdbc.DataAccess
import com.liferay.portal.kernel.search.SearchEngine
import com.liferay.portal.kernel.search.SearchEngineHelperUtil
import com.liferay.portal.kernel.util.ReleaseInfo
import com.liferay.portal.kernel.util.ServerDetector
import com.liferay.portal.kernel.util.PropsUtil
import org.osgi.framework.FrameworkUtil
import org.osgi.util.tracker.ServiceTracker
              
// Wrapper function for '1_infra.groovy'
def invoke__1_infra_groovy(Map<String, Object> uasContext) {

    try {
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.jdbc.DataAccess
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.search.SearchEngine
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.search.SearchEngineHelperUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.ReleaseInfo
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.ServerDetector
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.PropsUtil
//__GRADLE_COMMENT__ import org.osgi.framework.FrameworkUtil
//__GRADLE_COMMENT__ import org.osgi.util.tracker.ServiceTracker

println("${UASUtils.toCSVLine('Key', 'Value', 'Description')}")

// Version
println("${UASUtils.toCSVLine('infra_liferay_version', ReleaseInfo.getVersion(), ReleaseInfo.getReleaseInfo())}")

// To determine the sub version (Update level / Quarterly Release) on 7.4
// 7.4 GA/Updates display as e.g. "7.4.13 Update 92" (or "U92"/"GA1"), Quarterly Releases as e.g. "2024.Q2.8" (sometimes with "LTS")
// ReleaseInfo::getVersionDisplayName does not exist in the first 7.4 GA / Update builds (e.g. CE 7.4 GA4)
def _versionDisplayName
try {
    _versionDisplayName = ReleaseInfo.getVersionDisplayName()
} catch (MissingMethodException ignored) {
    _versionDisplayName = ReleaseInfo.getReleaseInfo()
}
def inputString = "${_versionDisplayName} ${ReleaseInfo.getReleaseInfo()}"
def updateValue = null
def quarterlyRelease = false
def quarterlyMatcher = inputString =~ /(\d{4})\.Q([1-4])(?:\.(\d+))?/
def updateMatcher = inputString =~ /Update (\d+)/
def shortUpdateMatcher = inputString =~ /\bU(\d+)\b/
def gaMatcher = inputString =~ /\bGA(\d+)\b/
// Liferay Portal Community Edition: "7.4.3.132 CE GA132". CE 7.4 GA n is built from the same code as DXP 7.4 Update n.
def communityEdition = (inputString =~ /Community Edition|\bCE\b/).find()

if (quarterlyMatcher.find()) {
    updateValue = Integer.MAX_VALUE
    quarterlyRelease = true
    println("Liferay 7.4 Quarterly version: " + _versionDisplayName)
} else if (updateMatcher.find()) {
    updateValue = updateMatcher.group(1).toInteger()
    println("Liferay 7.4 Update value is: " + updateValue)
} else if (shortUpdateMatcher.find()) {
    updateValue = shortUpdateMatcher.group(1).toInteger()
    println("Liferay 7.4 Update value is: " + updateValue)
} else if (gaMatcher.find()) {
    // DXP 7.4 GA1 == update level 0; CE GA n == update level n
    updateValue = communityEdition ? gaMatcher.group(1).toInteger() : 0
    println("Liferay 7.4 GA release: GA" + gaMatcher.group(1) + (communityEdition ? ' (Community Edition)' : ''))
} else {
    println("Update value not found")
}

// Store the detected release on the shared context, so the other topic scripts can use it
uasContext['liferayUpdateValue'] = updateValue
uasContext['liferayQuarterlyRelease'] = quarterlyRelease

// The internal scripting executor class moved between bundles over the 7.4 Updates / Quarterly Releases.
// It is only used to get hold of an OSGi BundleContext, so look it up dynamically (a hard-coded class reference
// throws at runtime if the class does not exist in the running version, aborting the whole infra section).
def executorCandidates = [
        'com.liferay.portal.scripting.groovy.internal.GroovyExecutor'                : 'com.liferay.portal.scripting.groovy',
        'com.liferay.portal.scripting.groovy.internal.GroovyScriptingExecutor'       : 'com.liferay.portal.scripting.groovy',
        'com.liferay.server.admin.web.internal.scripting.ServerScripting'            : 'com.liferay.server.admin.web',
        'com.liferay.server.admin.web.internal.scripting.util.ServerScriptingUtil'   : 'com.liferay.server.admin.web',
]
def preferredExecutor
if (updateValue != null && updateValue <= 37) {
    preferredExecutor = 'com.liferay.portal.scripting.groovy.internal.GroovyExecutor'
} else if (updateValue != null && updateValue > 37 && updateValue < 46) {
    preferredExecutor = 'com.liferay.portal.scripting.groovy.internal.GroovyScriptingExecutor'
} else if (updateValue != null && updateValue >= 46 && updateValue < 102) {
    preferredExecutor = 'com.liferay.server.admin.web.internal.scripting.ServerScripting'
} else {
    preferredExecutor = 'com.liferay.server.admin.web.internal.scripting.util.ServerScriptingUtil'
}

def executorClass = null
def systemBundleContext = null
try {
    systemBundleContext = com.liferay.portal.kernel.module.util.SystemBundleUtil.getBundleContext()
} catch (Throwable ignored) {
}

([preferredExecutor] + (executorCandidates.keySet() as List).reverse()).unique().find { className ->
    if (systemBundleContext == null) {
        return false
    }
    def candidateBundle = systemBundleContext.bundles.find { it.symbolicName == executorCandidates[className] }
    if (candidateBundle == null) {
        return false
    }
    try {
        executorClass = candidateBundle.loadClass(className)
    } catch (Throwable ignored) {
        executorClass = null
    }
    return executorClass != null
}

// Use the selected executor class
println("Using executor class: " + (executorClass?.getName() ?: 'n/a (falling back to the search API bundle)'))

// Patches
// 7.4 GA/Updates (and the first Quarterly Releases) expose PatcherUtil; later Quarterly Releases expose PatcherValues.
// Try both, so that an API removed in a given release does not abort the rest of the infra section.
def patchesPrinted = false


if (!patchesPrinted && communityEdition) {
    // Community Edition has no patching tool / fix packs / hotfixes
    println("${UASUtils.toCSVLine('infra_liferay_patches', 0, 'n/a - Liferay Portal Community Edition (no patching tool, fix packs or hotfixes)')}")
    patchesPrinted = true
}

if (!patchesPrinted) {
    try {
        def patches = com.liferay.portal.kernel.patcher.PatcherUtil.getInstalledPatches().size()
        def fixedIssues = com.liferay.portal.kernel.patcher.PatcherUtil.getFixedIssues()
        def fixedIssuesDisplayedMax = 10
        def fixedIssuesDisplayed = fixedIssues.take(fixedIssuesDisplayedMax)

        def patchesDetails = """\
    Via PatcherUtil:
    - installed patches: ${com.liferay.portal.kernel.patcher.PatcherUtil.getInstalledPatches().join(', ')}
    - fixed issues: ${fixedIssuesDisplayed.join(', ')}\
    ${fixedIssues.size() > fixedIssuesDisplayedMax ? "... (${fixedIssues.size()} total)" : ''}
    - patch levels: ${com.liferay.portal.kernel.patcher.PatcherUtil.getPatchLevels().join(', ')}
    - separation ID: ${com.liferay.portal.kernel.patcher.PatcherUtil.getSeparationId()}
    - patching tool: ${com.liferay.portal.kernel.patcher.PatcherUtil.getPatchingToolVersionDisplayName()}"""

        println("${UASUtils.toCSVLine('infra_liferay_patches', patches, patchesDetails)}")
        patchesPrinted = true
    } catch (Throwable t) {
        println("${UASUtils.toCSVLine('infra_liferay_patches', '', "n/a - neither PatcherValues nor PatcherUtil available in this release (${uasContext['patcherValuesError'] ?: t})")}")
    }
}


// App Server
def appServerId = ServerDetector.getServerId()

def appServer = appServerId
def appServerComment = 'no details available'

if(ServerDetector.isTomcat()) {
    // class not on classpath (packaged in tomcat/lib/catalina.jar)
    //    appServerDetails = org.apache.catalina.util.ServerInfo.getServerInfo()

    // Viable options: https://www.cloudhadoop.com/tomcat-check-version/

    def tomcatHomeDir = new File(System.getProperty('catalina.home'))
    def tomcatReleaseNotes = new File(tomcatHomeDir, 'RELEASE-NOTES')

    if (tomcatReleaseNotes.canRead()) {
        def tomcatWithVersion = tomcatReleaseNotes.text.find(/Apache Tomcat Version .*/)

        appServer = tomcatWithVersion
        appServerComment = "Via regexp match in ${tomcatReleaseNotes}"
    } else {
        appServerComment = "no details available - ${tomcatReleaseNotes} not found"
    }
}

println("${UASUtils.toCSVLine('infra_app_server_id', appServerId, 'Via ServerDetector::getServerId')}")

println("${UASUtils.toCSVLine('infra_app_server', appServer, appServerComment)}")


// JVM
def jvm = System.getProperty('java.version')
def jvmDetails = """\
Via System properties of the JVM:
- vendor: ${System.getProperty('java.vendor', 'unknown')} 
- version: ${System.getProperty('java.version')}
- vendor.url: ${System.getProperty('java.vendor.url')}"""

println("${UASUtils.toCSVLine('infra_jvm', jvm, jvmDetails)}")


// OS
def os = System.getProperty('os.name',  'unknown')
def osDetails = """\
Via System properties of the JVM:
- name: ${System.getProperty('os.name')}
- version: ${System.getProperty('os.version')}
- arch: ${System.getProperty('os.arch')}"""

println("${UASUtils.toCSVLine('infra_os', os, osDetails)}")


// Database Server
String databaseJdbc = PropsUtil.get('jdbc.default.driverClassName')
String databaseJdbcDetails = """\
JDBC:
- Driver: ${PropsUtil.get('jdbc.default.driverClassName')}
- URL: ${PropsUtil.get('jdbc.default.url')}
- JNDI name: ${PropsUtil.get('jdbc.default.jndi.name')}"""

// Based on code from Jorge Diaz on Slack
def connection = uasProtectConnection(DataAccess.getConnection())
def connectionMetaData = connection.getMetaData()

String dbName = connectionMetaData.getDatabaseProductName()
int dbMajorVersion = connectionMetaData.getDatabaseMajorVersion()
int dbMinorVersion = connectionMetaData.getDatabaseMinorVersion()
String dbDriverName = connectionMetaData.getDriverName()
String dbUrl = connectionMetaData.getURL()

def database = "${dbName} ${dbMajorVersion}.${dbMinorVersion}"
def databaseDetails = """\
Via DataAccess::getConnection::getMetaData:
- databaseProductName: ${dbName}
- databaseMajorVersion: ${dbMajorVersion}
- databaseMinorVersion: ${dbMinorVersion}
- driverName: ${dbDriverName}
- URL: ${dbUrl}"""

println("${UASUtils.toCSVLine('infra_database', database, databaseDetails)}")
println("${UASUtils.toCSVLine('infra_database_jdbc', databaseJdbc, databaseJdbcDetails)}")



// Search Information
def searchEngineInformation = null
ServiceTracker st = null
try {
    def bundle = [bundleContext: (executorClass ? FrameworkUtil.getBundle(executorClass)?.bundleContext : null) ?: uasBundleContext()]
    st = new ServiceTracker(bundle.bundleContext, 'com.liferay.portal.search.engine.SearchEngineInformation', null)
    st.open()
    if (!st.isEmpty()) {
        searchEngineInformation = st.getService()
    }
}
catch (Exception e) {
    println e
}
finally {
    if (st != null) {
        st.close()
    }
}

def searchEngine = "${searchEngineInformation?.vendorString} - ${searchEngineInformation?.clientVersionString}"
def searchEngineDetails = searchEngineInformation?.properties?.collect { "- ${it.key}: ${it.value}"}.join('\n')

println("${UASUtils.toCSVLine('infra_search', searchEngine, searchEngineDetails)}")


// Release details (7.4 GA / Updates and Quarterly Releases: 2023.Q3 onwards)
// Liferay LTS Quarterly Releases (per Liferay's release schedule); a release whose display name contains 'LTS' is also flagged
def LTS_QUARTERLY_RELEASES = ['2024.Q1', '2025.Q1', '2026.Q1']

def releaseType = 'unknown'
def quarterlyLabel = ''
def quarterlyYear = ''
def quarterlyQuarter = ''
def quarterlyPatch = ''
def quarterlyLts = false

if (quarterlyRelease) {
    releaseType = 'quarterly'
    quarterlyYear = quarterlyMatcher.group(1)
    quarterlyQuarter = "Q${quarterlyMatcher.group(2)}".toString()
    quarterlyPatch = quarterlyMatcher.group(3) ?: '0'
    quarterlyLabel = "${quarterlyYear}.${quarterlyQuarter}.${quarterlyPatch}".toString()
    quarterlyLts = ("${quarterlyYear}.${quarterlyQuarter}".toString() in LTS_QUARTERLY_RELEASES) || (inputString =~ /\bLTS\b/).find()
} else if (communityEdition) {
    releaseType = 'ce'
} else if (updateValue == 0) {
    releaseType = 'ga'
} else if (updateValue != null) {
    releaseType = 'update'
}

// ReleaseInfo::getBuildDate returns a java.util.Date on Quarterly Releases (a String on older versions)
def buildDate = ReleaseInfo.getBuildDate()
def buildAgeDays = ''
try {
    def parsedBuildDate = (buildDate instanceof Date) ? buildDate : new java.text.SimpleDateFormat('MMMM d, yyyy', Locale.US).parse(buildDate as String)
    buildDate = parsedBuildDate.format('yyyy-MM-dd')
    buildAgeDays = ((new Date().time - parsedBuildDate.time) / (1000L * 60 * 60 * 24)) as long
} catch (Throwable ignored) {
}

def jvmMajorVersion = System.getProperty('java.specification.version', '').replaceFirst(/^1\./, '')

def releaseDetails = """\
Via ReleaseInfo:
- version: ${ReleaseInfo.getVersion()}
- version display name: ${_versionDisplayName}
- release info: ${ReleaseInfo.getReleaseInfo()}
- build number: ${ReleaseInfo.getBuildNumber()}
- build date: ${buildDate}${buildAgeDays != '' ? " (${buildAgeDays} days ago)" : ''}
- edition: ${communityEdition ? 'Community Edition (CE)' : 'Digital Experience Platform (DXP)'}
- release type: ${releaseType}
- update level: ${updateValue != null && updateValue != Integer.MAX_VALUE ? updateValue : 'n/a'}
- quarterly release: ${quarterlyRelease ? quarterlyLabel : 'n/a'}
- quarterly year: ${quarterlyYear ?: 'n/a'}
- quarterly quarter: ${quarterlyQuarter ?: 'n/a'}
- quarterly patch: ${quarterlyPatch ?: 'n/a'}
- LTS: ${quarterlyLts}
- JVM major version: ${jvmMajorVersion}"""

println("${UASUtils.toCSVLine('infra_liferay_release_type', releaseType, releaseDetails)}")
println("${UASUtils.toCSVLine('infra_liferay_edition', communityEdition ? 'CE' : 'DXP', communityEdition ? 'Liferay Portal Community Edition: DXP-only features (e.g. Search Experiences / Blueprints) are reported as n/a' : 'Liferay Digital Experience Platform')}")

// Is this script the right one for the running release?
def targetRelease = uasContext['targetRelease'] as String
def runningRelease = quarterlyRelease ? "${quarterlyYear}.${quarterlyQuarter}".toString() : '7.4'
def targetMatch = (runningRelease == targetRelease)
def targetMatchComment = targetMatch ?
        "Script '${uasContext['targetScriptFileName']}' targets ${targetRelease}${uasContext['targetReleaseLts'] ? ' (LTS)' : ''}, running ${_versionDisplayName}" :
        "WARNING: script '${uasContext['targetScriptFileName']}' targets ${targetRelease} but the running release is ${quarterlyRelease ? quarterlyLabel : _versionDisplayName}; use the script matching the running release (dxp_${quarterlyRelease ? runningRelease.toLowerCase().replace('.', '_') : '7_4'})"
println("${UASUtils.toCSVLine('infra_liferay_script_target_release', targetRelease, targetMatchComment)}")
println("${UASUtils.toCSVLine('infra_liferay_script_target_match', targetMatch, targetMatch ? 'OK' : targetMatchComment)}")
println("${UASUtils.toCSVLine('infra_liferay_update_level', (updateValue != null && updateValue != Integer.MAX_VALUE) ? updateValue : '', quarterlyRelease ? 'n/a for Quarterly Releases (they follow 7.4 Update 92)' : (communityEdition ? "CE GA${updateValue} (same code base as DXP 7.4 Update ${updateValue})" : 'Via ReleaseInfo::getVersionDisplayName'))}")
println("${UASUtils.toCSVLine('infra_liferay_build_age_days', buildAgeDays, "Days since build date '${buildDate}'")}")

// Portal schema version & module upgrade state (Release table)
try {
    def portalRelease = com.liferay.portal.kernel.service.ReleaseLocalServiceUtil.fetchRelease('portal')
    println("${UASUtils.toCSVLine('infra_portal_schema_version', portalRelease?.schemaVersion ?: '', "Via ReleaseLocalServiceUtil::fetchRelease('portal'), buildNumber: ${portalRelease?.buildNumber}, verified: ${portalRelease?.verified}")}")

    def allReleases = com.liferay.portal.kernel.service.ReleaseLocalServiceUtil.getReleases(-1, -1)
    // Release state 0 == ReleaseConstants.STATE_GOOD; anything else is a failed/pending upgrade or verify
    def failedReleases = allReleases.findAll { it.state != 0 }
    println("${UASUtils.toCSVLine('infra_upgrade_failed_modules_count', failedReleases.size(), "Release entries with state != STATE_GOOD (out of ${allReleases.size()}):\n${failedReleases.collect { " - ${it.servletContextName} { schemaVersion=${it.schemaVersion}, state=${it.state} }" }.join('\n')}")}")
} catch (Throwable t) {
    println("${UASUtils.toCSVLine('infra_portal_schema_version', '', "n/a - ${t}")}")
}

// Upgrade-relevant portal properties for 7.4 / Quarterly Releases
[
        infra_database_partition_enabled: 'database.partition.enabled',
        infra_cluster_link_enabled      : 'cluster.link.enabled',
        infra_upgrade_database_auto_run : 'upgrade.database.auto.run',
        infra_company_default_web_id    : 'company.default.web.id',
].each { csvKey, propertyKey ->
    println("${UASUtils.toCSVLine(csvKey, PropsUtil.get(propertyKey) ?: '', "Via PropsUtil.get('${propertyKey}')")}")
}

// Feature flags (feature.flag.*) are widely used on Quarterly Releases to enable beta / release features
try {
    def featureFlags = PropsUtil.getProperties('feature.flag.', false)
    def enabledFeatureFlags = featureFlags.findAll { (it.value as String).trim().equalsIgnoreCase('true') }.collect { it.key }.sort()
    println("${UASUtils.toCSVLine('infra_feature_flags_enabled_count', enabledFeatureFlags.size(), "Via PropsUtil.getProperties('feature.flag.'), enabled (=true) of ${featureFlags.size()} defined:\n${enabledFeatureFlags.collect { " - ${it}" }.join('\n')}")}")
} catch (Throwable t) {
    println("${UASUtils.toCSVLine('infra_feature_flags_enabled_count', '', "n/a - ${t}")}")
}

// Feature flags switched on per virtual instance (Instance Settings / System Settings > Feature Flags), via the
// FeatureFlagManager service: covers flags enabled in the UI, not only the feature.flag.* portal properties above
uasGuard(['infra_feature_flags_active_count']) {
    def ffContext = uasBundleContext()
    def ffReference = ffContext?.getServiceReference('com.liferay.portal.kernel.feature.flag.FeatureFlagManager')
    if (ffReference == null) {
        println("${UASUtils.toCSVLine('infra_feature_flags_active_count', '', 'n/a - FeatureFlagManager not available in this release (see infra_feature_flags_enabled_count)')}")
    } else {
        def ffManager = ffContext.getService(ffReference)
        try {
            def allFlags = { f -> true } as java.util.function.Predicate
            def enabledKeys = [] as Set
            def byType = [:].withDefault { 0 }
            def lines = []
            // Older 7.4 updates (e.g. DXP 7.4 U92) have no getFeatureFlags(): only getJSON(companyId), {"key": enabled}, no types
            def hasFeatureFlagObjects = ffManager.metaClass.respondsTo(ffManager, 'getFeatureFlags', [Long.TYPE, java.util.function.Predicate] as Object[])
            com.liferay.portal.kernel.service.CompanyLocalServiceUtil.getCompanies().each { company ->
                if (!hasFeatureFlagObjects) {
                    def json = com.liferay.portal.kernel.json.JSONFactoryUtil.createJSONObject(ffManager.getJSON(company.companyId))
                    json.keys().toList().findAll { json.getBoolean(it) }.sort().each { key ->
                        enabledKeys << key
                        byType['n/a (no flag types in this release)'] = byType['n/a (no flag types in this release)'] + 1
                        lines << " - ${company.webId} | n/a | ${key} | "
                    }
                    return
                }
                def enabled = ffManager.getFeatureFlags(company.companyId, allFlags).findAll { it.isEnabled() }
                enabled.sort { "${it.featureFlagType}-${it.key}" }.each { flag ->
                    enabledKeys << flag.key
                    byType[flag.featureFlagType.toString()] = byType[flag.featureFlagType.toString()] + 1
                    def title = ''
                    try {
                        title = flag.getTitle(company.locale) ?: ''
                    } catch (Throwable ignored) {
                    }
                    lines << " - ${company.webId} | ${flag.featureFlagType} | ${flag.key} | ${title}"
                }
            }
            println("${UASUtils.toCSVLine('infra_feature_flags_active_count', enabledKeys.size(), "Feature flags enabled (virtual instance | type | key | title), by type: ${byType.collect { "${it.key} ${it.value}" }.join(', ') ?: 'none'}:\n${lines.join('\n')}")}")
        } finally {
            ffContext.ungetService(ffReference)
        }
    }
}
   
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '1_infra.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')
        
        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__1_infra_groovy()
                
// the function 'invoke__1_infra_groovy' will be invoked at the very end of the 'ce_7_4-all.groovy'
// invoke__1_infra_groovy([ debug: false ])              
// END included '1_infra.groovy'

// BEGIN included '2_data.groovy'

// Imports for '2_data.groovy' (portal kernel only; classes of OSGi modules are loaded with uasClass)
import com.liferay.document.library.kernel.service.DLFileEntryLocalServiceUtil
import com.liferay.expando.kernel.model.ExpandoBridge
import com.liferay.expando.kernel.model.ExpandoTable
import com.liferay.expando.kernel.service.ExpandoTableLocalServiceUtil
import com.liferay.expando.kernel.util.ExpandoBridgeFactoryUtil
import com.liferay.exportimport.kernel.staging.StagingUtil
import com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil
import com.liferay.portal.kernel.dao.orm.QueryUtil
import com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil
import com.liferay.portal.kernel.security.auth.CompanyThreadLocal
import com.liferay.portal.kernel.service.ClassNameLocalServiceUtil
import com.liferay.portal.kernel.service.CompanyLocalServiceUtil
import com.liferay.portal.kernel.service.GroupLocalServiceUtil
import com.liferay.portal.kernel.service.LayoutFriendlyURLLocalServiceUtil
import com.liferay.portal.kernel.service.LayoutLocalServiceUtil
import com.liferay.portal.kernel.service.PortletPreferencesLocalServiceUtil
import com.liferay.portal.kernel.service.UserLocalServiceUtil
import com.liferay.portal.kernel.template.TemplateConstants
import com.liferay.portal.kernel.util.PrefsPropsUtil
import com.liferay.portal.kernel.util.Validator

// Wrapper function for '2_data.groovy'
def invoke__2_data_groovy(Map<String, Object> uasContext) {

    try {
        // Liferay version family this script was generated for: 7.0, 7.1, 7.2, 7.3 or 7.4 (7.4 GA/Updates and Quarterly Releases)
        def variant = '7.4'

        def DDMStructureLocalServiceUtil = uasClass('com.liferay.dynamic.data.mapping.service.DDMStructureLocalServiceUtil')
        def DDMTemplateLocalServiceUtil = uasClass('com.liferay.dynamic.data.mapping.service.DDMTemplateLocalServiceUtil')
        def JournalArticleLocalServiceUtil = uasClass('com.liferay.journal.service.JournalArticleLocalServiceUtil')

        def companies = CompanyLocalServiceUtil.getCompanies()
        def companyIds = companies*.companyId

        // Sites only (the groups table also holds one group per user, organization, ...)
        def sites = null
        def loadSites = {
            if (sites == null) {
                def siteQuery = GroupLocalServiceUtil.dynamicQuery()
                siteQuery.add(RestrictionsFactoryUtil.eq('site', true))
                siteQuery.addOrder(com.liferay.portal.kernel.dao.orm.OrderFactoryUtil.asc('name'))  // same order as GroupLocalServiceUtil::getGroups
                sites = GroupLocalServiceUtil.dynamicQuery(siteQuery)
            }
            return sites
        }

        // Counts and lists shared by several keys, each computed once
        def counts = [:]
        def countOf = { String name, Closure counter ->
            if (!counts.containsKey(name)) {
                counts[name] = counter()
            }
            return counts[name]
        }

        // DDM templates: custom web content templates (WC) and application display templates (ADT)
        def webContentTemplates = null
        def applicationDisplayTemplates = null
        def loadTemplates = {
            if (webContentTemplates == null) {
                def wcTemplateClassnameId = ClassNameLocalServiceUtil.getClassNameId('com.liferay.dynamic.data.mapping.model.DDMStructure')
                def defaultUserIds = companyIds.collect { companyId ->
                    try {
                        UserLocalServiceUtil.getGuestUserId(companyId)
                    } catch (MissingMethodException ignored) {
                        UserLocalServiceUtil.getDefaultUserId(companyId)
                    }
                }
                def wc = []
                def adt = []
                // A few columns per template instead of the template objects (with their script text), so that
                // installations with many templates do not fill the memory
                def templateQuery = DDMTemplateLocalServiceUtil.dynamicQuery()
                templateQuery.setProjection(ProjectionFactoryUtil.projectionList()
                        .add(ProjectionFactoryUtil.property('classNameId'))
                        .add(ProjectionFactoryUtil.property('templateKey'))
                        .add(ProjectionFactoryUtil.property('userId'))
                        .add(ProjectionFactoryUtil.property('language'))
                        .add(ProjectionFactoryUtil.property('templateId')))
                DDMTemplateLocalServiceUtil.dynamicQuery(templateQuery).each { row ->
                    def template = [classNameId: row[0] as long, templateKey: row[1] as String, userId: row[2] as long, language: row[3] as String,
                                    templateId: row[4] as long]
                    // Ignore BASIC-WEB-CONTENT
                    if (template.classNameId == wcTemplateClassnameId && template.templateKey != 'BASIC-WEB-CONTENT') {
                        wc << template
                    // Only show custom ADTs
                    } else if (!(template.userId in defaultUserIds)) {
                        adt << template
                    }
                }
                webContentTemplates = wc
                applicationDisplayTemplates = adt
            }
        }

        // Questions keys
        uasGuard(['data_companies_count']) {
            println UASUtils.toCSVLine("data_companies_count", "${CompanyLocalServiceUtil.getCompaniesCount()}", "")
        }
        uasGuard(['data_custom_application_display_templates_adt_count', 'data_custom_web_content_templates_wc_count']) {
            loadTemplates()
            println UASUtils.toCSVLine("data_custom_application_display_templates_adt_count", "${applicationDisplayTemplates.size()}", "")
            println UASUtils.toCSVLine("data_custom_web_content_templates_wc_count", "${webContentTemplates.size()}", "")
        }
        if (variant == '7.4') {
            println UASUtils.toCSVLine("data_ddm_contents_count", "", "n/a (deprecated in 7.4+)")
            uasGuard(['data_ddm_fields_count']) {
                println UASUtils.toCSVLine("data_ddm_fields_count", "${uasCount('DDMField') { uasClass('com.liferay.dynamic.data.mapping.service.DDMFieldLocalServiceUtil').getDDMFieldsCount() }}", "")
            }
        } else {
            uasGuard(['data_ddm_contents_count']) {
                println UASUtils.toCSVLine("data_ddm_contents_count", "${uasCount('DDMContent') { uasClass('com.liferay.dynamic.data.mapping.service.DDMContentLocalServiceUtil').getDDMContentsCount() }}", "") // this question keys is not present in 7.4 script
            }
        }
        uasGuard(['data_ddm_structures_count']) {
            println UASUtils.toCSVLine("data_ddm_structures_count", "${DDMStructureLocalServiceUtil.getDDMStructuresCount()}", "")
        }
        uasGuard(['data_ddm_templates_count']) {
            println UASUtils.toCSVLine("data_ddm_templates_count", "${DDMTemplateLocalServiceUtil.getDDMTemplatesCount()}", "")
        }
        uasGuard(['data_dl_files_count']) {
            println UASUtils.toCSVLine("data_dl_files_count", "${uasCount('DLFileEntry') { DLFileEntryLocalServiceUtil.getDLFileEntriesCount() }}", "")
        }
        if (variant != '7.0') {
            uasGuard(['data_fragments_count']) {
                println UASUtils.toCSVLine("data_fragments_count", "${uasClass('com.liferay.fragment.service.FragmentEntryLocalServiceUtil').getFragmentEntriesCount()}", "")
            }
        }
        uasGuard(['data_journal_articles_count']) {
            println UASUtils.toCSVLine("data_journal_articles_count", "${uasCount('JournalArticle') { JournalArticleLocalServiceUtil.getJournalArticlesCount() }}", "")
        }
        uasGuard(['data_layouts_count']) {
            println UASUtils.toCSVLine("data_layouts_count", "${countOf('layouts') { uasCount('Layout') { LayoutLocalServiceUtil.getLayoutsCount() } }}", "")
        }
        uasGuard(['data_layouts_friendly_url_count']) {
            println UASUtils.toCSVLine("data_layouts_friendly_url_count", "${uasCount('LayoutFriendlyURL') { LayoutFriendlyURLLocalServiceUtil.getLayoutFriendlyURLsCount() }}", "")
        }
        if (variant != '7.0') {
            uasGuard(['data_page_templates_count']) {
                println UASUtils.toCSVLine("data_page_templates_count", "${uasClass('com.liferay.layout.page.template.service.LayoutPageTemplateEntryLocalServiceUtil').getLayoutPageTemplateEntriesCount()}", "")
            }
        }
        uasHeavyGuard(['data_used_custom_portlets_count', 'data_used_liferay_portlets_count']) {
            // Distinct portlet IDs only, instead of loading every portlet preferences row into memory
            def portletIdQuery = PortletPreferencesLocalServiceUtil.dynamicQuery()
            portletIdQuery.setProjection(ProjectionFactoryUtil.distinct(ProjectionFactoryUtil.property('portletId')))
            def portletIds = PortletPreferencesLocalServiceUtil.dynamicQuery(portletIdQuery).collect {
                (it as String) - ~/_INSTANCE.*/
            }.unique().sort()
            def liferayPortlets = portletIds.findAll { it.contains('liferay') }
            def customPortlets = portletIds.findAll { !it.contains('liferay') }
            println UASUtils.toCSVLine("data_used_custom_portlets_count", "${customPortlets.size()}", "\n${customPortlets.collect { "      * ${it}" }.join('\n')}")
            println UASUtils.toCSVLine("data_used_liferay_portlets_count", "${liferayPortlets.size()}", "\n${liferayPortlets.collect { "      * ${it}" }.join('\n')}")
        }
        println UASUtils.toCSVLine("data_user_private_pages_enabled", "${com.liferay.portal.kernel.util.PropsUtil.get('layout.user.private.layouts.enabled')}", "")
        println UASUtils.toCSVLine("data_user_public_pages_enabled", "${com.liferay.portal.kernel.util.PropsUtil.get('layout.user.public.layouts.enabled')}", "")
        uasGuard(['data_users_count', 'data_users_layouts_count', 'data_custom_layouts_count']) {
            def usersCount = countOf('users') { uasCount('User_') { UserLocalServiceUtil.getUsersCount() } }
            def layoutsCount = countOf('layouts') { uasCount('Layout') { LayoutLocalServiceUtil.getLayoutsCount() } }
            println UASUtils.toCSVLine("data_users_count", "${usersCount}", "")

            if (layoutsCount > usersCount) {
                println UASUtils.toCSVLine("data_users_layouts_count", "${(usersCount * 2)}", "")
                println UASUtils.toCSVLine("data_custom_layouts_count", "${(layoutsCount - (usersCount * 2))}", "")
            }
        }

        // There may be many more, but ROM calculator only asks about VM and FTL, so only make sure these are put as CSV lines
        def ddmTemplatesSupportedLangs = [TemplateConstants.LANG_TYPE_VM, TemplateConstants.LANG_TYPE_FTL]
        uasGuard(ddmTemplatesSupportedLangs.collect { "data_wc_templates_by_lang_${it}_count".toString() } +
                ddmTemplatesSupportedLangs.collect { "data_adt_templates_by_lang_${it}_count".toString() }) {
            loadTemplates()
            def webContentTemplatesByLang = webContentTemplates.groupBy { it.language }
            ddmTemplatesSupportedLangs.each {
                webContentTemplatesByLang.putIfAbsent(it, Collections.emptyList())
            }
            def adtTemplatesByLang = applicationDisplayTemplates.groupBy { it.language }
            ddmTemplatesSupportedLangs.each {
                adtTemplatesByLang.putIfAbsent(it, Collections.emptyList())
            }

            webContentTemplatesByLang.each { lang, templates ->
                println UASUtils.toCSVLine(
                        "data_wc_templates_by_lang_${lang}_count", templates.size(),
                        "Custom WC templates with '${lang}' as the language:\n${templates.collect { " - ${DDMTemplateLocalServiceUtil.fetchDDMTemplate(it.templateId)?.nameCurrentValue} { templateKey=${it.templateKey}, templateId=${it.templateId} }" }.join('\n')}")
            }

            adtTemplatesByLang.each { lang, templates ->
                println UASUtils.toCSVLine(
                        "data_adt_templates_by_lang_${lang}_count", templates.size(),
                        "Custom ADT templates with '${lang}' as the language:\n${templates.collect { " - ${DDMTemplateLocalServiceUtil.fetchDDMTemplate(it.templateId)?.nameCurrentValue} { templateKey=${it.templateKey}, templateId=${it.templateId} }" }.join('\n')}")
            }
        }

        def liveGroups = [:]
        def liveGroupOf = { group ->
            if (!liveGroups.containsKey(group.groupId)) {
                def liveGroup = group
                try {
                    liveGroup = StagingUtil.getLiveGroup(group) ?: group
                } catch (Throwable ignored) {
                    try {
                        liveGroup = StagingUtil.getLiveGroup(group.groupId) ?: group
                    } catch (Throwable ignored2) {
                    }
                }
                liveGroups[group.groupId] = liveGroup
            }
            return liveGroups[group.groupId]
        }

        uasGuard(['data_sites_count', 'data_sites_details']) {
            def siteDetails = '' << ''
            def childGroupCount = 0

            siteDetails <<= "type, companyId, groupId, friendlyURL, name, staging, parent site name"

            loadSites().each { site ->
                def parentGroupName = "N/A"
                def type = "PARENT_GROUP"
                def parentGroupId = site.parentGroupId

                if (!parentGroupId == 0) {
                    type = "CHILD_GROUP"
                    parentGroupName = GroupLocalServiceUtil.getGroup(parentGroupId).getName()
                    childGroupCount++
                }

                siteDetails <<= "\n\t${type}, ${site.companyId}, ${site.groupId}, ${site.friendlyURL}, ${site.nameCurrentValue}, ${liveGroupOf(site).staged}, ${parentGroupName}"
            }

            // data_sites_count
            def siteSize = sites.size()
            println UASUtils.toCSVLine('data_sites_count', "${siteSize}", "${siteDetails.toString()}")
            println UASUtils.toCSVLine('data_sites_details', "", "${siteSize - childGroupCount} Parent Sites, ${childGroupCount} Child Sites")
        }

        uasGuard(['data_staging_enabled']) {
            // data_staging_enabled
            println UASUtils.toCSVLine('data_staging_enabled', "${loadSites().any { liveGroupOf(it).staged }}", 'see data_sites_count for more details')
        }

        if (variant == '7.3') {
            uasGuard(['data_app_builder_apps_count']) {
                // data_app_builder_apps_count
                def appBuilderClass = uasClass('com.liferay.app.builder.service.AppBuilderAppLocalServiceUtil')
                println UASUtils.toCSVLine('data_app_builder_apps_count', appBuilderClass ? "${appBuilderClass.getAppBuilderAppsCount()}" : '',
                        appBuilderClass ? '' : 'n/a - App Builder not available')
            }
        }

        // data_file_store_method
        println UASUtils.toCSVLine('data_file_store_method', com.liferay.portal.kernel.util.PropsUtil.get('dl.store.impl'), "")
        // data_live_users_enabled
        println UASUtils.toCSVLine('data_live_users_enabled', com.liferay.portal.kernel.util.PropsUtil.get('live.users.enabled'), "")

        uasGuard(['data_google_maps_integration']) {
            // data_google_maps_integration
            def googleMapsIntegration = false
            def mapProviderKey = "MAP_PROVIDER_KEY"
            def googleMapsKey = "GoogleMaps"

            // Enabled via Site Settings - Advanced Tab (only groups whose settings mention the map provider)
            def mapQuery = GroupLocalServiceUtil.dynamicQuery()
            mapQuery.add(RestrictionsFactoryUtil.like('typeSettings', "%${mapProviderKey}%".toString()))
            for (def group : GroupLocalServiceUtil.dynamicQuery(mapQuery)) {
                def typeSettings = group.getTypeSettingsProperty(mapProviderKey)

                if (!Validator.isBlank(typeSettings) && typeSettings == googleMapsKey) {
                    googleMapsIntegration = true
                }
            }

            // Enabled via Instance Settings --> Miscellaneous
            for (def companyId : companyIds) {
                def companyPortletPreferences = PrefsPropsUtil.getPreferences(companyId)

                def mapsIntegrationProperty = companyPortletPreferences.getValue(mapProviderKey, null)

                if (mapsIntegrationProperty == googleMapsKey) {
                    googleMapsIntegration = true
                }
            }

            println UASUtils.toCSVLine('data_google_maps_integration', "${googleMapsIntegration}", "")
        }

        uasGuard(['expando_count', 'expando_tables_info']) {
            // Expando Fields
            int expandoTablesCount = 0
            String expandoTableDetails = "ExpandoClassName, ExpandoColumnsCount"
            List<ExpandoTable> expandoTables =
                    ExpandoTableLocalServiceUtil.getExpandoTables(QueryUtil.ALL_POS, QueryUtil.ALL_POS)

            for (e in expandoTables) {
                try {
                    String expandoClassName =
                            ClassNameLocalServiceUtil.fetchByClassNameId(e.getClassNameId()).getClassName()

                    ExpandoBridge expandoBridge =
                            ExpandoBridgeFactoryUtil.getExpandoBridge(CompanyThreadLocal.getCompanyId(), expandoClassName, 0L)

                    if (expandoBridge.getAttributes().size() > 0) {
                        expandoTableDetails <<= "\n\t${expandoClassName}, ${expandoBridge.getAttributes().size()}"
                        expandoTablesCount++
                    }
                } catch (Throwable ignored) {
                    // a single broken expando table must not hide the others
                }
            }

            println UASUtils.toCSVLine('expando_count', "${expandoTablesCount}", "")
            println UASUtils.toCSVLine('expando_tables_info', "", "${expandoTableDetails.toString()}")
        }

        if (variant == '7.4') {
            // Additional 7.4 / Quarterly Release data points
            [
                    [key: 'data_forms_count', className: 'com.liferay.dynamic.data.mapping.service.DDMFormInstanceLocalServiceUtil', method: 'getDDMFormInstancesCount', table: 'DDMFormInstance', comment: 'Via DDMFormInstanceLocalServiceUtil::getDDMFormInstancesCount'],
                    [key: 'data_form_records_count', className: 'com.liferay.dynamic.data.mapping.service.DDMFormInstanceRecordLocalServiceUtil', method: 'getDDMFormInstanceRecordsCount', table: 'DDMFormInstanceRecord', comment: 'Via DDMFormInstanceRecordLocalServiceUtil::getDDMFormInstanceRecordsCount'],
                    [key: 'data_layout_page_template_structures_count', className: 'com.liferay.layout.page.template.service.LayoutPageTemplateStructureLocalServiceUtil', method: 'getLayoutPageTemplateStructuresCount', table: 'LayoutPageTemplateStructure', comment: 'Content pages / page templates / master pages structures, via LayoutPageTemplateStructureLocalServiceUtil'],
                    [key: 'data_asset_entries_count', className: 'com.liferay.asset.kernel.service.AssetEntryLocalServiceUtil', method: 'getAssetEntriesCount', table: 'AssetEntry', comment: 'Via AssetEntryLocalServiceUtil::getAssetEntriesCount'],
                    [key: 'data_dl_file_versions_count', className: 'com.liferay.document.library.kernel.service.DLFileVersionLocalServiceUtil', method: 'getDLFileVersionsCount', table: 'DLFileVersion', comment: 'Via DLFileVersionLocalServiceUtil::getDLFileVersionsCount'],
                    [key: 'data_organizations_count', className: 'com.liferay.portal.kernel.service.OrganizationLocalServiceUtil', method: 'getOrganizationsCount', table: 'Organization_', comment: 'Via OrganizationLocalServiceUtil::getOrganizationsCount'],
                    [key: 'data_user_groups_count', className: 'com.liferay.portal.kernel.service.UserGroupLocalServiceUtil', method: 'getUserGroupsCount', table: 'UserGroup', comment: 'Via UserGroupLocalServiceUtil::getUserGroupsCount'],
                    [key: 'data_roles_count', className: 'com.liferay.portal.kernel.service.RoleLocalServiceUtil', method: 'getRolesCount', table: 'Role_', comment: 'Via RoleLocalServiceUtil::getRolesCount'],
                    [key: 'data_virtual_hosts_count', className: 'com.liferay.portal.kernel.service.VirtualHostLocalServiceUtil', method: 'getVirtualHostsCount', table: 'VirtualHost', comment: 'Via VirtualHostLocalServiceUtil::getVirtualHostsCount'],
            ].each { check ->
                uasGuard([check.key]) {
                    def clazz = uasClass(check.className)
                    if (clazz == null) {
                        println UASUtils.toCSVLine(check.key, '', "n/a - ${check.className} not available in this release")
                    } else {
                        println UASUtils.toCSVLine(check.key, "${uasCount(check.table) { clazz."${check.method}"() }}", check.comment)
                    }
                }
            }
        }
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '2_data.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')

        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__2_data_groovy()

// the function 'invoke__2_data_groovy' will be invoked at the very end of the 'ce_7_4-all.groovy'
// invoke__2_data_groovy([ debug: false ])
// END included '2_data.groovy'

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

// the function 'invoke__3_database_info_groovy' will be invoked at the very end of the 'ce_7_4-all.groovy'
// invoke__3_database_info_groovy([ debug: false ])
// END included '3_database_info.groovy'

// BEGIN included '4_custom_code.groovy'  

// Imports for '4_custom_code.groovy' 
import com.liferay.portal.deploy.DeployUtil
import com.liferay.portal.deploy.auto.PluginAutoDeployListenerHelper
import com.liferay.portal.kernel.dao.orm.QueryUtil
import com.liferay.portal.kernel.model.LayoutTemplate
import com.liferay.portal.kernel.model.Release
import com.liferay.portal.kernel.model.ReleaseConstants
import com.liferay.portal.kernel.plugin.PluginPackage
import com.liferay.portal.kernel.service.LayoutTemplateLocalServiceUtil
import com.liferay.portal.kernel.service.PortletServiceUtil
import com.liferay.portal.kernel.service.ReleaseLocalServiceUtil
import com.liferay.portal.kernel.service.ThemeLocalServiceUtil
import com.liferay.portal.kernel.template.TemplateConstants
import com.liferay.portal.kernel.util.PortalUtil
import com.liferay.portal.kernel.xml.Document
import com.liferay.portal.kernel.xml.SAXReaderUtil
import com.liferay.portal.kernel.zip.ZipFileUtil
import com.liferay.portal.plugin.PluginPackageUtil
import com.liferay.portal.util.PropsValues
import org.osgi.framework.Bundle
import org.osgi.framework.BundleContext
import org.osgi.framework.FrameworkUtil
              
// Wrapper function for '4_custom_code.groovy'
def invoke__4_custom_code_groovy(Map<String, Object> uasContext) {

    try {
//__GRADLE_COMMENT__ import com.liferay.portal.deploy.DeployUtil
//__GRADLE_COMMENT__ import com.liferay.portal.deploy.auto.PluginAutoDeployListenerHelper
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.orm.QueryUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.model.LayoutTemplate
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.model.Release
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.model.ReleaseConstants
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.plugin.PluginPackage
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.service.LayoutTemplateLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.service.PortletServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.service.ReleaseLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.service.ThemeLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.template.TemplateConstants
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.PortalUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.xml.Document
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.xml.SAXReaderUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.zip.ZipFileUtil
//__GRADLE_COMMENT__ import com.liferay.portal.plugin.PluginPackageUtil
//__GRADLE_COMMENT__ import com.liferay.portal.util.PropsValues
//__GRADLE_COMMENT__ import org.osgi.framework.Bundle
//__GRADLE_COMMENT__ import org.osgi.framework.BundleContext
//__GRADLE_COMMENT__ import org.osgi.framework.FrameworkUtil

// 'uasContext' is a parameter to the wrapper function for this script when combining it with the others;
// see build.gradle -> buildTopicScriptsForSourceSet / buildCombinedScriptsForSourceSet
def uasUtils = new UASUtils(this, uasContext)

// 7.0 vs 7.1+ differences
// PropsValues: Constants are present in 7.1+
// Read the constants defensively, falling back to the raw portal properties, in case a constant
// is removed in a given 7.4 Update / Quarterly Release
def _propsValue = { String constantName, String propertyKey ->
    try {
        return PropsValues."${constantName}" as String
    } catch (Throwable ignored) {
        return com.liferay.portal.kernel.util.PropsUtil.get(propertyKey)
    }
}
String _PROPS_VALUES_MODULE_FRAMEWORK_BASE_DIR =
        _propsValue('MODULE_FRAMEWORK_BASE_DIR', 'module.framework.base.dir')
String _PROPS_VALUES_MODULE_FRAMEWORK_MARKETPLACE_DIR =
        _propsValue('MODULE_FRAMEWORK_MARKETPLACE_DIR', 'module.framework.marketplace.dir')
String _PROPS_VALUES_MODULE_FRAMEWORK_MODULES_DIR =
        _propsValue('MODULE_FRAMEWORK_MODULES_DIR', 'module.framework.modules.dir')
String _PROPS_VALUES_MODULE_FRAMEWORK_WAR_DIR =
        _propsValue('MODULE_FRAMEWORK_WAR_DIR', 'module.framework.war.dir')

// LayoutTemplateLocalServiceUtil
def _LayoutTemplateLocalServiceUtil_getLangType = { LayoutTemplate it ->
    // Method is present in 7.1+
    return LayoutTemplateLocalServiceUtil.getLangType(it.layoutTemplateId, it.standard, it.themeId)
}

// WARs shipped with the product are installed from 'osgi/portal-war' (or from an .lpkg / 'osgi/marketplace'),
// custom WARs from 'osgi/war' / the deploy folder. Quarterly Releases keep adding stock themes (cms-theme,
// ai-hub-theme, ...), so classify by install location instead of relying on a fixed list of names only.
Map<String, String> _contextPathToBundleLocation = [:]
try {
    com.liferay.portal.kernel.module.util.SystemBundleUtil.getBundleContext().bundles.each { b ->
        def webContextPath = b.headers.get('Web-ContextPath')
        if (webContextPath) {
            _contextPathToBundleLocation[(webContextPath as String).replaceFirst('^/', '')] = b.location
        }
    }
} catch (Throwable t) {
    uasUtils.debug "Unable to map web context paths to bundle locations: ${t}"
}
def _isLiferayShippedPlugin = { plugin ->
    def location = _contextPathToBundleLocation[plugin?.context?.toString()?.replaceFirst('^/', '')] ?: ''
    return plugin?.groupId == 'liferay' &&
            (location.contains('/osgi/portal-war/') || location.contains('.lpkg') || location.contains('/osgi/marketplace/'))
}

def allUniqueInstalledPlugins =
        uasInstalledPluginPackages().sort().reverse().unique { it.moduleId }


// custom_code_all_installed_plugins_count

println UASUtils.toCSVLine(
        'custom_code_all_installed_plugins_count', allUniqueInstalledPlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages, custom ones and also the ones from 'liferay':\n${allUniqueInstalledPlugins.collect { " - ${it}" }.join('\n')}")


uasUtils.debugCSVLine "allUniqueInstalledPlugins (${allUniqueInstalledPlugins.size()})", """${allUniqueInstalledPlugins.collect { "* ${it}\n${it.properties.collect { "  - ${it.key}: ${it.value}" }.join('\n')}" }.join('\n')}"""

// custom_code_marketplace_lpkg_override_modules_count
// custom_code_static_lpkg_override_modules_count

// 'osgi/marketplace/override' by default
def marketplaceLpkgOverrideModulesDir = new File(_PROPS_VALUES_MODULE_FRAMEWORK_MARKETPLACE_DIR, 'override')

// 'osgi/static' by default; based on README.md in osgi/marketplace/override, it's
def staticLpkgOverrideModulesDir = new File(_PROPS_VALUES_MODULE_FRAMEWORK_BASE_DIR, 'static')

uasUtils.debugCSVLine 'marketplaceLpkgOverrideModulesDir', marketplaceLpkgOverrideModulesDir.absolutePath
uasUtils.debugCSVLine 'staticLpkgOverrideModulesDir', staticLpkgOverrideModulesDir.absolutePath

[
        custom_code_marketplace_lpkg_override_modules_count: marketplaceLpkgOverrideModulesDir,
        custom_code_static_lpkg_override_modules_count     : staticLpkgOverrideModulesDir
].each { csvKey, overrideDir ->
    def overridesCount
    def comment

    if (overrideDir.isDirectory()) {
        def overrideModules =
                overrideDir.listFiles().findAll {
                    it.name.endsWith('.jar') || it.name.endsWith('.war')
                }

        overridesCount = overrideModules.size()
        comment = "Counted by listing the '${overrideDir}' directory (*.jar, *.war):\n${overrideModules.collect { " - ${it.name}" }.join('\n')}"
    } else {
        overridesCount = 0
        comment = "The '${overrideDir}' directory does not exist."
    }

    println UASUtils.toCSVLine(csvKey, overridesCount, comment)
}
// Hooks

// https://github.com/liferay/liferay-portal/blob/7.2.x/modules/apps/marketplace/marketplace-service/src/main/java/com/liferay/marketplace/service/impl/AppLocalServiceImpl.java#L133
def LIFERAY_HOOK_XML_WEBAPP_PATH = 'WEB-INF/liferay-hook.xml'
def customHookPlugins = []

uasGuard(['custom_code_hook_plugins_count']) {

def pureHookPlugins = allUniqueInstalledPlugins.findAll {
    'hook' in it.types
}

def portletPluginsWithHooks = allUniqueInstalledPlugins.findAll {
    'portlet' in it.types
}.findAll {
    def contextName = it.context

    // since 7.0, the .war is _not_ (deployed as a directory) in tomcat/webapps, but stays (as a .war file) in 'osgi/war'

    File warAppServerAutoDeployPath = new File(DeployUtil.getAutoDeployDestDir(), contextName)
    File warOsgiPath = new File(_PROPS_VALUES_MODULE_FRAMEWORK_WAR_DIR, "${contextName}.war")

    File contextDirOrFile
    def isHook = false

    if (warAppServerAutoDeployPath.isDirectory()) {
        contextDirOrFile = warAppServerAutoDeployPath

        uasUtils.debug "'${warAppServerAutoDeployPath}' is an existing directory, checking hook inside of it"
    } else if (warOsgiPath.isFile()) {
        contextDirOrFile = warOsgiPath

        uasUtils.debug "'${warOsgiPath}' is an existing file, checking hook inside of it"
    } else {
        uasUtils.debug "Neither '${warAppServerAutoDeployPath}' is an existing directory nor '${warOsgiPath}' is an existing file, _not_ checking hook inside of '${contextName}'"
    }

    if (contextDirOrFile) {
        // PluginAutoDeployListenerHelper::isHookPlugin ignores the hook inside if it's also a portlet plugin
        // (seems to be exclusive detection), so check for the XML file directly
        isHook = new PluginAutoDeployListenerHelper(contextDirOrFile).isMatchingFile(LIFERAY_HOOK_XML_WEBAPP_PATH, false)

        uasUtils.debug "'${contextName}': isHook= ${isHook}"
    }

    return isHook
}

// There may be even hooks from Liferay, example: liferay/saml-hook
// TODO developers might leave 'groupId == liferay' even for their custom hooks, because it's typically generated this way by the hook template (plugins SDK / Blae archetype). We might inadvertently exclude these custom plugins, by mistake.
def hookPlugins = (pureHookPlugins + portletPluginsWithHooks).unique { it.moduleId }
def liferayHookPlugins = hookPlugins.findAll { it.groupId == 'liferay' || _isLiferayShippedPlugin(it) }
customHookPlugins = hookPlugins.findAll { !(it.moduleId in liferayHookPlugins*.moduleId) }

uasUtils.debugCSVLine 'hookPlugins', hookPlugins
uasUtils.debugCSVLine 'liferayHookPlugins', liferayHookPlugins

println UASUtils.toCSVLine(
        'custom_code_hook_plugins_count', customHookPlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages, excluding ${liferayHookPlugins.size} authored by 'liferay' (${liferayHookPlugins*.moduleId}):\n${customHookPlugins.collect { " - ${it.moduleId}" }.join('\n')}")


// Portlets

}

uasGuard(['custom_code_portlet_plugins_count', 'custom_code_portlets_count']) {
def portletPlugins = allUniqueInstalledPlugins.findAll {
    'portlet' in it.types
}

def defaultPluginsList = [~/liferay\/saml-hook\/\d*\.\d*\.\d*\.\d*\/war/]
def liferayPortletPlugins = [];

portletPlugins.each { plugin ->
    if (defaultPluginsList.find { plugin.moduleId.matches(it.pattern()) } || _isLiferayShippedPlugin(plugin)) {
        liferayPortletPlugins.add(plugin)
    }
}

def customPortletPlugins = portletPlugins.findAll { !(it.moduleId in liferayPortletPlugins*.moduleId) }

uasUtils.debugCSVLine 'portletPlugins', portletPlugins
uasUtils.debugCSVLine 'liferayPortletPlugins', liferayPortletPlugins

println UASUtils.toCSVLine(
        'custom_code_portlet_plugins_count', customPortletPlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages, excluding ${liferayPortletPlugins.size()} authored by 'liferay' (${liferayPortletPlugins}):\n${customPortletPlugins.collect { " - ${it.moduleId}" }.join('\n')}")


def portlets = PortletServiceUtil.getWARPortlets()

// the output would be huge, so omit it
//uasUtils.debugCSVLine 'portlets', portlets

def liferayPortlets =
        portlets.findAll {
            it.portlet_name.startsWith('com_liferay_') ||
                    it.portlet_name.startsWith('com.liferay.') ||
                    liferayPortletPlugins.find { liferayPlugin ->
                        it.servlet_context_name == liferayPlugin.context
                    } ||
                    it.servlet_context_name == 'hello-soy-web' // present in 7.0-ga1
        }

def customPortlets =
        portlets.findAll {
            !liferayPortlets.find { lfrPortlet ->
                it.portlet_name == lfrPortlet.portlet_name && it.servlet_context_name == lfrPortlet.servlet_context_name
            }
        }

//uasUtils.debugCSVLine 'portlets', portlets
//uasUtils.debugCSVLine 'liferayPortlets', liferayPortlets

// Typically around 150 from liferay, so just list the count of excluded ones
println UASUtils.toCSVLine(
        'custom_code_portlets_count', customPortlets.size(),
        "Via PortletServiceUtil::getWARPortlets, excluding ${liferayPortlets.size()} authored by 'liferay':\n${customPortlets.collect { " - ${it.portlet_name} { servletContextName=${it.servlet_context_name} }" }.join('\n')}")


// Layout templates

}

uasGuard(['custom_code_layout_template_plugins_count', 'custom_code_layout_templates_count', 'custom_code_layout_templates_by_lang_vm_count', 'custom_code_layout_templates_by_lang_ftl_count']) {
def liferayLayoutTemplatePackages = [] // the stock ones seem not to be placed inside a "plugin"?
uasUtils.debugCSVLine 'liferayLayoutTemplatePackages', liferayLayoutTemplatePackages

def layoutTemplatePlugins = allUniqueInstalledPlugins.findAll {
    'layout-template' in it.types || it.name.endsWith('-layout-template')
}
def customLayoutTemplatePlugins =
        layoutTemplatePlugins.findAll {
            !(it.moduleId in liferayLayoutTemplatePackages*.moduleId)
        }

println UASUtils.toCSVLine(
        'custom_code_layout_template_plugins_count', customLayoutTemplatePlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages, excluding ${liferayLayoutTemplatePackages.size()} authored by 'liferay' (${liferayLayoutTemplatePackages}):\n${customLayoutTemplatePlugins.collect { " - ${it.moduleId}" }.join('\n')}")


// TODO this does list layout-templates installed as part of a -theme plugin
def layoutTemplates = LayoutTemplateLocalServiceUtil.getLayoutTemplates()
def liferayLayoutTemplates =
        layoutTemplates.findAll { it.pluginPackage.groupId == 'liferay' || it.servletContextName == PortalUtil.getServletContextName() }

uasUtils.debugCSVLine 'liferayLayoutTemplates', liferayLayoutTemplates*.layoutTemplateId

def customLayoutTemplates =
        layoutTemplates.findAll {
            null == liferayLayoutTemplates.find { liferayTemplate ->
                it.servletContextName == liferayTemplate.servletContextName &&
                        it.layoutTemplateId == liferayTemplate.layoutTemplateId
            }
        }

println UASUtils.toCSVLine(
        'custom_code_layout_templates_count', customLayoutTemplates.size(),
        "Via LayoutTemplateLocalServiceUtil::getLayoutTemplates, excluding ${liferayLayoutTemplates.size()} authored by 'liferay' (${liferayLayoutTemplates*.layoutTemplateId}):\n${customLayoutTemplates.collect { " - ${it.name} { layoutTemplateId=${it.layoutTemplateId}, servletContextName=${it.servletContextName} }" }.join('\n')}")

// as in LayoutTemplateLocalServiceImpl::supportedLangTypes
def layoutTemplatesSupportedLangs = [TemplateConstants.LANG_TYPE_VM, TemplateConstants.LANG_TYPE_FTL]

def customLayoutTemplatesByLang =
        customLayoutTemplates.groupBy {
            _LayoutTemplateLocalServiceUtil_getLangType(it)
        }
layoutTemplatesSupportedLangs.each {
    customLayoutTemplatesByLang.putIfAbsent(it, Collections.emptyList())
}

customLayoutTemplatesByLang.each { lang, langLayoutTemplates ->
    println UASUtils.toCSVLine(
            "custom_code_layout_templates_by_lang_${lang}_count", langLayoutTemplates.size(),
            "Custom layout templates with '${lang}' as the language:\n${langLayoutTemplates.collect { " - ${it.name} { layoutTemplateId=${it.layoutTemplateId}, servletContextName=${it.servletContextName} }" }.join('\n')}")
}

// OSGi Modules

}

uasGuard(['custom_code_osgi_modules_count']) {
def customOSGiModulesDir = new File(_PROPS_VALUES_MODULE_FRAMEWORK_MODULES_DIR)
def customOSGiModules = (customOSGiModulesDir.listFiles() ?: []).findAll { it.name.endsWith('.jar') }

uasUtils.debugCSVLine 'customOSGiModulesDir', customOSGiModulesDir.absolutePath

println UASUtils.toCSVLine(
        'custom_code_osgi_modules_count', customOSGiModules.size(),
        "Counted by listing the '${customOSGiModulesDir}' directory (*.jar):\n${customOSGiModules.collect { " - ${it.name}" }.join('\n')}"
)

// Themes

}

uasGuard(['custom_code_theme_plugins_count', 'custom_code_themes_count', 'custom_code_themes_by_lang_vm_count', 'custom_code_themes_by_lang_ftl_count', 'custom_code_themes_by_lang_jsp_count']) {
def themePlugins = allUniqueInstalledPlugins.findAll {
    'theme' in it.types
}

def defaultThemesList = [~/liferay\/speedwell-theme\/\d*\.\d*\.\d*\/war/, ~/liferay\/minium-theme\/\d*\.\d*\.\d*\/war/, ~/liferay\/dialect-theme\/\d*\.\d*\.\d*\/war/, ~/liferay\/classic-theme\/\d*\.\d*\.\d*\/war/, ~/liferay\/admin-theme\/\d*\.\d*\.\d*\/war/, ~/liferay\/cms-theme\/\d*\.\d*\.\d*\/war/]
def liferayThemePluginPackages = [];

themePlugins.each { theme ->
    if (defaultThemesList.find { theme.moduleId.matches(it.pattern()) } || _isLiferayShippedPlugin(theme)) {
        liferayThemePluginPackages.add(theme)
    }
}

def liferayThemeServletContexts = liferayThemePluginPackages.collect { it.context }

uasUtils.debugCSVLine 'liferayThemePluginPackages', liferayThemePluginPackages
uasUtils.debugCSVLine 'liferayThemeServletContexts', liferayThemeServletContexts

def customThemePlugins = themePlugins.findAll { !(it.moduleId in liferayThemePluginPackages*.moduleId) }

println UASUtils.toCSVLine(
        'custom_code_theme_plugins_count', customThemePlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages, excluding ${liferayThemePluginPackages.size()} authored by 'liferay' (${liferayThemePluginPackages*.moduleId}):\n${customThemePlugins.collect { " - ${it.moduleId}" }.join('\n')}")

def themes = ThemeLocalServiceUtil.getWARThemes()

def liferayThemeIds = themes.findAll { it.servletContextName in liferayThemeServletContexts }.collect { it.themeId }
uasUtils.debugCSVLine 'liferayThemeIds', liferayThemeIds

def customThemes = themes.findAll { !(it.themeId in liferayThemeIds) }

println UASUtils.toCSVLine(
        'custom_code_themes_count', customThemes.size(),
        "Via ThemeLocalServiceUtil::getWARThemes, excluding ${liferayThemeIds.size()} authored by 'liferay' (${liferayThemeIds}):\n${customThemes.collect { " - ${it.name} { themeId=${it.themeId}, servletContextName=${it.servletContextName} }" }.join('\n')}")

def themesSupportedLangs =
        [TemplateConstants.LANG_TYPE_VM, TemplateConstants.LANG_TYPE_FTL, 'jsp']

def customThemesByLang = customThemes.groupBy { it.templateExtension }
themesSupportedLangs.each { customThemesByLang.putIfAbsent(it, Collections.emptyList()) }

customThemesByLang.each { lang, langThemes ->
    println UASUtils.toCSVLine(
            "custom_code_themes_by_lang_${lang}_count", langThemes.size(),
            "Custom themes with '${lang}' as the language:\n${langThemes.collect { " - ${it.name} { themeId=${it.themeId}, servletContextName=${it.servletContextName} }" }.join('\n')}")
}

// Webs

}

uasGuard(['custom_code_web_plugins_count']) {
def webPlugins = allUniqueInstalledPlugins.findAll {
    'web' in it.types || it.name.endsWith('-web')
}

println UASUtils.toCSVLine(
        'custom_code_web_plugins_count', webPlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages:\n${webPlugins.collect { " - ${it.moduleId}" }.join('\n')}")


// Features of Liferay Hook extension point

}

uasGuard(['custom_code_hook_extensions_custom_jsp', 'custom_code_hook_extensions_servlet_filters', 'custom_code_hook_extensions_struts_actions', 'custom_code_hook_extensions_indexer_post_processors', 'custom_code_hook_extensions_service_wrappers', 'custom_code_hook_extensions_override_portal_properties', 'custom_code_hook_extensions_application_adapters', 'custom_code_hook_extensions_override_language_properties']) {
Map<String, String> hookContextToLiferayHookXmlContent = customHookPlugins.collectEntries {
    def contextName = it.context

    // TODO app server might not explode the .wars (into directories) and keep them as .war in auto-deploy dir
    File warAppServerAutoDeployPath = new File(DeployUtil.getAutoDeployDestDir(), contextName)
    File warOsgiPath = new File(_PROPS_VALUES_MODULE_FRAMEWORK_WAR_DIR, "${contextName}.war")

    String liferayHookXmlContent

    if (warAppServerAutoDeployPath.isDirectory()) {
        liferayHookXmlContent = new File(warAppServerAutoDeployPath, LIFERAY_HOOK_XML_WEBAPP_PATH).text

    } else if (warOsgiPath.isFile()) {
        liferayHookXmlContent = ZipFileUtil.openInputStream(warOsgiPath, LIFERAY_HOOK_XML_WEBAPP_PATH).text
    } else {
        uasUtils.debug "Hook '${contextName}' found in neither '${warAppServerAutoDeployPath}' nor '${warOsgiPath}' (probably part of some .lpkg), cannot get the content of its '${LIFERAY_HOOK_XML_WEBAPP_PATH}'."
    }

    return [contextName, liferayHookXmlContent]
}

Map<String, Boolean> contextNameToCustomJspDir = [:]
Map<String, Boolean> contextNameToCustomJspApplicationAdapter = [:]
Map<String, List<String>> contextNameToServletFilters = [:]
Map<String, List<String>> contextNameToStrutsActions = [:]
Map<String, List<String>> contextNameToIndexerPostProcessors = [:]
Map<String, List<String>> contextNameToServiceWrappers = [:]
Map<String, Boolean> contextNameToOverridePortalProperties = [:]
Map<String, Integer> contextNameToOverrideLanguageProperties = [:]

def unprocessedHookContexts = hookContextToLiferayHookXmlContent.findAll { !it.value }.collect { it.key }
uasUtils.debugCSVLine 'unprocessedHookContexts (cannot find effective deploy location of their war)', unprocessedHookContexts

hookContextToLiferayHookXmlContent.findAll { it.value }.each { contextName, liferayHookXmlContent ->
    Document document = SAXReaderUtil.read(liferayHookXmlContent, false)
    def root = document.getRootElement()

    def portalProperties = root.elements('portal-properties')
    contextNameToOverridePortalProperties[contextName] = portalProperties.size() > 0

    def languageProperties = root.elements('language-properties')
    contextNameToOverrideLanguageProperties[contextName] = languageProperties.size()

    def customJspDir = root.element('custom-jsp-dir')
    contextNameToCustomJspDir[contextName] = (customJspDir != null)

    // For the JSPs to act as "Application Adapter", there have to be some provided by the hook AND explicitly marked as not-global
    def customJspGlobal = root.element('custom-jsp-global')
    contextNameToCustomJspApplicationAdapter[contextName] =
            contextNameToCustomJspDir[contextName] &&
                    customJspGlobal != null &&
                    customJspGlobal.getTextTrim() == 'false'

    def indexerPostProcessors = root.elements('indexer-post-processor')
    contextNameToIndexerPostProcessors[contextName] = indexerPostProcessors.collect { "{ indexer-class-name=${it.elementText('indexer-class-name')} }" }

    def services = root.elements('service')
    contextNameToServiceWrappers[contextName] = services.collect { "{ service-type='${it.elementText('service-type')} }'" }

    // <servlet-filter> and <servlet-filter-mapping> have ot be 1-to-1 and
    // we are more interested in the URL pattern than the impl class name, so count the latter
    def servletFilters = root.elements('servlet-filter-mapping')
    contextNameToServletFilters[contextName] = servletFilters.collect {
        "{ servlet-filter-name=${it.elementText('servlet-filter-name')}, url-pattern=${it.elementText('url-pattern')} }"
    }

    def strutsActions = root.elements('struts-action')
    contextNameToStrutsActions[contextName] = strutsActions.collect { "{ struts-action-path=${it.elementText('struts-action-path')} }" }
}

// Features of the Liferay Hook extension point: JSP Hook/Custom JSP

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_custom_jsp',
        contextNameToCustomJspDir.values().count(true),
        "Hooks with <custom-jsp-dir> in '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToCustomJspDir.collect { " - ${it.key}: ${it.value}" }.join('\n')}")

// Features of the Liferay Hook extension point: Servet Filters

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_servlet_filters',
        contextNameToServletFilters.values().sum(0) { it.size() },
        "Sum of <servlet-filter-mapping> '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToServletFilters.collect { " - ${it.key}: ${it.value.size()} ${it.value}" }.join('\n')}")

// Features of the Liferay Hook extension point: Struts Actions

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_struts_actions',
        contextNameToStrutsActions.values().sum(0) { it.size() },
        "Sum of <struts-action> in '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToStrutsActions.collect { " - ${it.key}: ${it.value.size()} ${it.value}" }.join('\n')}")

// Features of the Liferay Hook extension point: Indexer Post Processors

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_indexer_post_processors',
        contextNameToIndexerPostProcessors.values().sum(0) { it.size() },
        "Sum of <indexer-post-processor> in '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToIndexerPostProcessors.collect { " - ${it.key}: ${it.value.size()} ${it.value}" }.join('\n')}")

// Features of the Liferay Hook extension point: Service Wrappers

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_service_wrappers',
        contextNameToServiceWrappers.values().sum(0) { it.size() },
        "Sum of <service> in '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToServiceWrappers.collect { " - ${it.key}: ${it.value.size()} ${it.value}" }.join('\n')}")

// Features of the Liferay Hook extension point: Override Portal Properties

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_override_portal_properties',
        contextNameToOverridePortalProperties.values().count(true),
        "Hooks with <portal-properties> in '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToOverridePortalProperties.collect { " - ${it.key}: ${it.value}" }.join('\n')}")

// Application Adapter for a JSP Hook: Yes/No

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_application_adapters',
        contextNameToCustomJspApplicationAdapter.values().count(true),
        "Hooks where <custom-jsp-global> == true in '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToCustomJspApplicationAdapter.collect { " - ${it.key}: ${it.value}" }.join('\n')}")

// Overriding language files: Yes/No

println UASUtils.toCSVLine(
        'custom_code_hook_extensions_override_language_properties',
        contextNameToOverrideLanguageProperties.values().sum(0) { it },
        "Sum of <language-properties> in '${LIFERAY_HOOK_XML_WEBAPP_PATH}' files:\n${contextNameToOverrideLanguageProperties.collect { " - ${it.key}: ${it.value}" }.join('\n')}")


//
// Liferay Service Builder
//

}

uasGuard(['custom_code_service_builder_modules']) {
def releases = ReleaseLocalServiceUtil.getReleases(QueryUtil.ALL_POS, QueryUtil.ALL_POS)
def isLiferayRelease = { Release r ->
    PluginPackage plugin = allUniqueInstalledPlugins.find { it.context == r.servletContextName }

    //  bundleSymbolicName not present in 6.x, but Release::bundleSymbolicName delegates to Release::servletContextName
    //  (as seen in the impl of 7.0+)
    r.servletContextName == ReleaseConstants.DEFAULT_SERVLET_CONTEXT_NAME ||
            r.servletContextName.startsWith('com.liferay.') ||
            (plugin && plugin.groupId == 'liferay')
}
def liferayReleases = releases.findAll { isLiferayRelease(it) }
def customReleases = releases.findAll { !isLiferayRelease(it) }

// typically around 150 from liferay (in 7.x), so just list the count of excluded ones
//uasUtils.debugCSVLine 'releases', releases
//uasUtils.debugCSVLine 'liferayReleases', liferayReleases

// Liferay Service Builder: How many?

println UASUtils.toCSVLine(
        'custom_code_service_builder_modules',
        customReleases.size(),
        "Custom modules from ReleaseLocalServiceUtil::getReleases, excluding ${liferayReleases.size()} authored by 'liferay':\n${customReleases.collect { " - ${it.servletContextName} ${it}" }.join('\n')}")

//
// Fragment-Host count & info
//

}

uasGuard(['custom_code_fragment_hosts_count', 'custom_code_fragment_hosts_info']) {
def collectFiles
collectFiles = {
    bundle, path, fileList ->

       Enumeration<String> resources = bundle.getEntryPaths(path)

        if (resources != null) {
            while (resources.hasMoreElements()) {
                String resourcePath = resources.nextElement()

                if (!resourcePath.endsWith("/") && (resourcePath.endsWith(".jsp") || resourcePath.endsWith(".jspf"))) {
                    fileList.add(resourcePath)
                } else {
                    collectFiles(bundle, resourcePath, fileList)
                }
            }
        }
}

BundleContext bundleContext = uasBundleContext()

def fragmentHostInfo = ""
def fragmentHostCount = 0

for (Bundle bundle : bundleContext.getBundles()) {

    headerContent = bundle.getHeaders().get("Fragment-Host")

    // Skip fragments shipped by Liferay itself (e.g. com.liferay.adaptive.media.blogs.web.fragment), only report custom ones
    def isLiferayShippedFragment = bundle.getSymbolicName()?.startsWith('com.liferay.') && !(bundle.getLocation() ?: '').contains('/osgi/modules/')

    if (headerContent != null && !headerContent.isEmpty() && !isLiferayShippedFragment) {

        List<String> fileList = new ArrayList<>()

        collectFiles(bundle, "/", fileList)

        if (!fileList.isEmpty()) {
            fragmentHostCount++
            fragmentHostInfo += "\n\t" + bundle.getSymbolicName() + " overrides " + headerContent + " files: " + fileList
        }
    }
}

println UASUtils.toCSVLine("custom_code_fragment_hosts_count", fragmentHostCount, "")
println UASUtils.toCSVLine("custom_code_fragment_hosts_info", fragmentHostInfo, "")
}



   
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '4_custom_code.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')
        
        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__4_custom_code_groovy()
                
// the function 'invoke__4_custom_code_groovy' will be invoked at the very end of the 'ce_7_4-all.groovy'
// invoke__4_custom_code_groovy([ debug: false ])              
// END included '4_custom_code.groovy'

// BEGIN included '5_new_items.groovy'  

// Imports for '5_new_items.groovy' 
import com.liferay.portal.kernel.service.CompanyLocalServiceUtil
import org.jsoup.Jsoup
import com.liferay.portal.kernel.service.CompanyLocalServiceUtil
import com.liferay.portal.kernel.module.util.SystemBundleUtil

def loadOptionalClass(String className, String bundleSymbolicName) {
    try {
        def bundleContext = SystemBundleUtil.getBundleContext()
        def bundle = bundleContext.bundles.find {
            it.symbolicName == bundleSymbolicName && it.state == Bundle.ACTIVE
        }
        if (bundle == null) {
            // Bundle symbolic names occasionally change between 7.4 Updates / Quarterly Releases:
            // fall back to any ACTIVE bundle whose symbolic name is a package prefix of the class
            bundle = bundleContext.bundles.find {
                it.state == Bundle.ACTIVE && it.symbolicName && className.startsWith("${it.symbolicName}.")
            }
        }
        if (bundle == null) {
            out.println("Bundle not found or not ACTIVE: ${bundleSymbolicName}")
            return null
        }
        return bundle.loadClass(className)
    } catch (Throwable e) {
        out.println("loadOptionalClass failed for ${className}: ${e}")
        return null
    }
}

// Wrapper function for '5_new_items.groovy'
def invoke__5_new_items_groovy(Map<String, Object> uasContext) {

    try {
// Objects
def ObjectDefinitionLocalServiceUtil = uasClass('com.liferay.object.service.ObjectDefinitionLocalServiceUtil')
def ObjectEntryLocalServiceUtil = uasClass('com.liferay.object.service.ObjectEntryLocalServiceUtil')
def SegmentsEntryLocalServiceUtil = uasClass('com.liferay.segments.service.SegmentsEntryLocalServiceUtil')

//__GRADLE_COMMENT__ import com.liferay.portal.kernel.service.CompanyLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.object.service.ObjectDefinitionLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.object.service.ObjectEntryLocalServiceUtil

int STATUS_APPROVED = 0  // WorkflowConstants.STATUS_APPROVED

def companies = CompanyLocalServiceUtil.getCompanies()

try {
    int grandTotalSystemCount = 0
    int grandTotalCustomCount = 0
    long grandTotalCustomEntriesCount = 0

    def objectEntrydefinitions = new StringBuilder()
    def customObjectDetails = new StringBuilder('companyId, name, label, scope, storage, active, fields, relationships, entries\n')

    // Getter availability differs per release (e.g. getStorageType only exists on newer Quarterly Releases)
    def _safeGet = { obj, String getter ->
        try {
            return obj."${getter}"()
        } catch (Throwable ignored) {
            return 'n/a'
        }
    }

    companies.each { company ->
        long companyId = company.getCompanyId()

        // getObjectDefinitions(long companyId, int status) does not exist in early 7.4 Updates / CE GAs,
        // getObjectDefinitions(int start, int end) exists in all of them
        def objectDefinitions = ObjectDefinitionLocalServiceUtil.getObjectDefinitions(-1, -1).findAll {
            it.companyId == companyId && it.status == STATUS_APPROVED
        }

        int companySystemCount = 0
        int companyCustomCount = 0

        // Entries of all object definitions in one grouped query (one count per definition took too long with
        // hundreds of definitions and millions of entries); null when not possible, then counted per definition
        def entriesByDefinition = null
        try {
            def groupedQuery = ObjectEntryLocalServiceUtil.dynamicQuery()
            def groupedProjections = com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil.projectionList()
            groupedProjections.add(com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil.groupProperty('objectDefinitionId'))
            groupedProjections.add(com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil.rowCount())
            groupedQuery.setProjection(groupedProjections)
            groupedQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.eq('companyId', companyId))
            entriesByDefinition = [:]
            ObjectEntryLocalServiceUtil.dynamicQuery(groupedQuery).each { row ->
                entriesByDefinition[(row[0] as Number).longValue()] = (row[1] as Number).longValue()
            }
        } catch (Throwable ignored) {
            entriesByDefinition = null
        }

        objectDefinitions.each { objectDefinition ->
            long objectDefinitionId = objectDefinition.getObjectDefinitionId()
            boolean isSystem = objectDefinition.isSystem()  // true means system object

            // Count by objectDefinitionId: getObjectEntriesCount(long, long) takes a *groupId* (0 for company scoped
            // objects), so passing the companyId always returned 0. System objects store their data in their own tables.
            def count = ''
            if (isSystem) {
                count = 'n/a (system object, stored in its own table)'
            } else {
                try {
                    if (entriesByDefinition != null) {
                        count = entriesByDefinition[objectDefinitionId] ?: 0L
                    } else {
                        def dynamicQuery = ObjectEntryLocalServiceUtil.dynamicQuery()
                        dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.eq('objectDefinitionId', objectDefinitionId))
                        count = ObjectEntryLocalServiceUtil.dynamicQueryCount(dynamicQuery)
                    }
                } catch (Throwable t) {
                    count = "n/a (${t.class.simpleName})"
                }
            }

            if (isSystem) {
                companySystemCount++
            } else {
                companyCustomCount++
                if (count instanceof Number) {
                    grandTotalCustomEntriesCount += count
                }
            }

            objectEntrydefinitions.append("Company ID: ${companyId}, Object: ${objectDefinition.getName()}, System: ${isSystem}, Entries: ${count}").append('\n')

            if (!isSystem) {
                def fieldsCount = 'n/a'
                try {
                    fieldsCount = com.liferay.object.service.ObjectFieldLocalServiceUtil.getObjectFields(objectDefinitionId).size()
                } catch (Throwable ignored) {
                }
                def relationshipsCount = 'n/a'
                try {
                    relationshipsCount = com.liferay.object.service.ObjectRelationshipLocalServiceUtil.getObjectRelationships(objectDefinitionId).size()
                } catch (Throwable ignored) {
                }
                customObjectDetails.append("${companyId}, ${objectDefinition.getName()}, ${_safeGet(objectDefinition, 'getLabelCurrentValue')}, " +
                        "${_safeGet(objectDefinition, 'getScope')}, ${_safeGet(objectDefinition, 'getStorageType')}, " +
                        "${_safeGet(objectDefinition, 'isActive')}, ${fieldsCount}, ${relationshipsCount}, ${count}").append('\n')
            }
        }


        grandTotalSystemCount += companySystemCount
        grandTotalCustomCount += companyCustomCount
    }


    println UASUtils.toCSVLine(
            'newitems_object_entry_definitions', grandTotalSystemCount + grandTotalCustomCount,objectEntrydefinitions.toString())
    println UASUtils.toCSVLine(
            'newitems_total_system_object_entry_definition_count', grandTotalSystemCount,"Number of system object entries")
    println UASUtils.toCSVLine(
            'newitems_total_custom_object_entry_definition_count', grandTotalCustomCount,"Number of custom object entries")
    println UASUtils.toCSVLine(
            'newitems_total_custom_object_entries_count', grandTotalCustomEntriesCount, "Total number of entries stored in custom object definitions")
    println UASUtils.toCSVLine(
            'newitems_custom_object_definitions_info', grandTotalCustomCount, customObjectDetails.toString())
} catch (Throwable t) {
    ['newitems_object_entry_definitions', 'newitems_total_system_object_entry_definition_count',
     'newitems_total_custom_object_entry_definition_count', 'newitems_total_custom_object_entries_count',
     'newitems_custom_object_definitions_info'].each { key ->
        println UASUtils.toCSVLine(key, '', "n/a - ${t}")
    }
}


// List segments
//__GRADLE_COMMENT__ import com.liferay.segments.service.SegmentsEntryLocalServiceUtil
//__GRADLE_COMMENT__ import org.jsoup.Jsoup

try {
    def segmentsEntries = SegmentsEntryLocalServiceUtil.getSegmentsEntries(-1, -1)

    def sb = new StringBuffer()

    segmentsEntries.each { entry ->
        def rawName = entry.getName() ?: "(unnamed)"
        def cleanName = Jsoup.parse(rawName).text()

        def active = entry.isActive()

        sb.append("Name: ${cleanName} Active: ${active}\n")
    }

    println UASUtils.toCSVLine(
            'newitems_total_number_of_segments', segmentsEntries.size(), sb.toString())
} catch (Throwable t) {
    println UASUtils.toCSVLine('newitems_total_number_of_segments', '', "n/a - ${t}")
}


// Number of Commerce products

//__GRADLE_COMMENT__ import com.liferay.portal.kernel.service.CompanyLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.commerce.product.model.CPDefinition
//__GRADLE_COMMENT__ import com.liferay.commerce.product.service.CPDefinitionLocalServiceUtil

uasGuard(['newitems_total_commerce_products']) {
    def cpDefinitionServiceClass = uasClass("com.liferay.commerce.product.service.CPDefinitionLocalServiceUtil")

    if (cpDefinitionServiceClass) {
        println UASUtils.toCSVLine(
            'newitems_total_commerce_products', cpDefinitionServiceClass.getCPDefinitionsCount(), "Total number of commerce product across all companies")
    } else {
        // Commerce modules not active (deactivated, blacklisted or failed): read the table directly, if it exists
        def connection = null
        def statement = null
        def result = null
        try {
            connection = uasProtectConnection(com.liferay.portal.kernel.dao.jdbc.DataAccess.getConnection())
            statement = connection.createStatement()
            result = statement.executeQuery('select count(*) from CPDefinition')
            result.next()
            println UASUtils.toCSVLine(
                'newitems_total_commerce_products', result.getLong(1), "Total number of commerce product across all companies (Commerce modules are not active: counted in the CPDefinition table)")
        } catch (Throwable ignored) {
            println UASUtils.toCSVLine('newitems_total_commerce_products', '', "n/a - Commerce is not active and the CPDefinition table does not exist")
        } finally {
            com.liferay.portal.kernel.dao.jdbc.DataAccess.cleanUp(connection, statement, result)
        }
    }
}


// Additional 7.4 / Quarterly Release features (2023.Q3+). Each one is optional: a missing or inactive module
// in a given release results in an 'n/a' line rather than aborting the section.
def _optionalCount = { String csvKey, String className, String bundleSymbolicName, String methodName, String comment ->
    def serviceClass = loadOptionalClass(className, bundleSymbolicName)

    if (serviceClass == null) {
        println UASUtils.toCSVLine(csvKey, '', "n/a - ${className} not available in this release")
        return
    }

    try {
        println UASUtils.toCSVLine(csvKey, serviceClass."${methodName}"(), comment)
    } catch (Throwable t) {
        println UASUtils.toCSVLine(csvKey, '', "n/a - ${t}")
    }
}

_optionalCount('newitems_client_extensions_count',
        'com.liferay.client.extension.service.ClientExtensionEntryLocalServiceUtil', 'com.liferay.client.extension.service',
        'getClientExtensionEntriesCount', 'Client extensions created via the UI (Applications > Client Extensions)')
_optionalCount('newitems_picklists_count',
        'com.liferay.list.type.service.ListTypeDefinitionLocalServiceUtil', 'com.liferay.list.type.service',
        'getListTypeDefinitionsCount', 'Picklists (ListTypeDefinition) used by Objects')
_optionalCount('newitems_object_relationships_count',
        'com.liferay.object.service.ObjectRelationshipLocalServiceUtil', 'com.liferay.object.service',
        'getObjectRelationshipsCount', 'Object relationships')
_optionalCount('newitems_object_actions_count',
        'com.liferay.object.service.ObjectActionLocalServiceUtil', 'com.liferay.object.service',
        'getObjectActionsCount', 'Object actions')
_optionalCount('newitems_search_blueprints_count',
        'com.liferay.search.experiences.service.SXPBlueprintLocalServiceUtil', 'com.liferay.search.experiences.service',
        'getSXPBlueprintsCount', 'Search Experiences blueprints')
_optionalCount('newitems_search_elements_count',
        'com.liferay.search.experiences.service.SXPElementLocalServiceUtil', 'com.liferay.search.experiences.service',
        'getSXPElementsCount', 'Search Experiences elements (system + custom)')
_optionalCount('newitems_workflow_definitions_count',
        'com.liferay.portal.workflow.kaleo.service.KaleoDefinitionLocalServiceUtil', 'com.liferay.portal.workflow.kaleo.service',
        'getKaleoDefinitionsCount', 'Kaleo workflow definitions')
_optionalCount('newitems_style_books_count',
        'com.liferay.style.book.service.StyleBookEntryLocalServiceUtil', 'com.liferay.style.book.service',
        'getStyleBookEntriesCount', 'Style books')
_optionalCount('newitems_collections_count',
        'com.liferay.asset.list.service.AssetListEntryLocalServiceUtil', 'com.liferay.asset.list.service',
        'getAssetListEntriesCount', 'Collections (asset lists)')
_optionalCount('newitems_batch_planner_plans_count',
        'com.liferay.batch.planner.service.BatchPlannerPlanLocalServiceUtil', 'com.liferay.batch.planner.service',
        'getBatchPlannerPlansCount', 'Import / export (batch planner) templates')
_optionalCount('newitems_oauth2_applications_count',
        'com.liferay.oauth2.provider.service.OAuth2ApplicationLocalServiceUtil', 'com.liferay.oauth2.provider.service',
        'getOAuth2ApplicationsCount', 'OAuth2 applications (incl. those created for client extensions)')

// Client extensions deployed as workspace .zip files (osgi/client-extensions)
try {
    def liferayHome = com.liferay.portal.kernel.util.PropsUtil.get('liferay.home')
    def clientExtensionsDir = new File(liferayHome, 'osgi/client-extensions')
    def deployedClientExtensions = (clientExtensionsDir.listFiles() ?: []).findAll {
        it.name.endsWith('.zip') || it.name.endsWith('.json')
    }
    println UASUtils.toCSVLine(
            'newitems_deployed_client_extensions_count', deployedClientExtensions.size(),
            clientExtensionsDir.isDirectory() ?
                    "Counted by listing the '${clientExtensionsDir}' directory (*.zip, *.json):\n${deployedClientExtensions.collect { " - ${it.name}" }.join('\n')}" :
                    "The '${clientExtensionsDir}' directory does not exist.")
} catch (Throwable t) {
    println UASUtils.toCSVLine('newitems_deployed_client_extensions_count', '', "n/a - ${t}")
}

// Client extensions / remote apps details. Depending on the release:
//  - early 7.4 GA / Updates: "Remote Apps" (RemoteAppEntry)
//  - later 7.4 Updates and Quarterly Releases: "Client Extensions", created in the UI (ClientExtensionEntry)
//    and/or deployed from a Liferay Workspace (.zip in osgi/client-extensions); CETManager lists both
def _cxGet = { obj, String getter, Object... args ->
    try {
        def value = obj."${getter}"(*args)
        return value instanceof Map ? value.values().join(' ') : value
    } catch (Throwable ignored) {
        return null
    }
}
def _cxName = { obj ->
    _cxGet(obj, 'getNameCurrentValue') ?: _cxGet(obj, 'getName', com.liferay.portal.kernel.util.LocaleUtil.getDefault()) ?: _cxGet(obj, 'getName') ?: '(unnamed)'
}

// Remote Apps (early 7.4)
def remoteAppServiceClass = loadOptionalClass('com.liferay.remote.app.service.RemoteAppEntryLocalServiceUtil', 'com.liferay.remote.app.service')
if (remoteAppServiceClass) {
    try {
        def remoteApps = remoteAppServiceClass.getRemoteAppEntries(-1, -1)
        println UASUtils.toCSVLine('newitems_remote_apps_count', remoteApps.size(),
                "Remote Apps (predecessor of Client Extensions), name | type | URL:\n${remoteApps.collect { " - ${_cxName(it)} | ${_cxGet(it, 'getType') ?: 'n/a'} | ${_cxGet(it, 'getIFrameURL') ?: _cxGet(it, 'getCustomElementURLs') ?: _cxGet(it, 'getUrl') ?: 'n/a'}" }.join('\n')}")
    } catch (Throwable t) {
        println UASUtils.toCSVLine('newitems_remote_apps_count', '', "n/a - ${t}")
    }
} else {
    println UASUtils.toCSVLine('newitems_remote_apps_count', '', 'n/a - Remote Apps not available in this release (replaced by Client Extensions)')
}

// Client extensions created in the UI
def clientExtensionServiceClass = loadOptionalClass('com.liferay.client.extension.service.ClientExtensionEntryLocalServiceUtil', 'com.liferay.client.extension.service')
if (clientExtensionServiceClass) {
    try {
        def entries = clientExtensionServiceClass.getClientExtensionEntries(-1, -1)
        println UASUtils.toCSVLine('newitems_client_extensions_info', entries.size(),
                "Client extensions created in the UI, name | type | status (0 = approved):\n${entries.collect { " - ${_cxName(it)} | ${_cxGet(it, 'getType') ?: 'n/a'} | ${_cxGet(it, 'getStatus')}" }.join('\n')}")
    } catch (Throwable t) {
        println UASUtils.toCSVLine('newitems_client_extensions_info', '', "n/a - ${t}")
    }
} else {
    println UASUtils.toCSVLine('newitems_client_extensions_info', '', 'n/a - Client Extensions not available in this release')
}

// All client extensions (UI + workspace deployed), via the CETManager OSGi service
try {
    def bundleContext = SystemBundleUtil.getBundleContext()
    def cetManagerReference = bundleContext.getServiceReference('com.liferay.client.extension.type.manager.CETManager')

    if (cetManagerReference == null) {
        println UASUtils.toCSVLine('newitems_all_client_extensions_count', '', 'n/a - CETManager not available in this release')
    } else {
        def cetManager = bundleContext.getService(cetManagerReference)
        try {
            def getCETsMethod = cetManager.class.methods.find { it.name == 'getCETs' && it.parameterTypes.length > 0 && it.parameterTypes[0] == long.class }
            def allCETs = []
            companies.each { company ->
                def args = getCETsMethod.parameterTypes.collect { type ->
                    if (type.simpleName == 'Pagination') {
                        // com.liferay.portal.vulcan.pagination.Pagination is mandatory in newer releases
                        return type.getMethod('of', int.class, int.class).invoke(null, 1, 100000)
                    }
                    type == long.class ? company.companyId : (type == int.class ? -1 : (type == boolean.class ? false : null))
                }
                args[0] = company.companyId
                allCETs.addAll(getCETsMethod.invoke(cetManager, args as Object[]) ?: [])
            }
            def byType = allCETs.groupBy { _cxGet(it, 'getType') ?: 'n/a' }.collect { type, cets -> "${type}: ${cets.size()}" }.join(', ')
            println UASUtils.toCSVLine('newitems_all_client_extensions_count', allCETs.size(),
                    "Client extensions created in the UI and deployed from a Liferay Workspace (by type: ${byType ?: 'none'}), " +
                    "name | type | source:\n${allCETs.collect { " - ${_cxName(it)} | ${_cxGet(it, 'getType') ?: 'n/a'} | ${_cxGet(it, 'isReadOnly') ? 'workspace deployment' : 'created in the UI'}" }.join('\n')}")
        } finally {
            bundleContext.ungetService(cetManagerReference)
        }
    }
} catch (Throwable t) {
    println UASUtils.toCSVLine('newitems_all_client_extensions_count', '', "n/a - ${t}")
}
   
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '5_new_items.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')
        
        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__5_new_items_groovy()
                
// the function 'invoke__5_new_items_groovy' will be invoked at the very end of the 'ce_7_4-all.groovy'
// invoke__5_new_items_groovy([ debug: false ])              
// END included '5_new_items.groovy'

// BEGIN included '6_deprecations.groovy'
// Usage of features that Liferay has deprecated, archived, removed or put in maintenance mode, based on the
// "Maintenance Mode and Deprecations" and "Breaking Changes" pages on learn.liferay.com for 7.3, 7.4 and the
// Quarterly Releases up to 2026.Q4.
// Read-only and self-contained: works on Liferay 7.0 and later; checks for features that do not exist in the
// running release report 0 / n/a instead of failing.

// Wrapper function for '6_deprecations.groovy'
def invoke__6_deprecations_groovy(Map<String, Object> uasContext) {

    try {
        def found = []

        def report = { String key, Object count, String status, String details ->
            def n = (count instanceof Number) ? count : null
            println UASUtils.toCSVLine("deprecation_${key}", count == null ? '' : count, "${status}${details ? '\n' + details : ''}")
            if (n != null && n > 0) {
                found << "${key} (${n}): ${status}"
            }
        }

        // OSGi access: SystemBundleUtil (7.1+) or the bundle of an OSGi API class (7.0)
        def bundleContext = null
        try {
            bundleContext = com.liferay.portal.kernel.module.util.SystemBundleUtil.getBundleContext()
        } catch (Throwable ignored) {
        }
        if (bundleContext == null) {
            try {
                bundleContext = org.osgi.framework.FrameworkUtil.getBundle(
                        com.liferay.dynamic.data.mapping.service.DDMStructureLocalService.class).getBundleContext()
            } catch (Throwable ignored) {
            }
        }

        // Loads a class from portal-kernel or from any ACTIVE bundle of the same application
        def loadClass = { String className ->
            try {
                return Class.forName(className)
            } catch (Throwable ignored) {
            }
            if (bundleContext == null) {
                return null
            }
            def parts = className.tokenize('.')
            def appPrefix = parts.size() > 3 ? parts[0..3].join('.') : className
            def candidates = bundleContext.bundles.findAll {
                it.state == org.osgi.framework.Bundle.ACTIVE && it.symbolicName && it.symbolicName.startsWith(appPrefix)
            }
            for (candidate in candidates) {
                try {
                    return candidate.loadClass(className)
                } catch (Throwable ignored) {
                }
            }
            return null
        }

        // Calls a static count method on the first class that exists, null when the feature is not available
        def countVia = { List<String> classNames, String method ->
            for (className in classNames) {
                def clazz = loadClass(className)
                if (clazz != null) {
                    try {
                        return clazz."${method}"()
                    } catch (Throwable ignored) {
                    }
                }
            }
            return null
        }

        def naIfNull = { value -> value == null ? 'n/a (not available in this release)' : null }

        // ------------------------------------------------------------------
        // 1. Deprecated widgets placed on pages
        // ------------------------------------------------------------------
        def widgetChecks = [
                [key: 'widget_message_boards', patterns: ['message_boards_web_portlet_mbportlet'], status: 'Message Boards: deprecated in 2024.Q4, no direct replacement; from 2026.Q4 it depends on the deprecation feature flag LPD-105225 (on after an upgrade; switching it off hides Message Boards)'],
                [key: 'widget_wiki', patterns: ['wiki_web_portlet_wikiportlet', 'wiki_web_portlet_wikidisplayportlet'], status: 'Wiki: deprecated in 2024.Q4 (deprecation feature flag LPD-35013); transition to Liferay Objects or Web Content'],
                [key: 'widget_microblogs', patterns: ['microblogs_web_portlet'], status: 'Microblogs: deprecated in 2024.Q4, no direct replacement'],
                [key: 'widget_questions', patterns: ['questions_web'], status: 'Questions widget: deprecated in 2024.Q4, no direct replacement'],
                [key: 'widget_activities', patterns: ['social_activities_web_portlet', 'activities_web_portlet'], status: 'Activities widget: deprecated in 2024.Q4'],
                [key: 'widget_contacts', patterns: ['contacts_web_portlet'], status: 'Contacts Center / Members / My Contacts / Profile: maintenance mode in 7.4; Contact Center widget deprecated in 2024.Q4, no direct replacement'],
                [key: 'widget_group_statistics', patterns: ['group_statistics_web'], status: 'Group Statistics widget: deprecated in 2024.Q4'],
                [key: 'widget_invite_members', patterns: ['invite_members_web'], status: 'Invite Members widget: deprecated in 2024.Q4'],
                [key: 'widget_media_gallery', patterns: ['igdisplayportlet'], status: 'Media Gallery widget: deprecated in 2024.Q4'],
                [key: 'widget_subscriptions', patterns: ['subscription'], status: 'My Subscriptions / Subscription Manager widgets: deprecated in 2024.Q4'],
                [key: 'widget_shared_with_me', patterns: ['sharedassets', 'shared_assets', 'sharedwithme'], status: 'Shared With Me widget: deprecated in 2024.Q4'],
                [key: 'widget_sites_directory', patterns: ['sitesdirectory', 'sites_directory'], status: 'Sites Directory widget: deprecated in 2024.Q4'],
                [key: 'widget_xsl_content', patterns: ['xsl_content_web'], status: 'XSL Content widget: deprecated in 2024.Q4'],
                [key: 'widget_most_viewed_assets', patterns: ['mostviewedassets', 'most_viewed_assets'], status: 'Most Viewed Assets widget: deprecated in 2024.Q4; use the Asset Publisher with the Most Viewed Assets collection provider'],
                [key: 'widget_walkthrough', patterns: ['walkthrough'], status: 'Walkthrough: deprecated in 2024.Q4, no direct replacement'],
                [key: 'widget_social_networking', patterns: ['social_networking'], status: 'Social Networking plugin: deprecated in 2024.Q4, no direct replacement'],
                [key: 'widget_web_content_search', patterns: ['journal_content_search_web'], status: 'Web Content Search widget: archived in 7.4, no direct replacement'],
                [key: 'widget_dynamic_data_lists', patterns: ['dynamic_data_lists_web_portlet_ddldisplayportlet', 'dynamic_data_lists_web_portlet_ddlportlet'], status: 'Dynamic Data Lists widgets: deprecated in 7.3, replaced by Objects'],
                [key: 'widget_kaleo_forms', patterns: ['kaleo_forms_web'], status: 'Kaleo Forms: deprecated in 2024.Q3, replaced by business processes for Objects (objects, workflow, form container fragments)'],
                [key: 'widget_bookmarks', patterns: ['bookmarks_web'], status: 'Bookmarks: archived in 7.3, no direct replacement'],
                [key: 'widget_flash', patterns: ['flash_web'], status: 'Flash widget: removed in 7.3, no direct replacement'],
                [key: 'widget_classic_search', patterns: ['com_liferay_portal_search_web_portlet_searchportlet'], status: 'Search widget (classic): deprecated in 7.1, replaced by the Search widgets'],
                [key: 'widget_polls', patterns: ['polls_web', 'pollsdisplay'], status: 'Polls: deprecated in 7.3, removed in 7.4, replaced by Forms'],
                [key: 'widget_asset_publisher', patterns: ['asset_publisher_web_portlet_assetpublisherportlet'], status: 'Asset Publisher: maintenance mode in 2024.Q4; its manual and dynamic selection options are deprecated, replaced by Collections'],
        ]

        def projections = com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil
        def restrictions = com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil
        def layoutService = com.liferay.portal.kernel.service.LayoutLocalServiceUtil

        // Scans of the portlet preferences and of the widget pages: skipped (or stopped early, then marked partial)
        // when it is not safe to continue, see _uas_safety.groovy
        String widgetSkip = uasSafetyCheck(true)
        String widgetPartial = null
        if (widgetSkip != null) {
            String message = uasSafetySkipped(widgetSkip, 'widgets on pages (widget_*_pages_count)')
            widgetChecks.each { check -> report("${check.key}_pages_count", null, message, '') }
        } else {
        try {
            def preferencesService = com.liferay.portal.kernel.service.PortletPreferencesLocalServiceUtil
            def matchesCheck = { String portletId ->
                def id = portletId.toLowerCase()
                id.startsWith('com_liferay_') && widgetChecks.any { check -> check.patterns.any { id.contains(it) } }
            }

            def portletIdToPlids = [:]
            def addPlid = { String portletId, long plid ->
                def root = (portletId.trim() - ~/_INSTANCE.*/).toLowerCase()
                def plids = portletIdToPlids[root]
                if (plids == null) {
                    plids = [] as Set
                    portletIdToPlids[root] = plids
                }
                plids << plid
            }

            // Widgets placed on pages (ownerType 3 = PortletKeys.PREFS_OWNER_TYPE_LAYOUT): one read-only SQL scan returning only
            // the rows of the deprecated widgets, processed row by row with a per-widget cache (no entities in memory, no
            // regular expressions per row), so that millions of portlet preferences rows stay fast and use little memory
            // Lowercase parts that appear literally in the widget IDs (module names), so that the database can use a plain,
            // case-sensitive LIKE (lower() on every row and pattern is several times slower); the exact, case-insensitive
            // check per widget is done once per distinct widget ID below
            def widgetPatterns = ['message_boards_web_portlet', 'wiki_web_portlet', 'microblogs_web', 'questions_web', 'activities_web',
                                  'contacts_web', 'group_statistics_web', 'invite_members_web', 'document_library_web_portlet',
                                  'subscription', 'sharing_web', 'sites_directory', 'site_navigation_directory', 'xsl_content_web',
                                  'most_viewed', 'walkthrough', 'social_networking', 'journal_content_search_web',
                                  'dynamic_data_lists_web', 'kaleo_forms_web', 'bookmarks_web', 'flash_web', 'portal_search_web_portlet',
                                  'polls_web', 'asset_publisher_web', 'IGDisplay', 'SitesDirectory', 'MostViewed', 'SharedAssets',
                                  'Subscription', 'Walkthrough', 'PollsDisplay']
            def sql = 'select portletId, plid from PortletPreferences where ownerType = 3 and plid > 0 and (' +
                    widgetPatterns.collect { 'portletId like ?' }.join(' or ') + ')'
            Map<String, Boolean> rootMatches = new HashMap<String, Boolean>()
            def connection = null
            def statement = null
            def resultSet = null
            try {
                connection = uasProtectConnection(com.liferay.portal.kernel.dao.jdbc.DataAccess.getConnection())
                statement = connection.prepareStatement(sql, java.sql.ResultSet.TYPE_FORWARD_ONLY, java.sql.ResultSet.CONCUR_READ_ONLY)
                widgetPatterns.eachWithIndex { pattern, index -> statement.setString(index + 1, '%' + pattern + '%') }
                statement.setFetchSize(5000)
                resultSet = statement.executeQuery()
                long scanned = 0L
                while (resultSet.next()) {
                    if (++scanned % 5000L == 0L && (widgetPartial = uasSafetyCheck(true)) != null) {
                        break
                    }
                    String portletId = resultSet.getString(1)
                    if (portletId == null) {
                        continue
                    }
                    int instance = portletId.indexOf('_INSTANCE_')
                    String root = (instance > 0 ? portletId.substring(0, instance) : portletId).toLowerCase()
                    Boolean matches = rootMatches.get(root)
                    if (matches == null) {
                        matches = matchesCheck(root)
                        rootMatches.put(root, matches)
                    }
                    if (matches) {
                        def plids = portletIdToPlids.get(root)
                        if (plids == null) {
                            plids = new HashSet<Long>()
                            portletIdToPlids.put(root, plids)
                        }
                        plids.add(resultSet.getLong(2))
                    }
                }
            } finally {
                com.liferay.portal.kernel.dao.jdbc.DataAccess.cleanUp(connection, statement, resultSet)
            }

            // Widgets placed on widget pages are also stored in the page layout (column-N=portletId,...), even when
            // no preferences exist yet (e.g. a deprecated widget that is hidden and never rendered). Read in batches.
            def widgetPagesQuery = { ->
                def query = layoutService.dynamicQuery()
                query.add(restrictions.eq('type', 'portlet'))
                query
            }
            long widgetPages = layoutService.dynamicQueryCount(widgetPagesQuery())
            int batchSize = 500
            for (int batchStart = 0; batchStart < widgetPages && widgetPartial == null; batchStart += batchSize) {
                if ((widgetPartial = uasSafetyCheck(true)) != null) {
                    break
                }
                def query = widgetPagesQuery()
                query.setProjection(projections.projectionList()
                        .add(projections.property('plid'))
                        .add(projections.property('typeSettings')))
                query.addOrder(com.liferay.portal.kernel.dao.orm.OrderFactoryUtil.asc('plid'))
                layoutService.dynamicQuery(query, batchStart, batchStart + batchSize).each { row ->
                    long plid = row[0] as long
                    (row[1] ?: '').toString().readLines().each { line ->
                        int separator = line.indexOf('=')
                        if (separator > 0) {
                            def key = line.substring(0, separator)
                            if (key.startsWith('column-') || key.startsWith('nested-column-')) {
                                line.substring(separator + 1).tokenize(',').each { portletId ->
                                    if (portletId.trim() && matchesCheck(portletId.trim())) {
                                        addPlid(portletId, plid)
                                    }
                                }
                            }
                        }
                    }
                }
            }

            // Ignore widgets placed in the Control Panel
            def controlPanelPlids = [] as Set
            portletIdToPlids.values().flatten().unique().each { plid ->
                try {
                    def layout = layoutService.fetchLayout(plid)
                    if (layout == null || layout.getGroup().isControlPanel()) {
                        controlPanelPlids << plid
                    }
                } catch (Throwable ignored) {
                }
            }

            widgetChecks.each { check ->
                def matchingIds = portletIdToPlids.keySet().findAll { id -> id.startsWith('com_liferay_') && check.patterns.any { id.contains(it) } }
                def pages = matchingIds.collect { portletIdToPlids[it] }.flatten().findAll { !(it in controlPanelPlids) }.unique()
                String details = matchingIds ? "Pages using it: ${pages.size()}, widget IDs: ${matchingIds.sort().join(', ')}" : ''
                if (widgetPartial != null) {
                    details = (details ? details + '; ' : '') + uasSafetySkipped(widgetPartial, 'widgets on pages (widget_*_pages_count)', true) + ' (at least this many pages)'
                }
                report("${check.key}_pages_count", pages.size(), check.status, details)
            }
        } catch (Throwable t) {
            report('widgets_pages_count', null, "n/a - ${t}", '')
        }
        }

        // ------------------------------------------------------------------
        // 2. Page types, private pages, page templates, site templates, themes
        // ------------------------------------------------------------------
        try {
            def siteQuery = com.liferay.portal.kernel.service.GroupLocalServiceUtil.dynamicQuery()
            siteQuery.add(restrictions.eq('site', true))
            def siteGroupIds = com.liferay.portal.kernel.service.GroupLocalServiceUtil.dynamicQuery(siteQuery).findAll {
                !it.isControlPanel() && !it.isUser()
            }*.groupId as Set

            // Counted in the database, grouped by site / type / private (and system, 7.2+: drafts, master and template pages)
            def countRows = { boolean withSystem ->
                def query = layoutService.dynamicQuery()
                def projectionList = projections.projectionList()
                        .add(projections.groupProperty('groupId'))
                        .add(projections.groupProperty('type'))
                        .add(projections.groupProperty('privateLayout'))
                if (withSystem) {
                    projectionList.add(projections.groupProperty('system'))
                }
                projectionList.add(projections.rowCount())
                query.setProjection(projectionList)
                layoutService.dynamicQuery(query)
            }
            def rows
            boolean hasSystem = true
            try {
                rows = countRows(true)
            } catch (Throwable ignored) {
                hasSystem = false
                rows = countRows(false)
            }

            def typeCounts = [:].withDefault { 0 }
            def privateSitePages = 0
            rows.each { row ->
                def system = hasSystem ? (row[3] as boolean) : false
                long count = (hasSystem ? row[4] : row[3]) as long
                if ((row[0] as long) in siteGroupIds && !system) {
                    typeCounts[row[1]] = typeCounts[row[1]] + count
                    if (row[2] as boolean) {
                        privateSitePages += count
                    }
                }
            }

            println UASUtils.toCSVLine('data_layout_types', typeCounts.values().sum(0),
                    "Site pages by type (excluding user personal pages and system pages):\n${typeCounts.collect { " - ${it.key}: ${it.value}" }.join('\n')}")

            report('widget_pages_count', typeCounts['portlet'], 'Widget pages: maintenance mode in 2024.Q4, deprecated in 2026.Q3 (LPD-76864); convert them to content pages with the built-in converter', '')
            report('panel_pages_count', typeCounts['panel'], 'Panel pages: deprecated in 2026.Q3 (LPD-76864), no automatic migration; rebuild as one or more content pages', '')
            report('full_page_application_pages_count', typeCounts['full_page_application'], 'Full Page Application pages: deprecated in 2026.Q3 (LPD-76864), no automatic migration; rebuild as content pages', '')
            report('collection_pages_count', typeCounts['collection'], 'Collection pages: removed in 2025.Q1; existing ones are replaced by content pages with a Collection Display during the upgrade', '')
            report('private_site_pages_count', privateSitePages, 'Private pages: deprecated in 2024.Q4 (deprecation feature flag LPD-38869), no direct replacement', '')
        } catch (Throwable t) {
            report('pages_count', null, "n/a - ${t}", '')
        }

        report('widget_page_templates_count',
                countVia(['com.liferay.portal.kernel.service.LayoutPrototypeLocalServiceUtil'], 'getLayoutPrototypesCount'),
                'Widget page templates: deprecated in 2026.Q3 (LPD-76864), no automatic migration; rebuild as content page templates', '')

        try {
            def dynamicQuery = com.liferay.portal.kernel.service.LayoutSetLocalServiceUtil.dynamicQuery()
            dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.eq('layoutSetPrototypeLinkEnabled', true))
            report('site_template_propagation_count', com.liferay.portal.kernel.service.LayoutSetLocalServiceUtil.dynamicQueryCount(dynamicQuery),
                    'Sites with site template propagation enabled: site template propagation is no longer available from 2026.Q1; changes must be propagated manually', '')
        } catch (Throwable t) {
            report('site_template_propagation_count', null, "n/a - ${t}", '')
        }

        try {
            // Counted in the database, grouped by theme (instead of loading every page set: there are two per site
            // and two per user, millions on large installations)
            def themeQuery = com.liferay.portal.kernel.service.LayoutSetLocalServiceUtil.dynamicQuery()
            def themeProjections = projections.projectionList()
            themeProjections.add(projections.groupProperty('themeId'))
            themeProjections.add(projections.rowCount())
            themeQuery.setProjection(themeProjections)
            def themeUsage = [:]
            com.liferay.portal.kernel.service.LayoutSetLocalServiceUtil.dynamicQuery(themeQuery)
                    .collect { row -> [theme: row[0] as String, count: (row[1] as Number).longValue()] }
                    .sort { x, y -> y.count <=> x.count ?: (x.theme ?: '') <=> (y.theme ?: '') }
                    .each { themeUsage[it.theme] = it.count }
            println UASUtils.toCSVLine('data_themes_in_use', themeUsage.size(),
                    "Theme per site page set (public / private):\n${themeUsage.collect { " - ${it.key}: ${it.value}" }.join('\n')}")
            report('dialect_theme_count', themeUsage.findAll { it.key?.toLowerCase()?.contains('dialect') }.values().sum(0),
                    'Dialect theme: archived in 2026.Q3 (not in the default build); use the Classic theme and rebuild customizations against its tokens', '')
            def archivedThemes = themeUsage.findAll { t -> ['hello_world', 'helloworld', 'fjord', 'porygon', 'westeros'].any { (t.key ?: '').toLowerCase().contains(it) } }
            report('archived_themes_count', archivedThemes.values().sum(0),
                    'Archived themes in use (Hello World: archived in 7.4; Fjord, Porygon, Westeros: archived in 7.3)',
                    archivedThemes.collect { " - ${it.key}: ${it.value}" }.join('\n'))
        } catch (Throwable t) {
            report('dialect_theme_count', null, "n/a - ${t}", '')
        }

        // Deprecation feature flags that are switched on: each one keeps a deprecated feature available
        try {
            def ffReference = bundleContext?.getServiceReference('com.liferay.portal.kernel.feature.flag.FeatureFlagManager')
            if (ffReference == null) {
                report('feature_flags_enabled_count', null, 'Deprecation feature flags: n/a (feature flags not available in this release)', '')
            } else {
                def ffManager = bundleContext.getService(ffReference)
                try {
                    if (!ffManager.metaClass.respondsTo(ffManager, 'getFeatureFlags', [Long.TYPE, java.util.function.Predicate] as Object[])) {
                        // Older 7.4 updates (e.g. DXP 7.4 U92): feature flags have no types, so deprecation flags cannot be told apart
                        report('feature_flags_enabled_count', null, 'Deprecation feature flags: n/a (feature flag types not available in this release; see infra_feature_flags_active_count)', '')
                    } else {
                        def isDeprecation = { f -> f.featureFlagType.name().equalsIgnoreCase('deprecation') } as java.util.function.Predicate
                        def lines = []
                        com.liferay.portal.kernel.service.CompanyLocalServiceUtil.getCompanies().each { company ->
                            ffManager.getFeatureFlags(company.companyId, isDeprecation).findAll { it.isEnabled() }.sort { it.key }.each { flag ->
                                def title = ''
                                try {
                                    title = flag.getTitle(company.locale) ?: ''
                                } catch (Throwable ignored) {
                                }
                                lines << " - ${company.webId} | ${flag.key} | ${title}"
                            }
                        }
                        report('feature_flags_enabled_count', lines.size(),
                                'Deprecation feature flags switched on (each keeps a deprecated feature available; it is planned for removal)',
                                lines.join('\n'))
                    }
                } finally {
                    bundleContext.ungetService(ffReference)
                }
            }
        } catch (Throwable t) {
            report('feature_flags_enabled_count', null, "n/a - ${t}", '')
        }

        // ------------------------------------------------------------------
        // 3. Data stored in deprecated / removed applications
        // ------------------------------------------------------------------
        try {
            def mbClass = loadClass('com.liferay.message.boards.service.MBMessageLocalServiceUtil') ?:
                    loadClass('com.liferay.message.boards.kernel.service.MBMessageLocalServiceUtil')
            if (mbClass == null) {
                report('message_boards_messages_count', null, 'Message Boards: n/a (not available in this release)', '')
            } else {
                // categoryId -1 = comments (discussions), which are not Message Boards content
                def dynamicQuery = mbClass.dynamicQuery()
                dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.ne('categoryId', -1L))
                report('message_boards_messages_count', mbClass.dynamicQueryCount(dynamicQuery),
                        'Message Boards messages (excluding comments): deprecated in 2024.Q4; from 2026.Q4 it depends on the deprecation feature flag LPD-105225 (on after an upgrade)', '')
            }
        } catch (Throwable t) {
            report('message_boards_messages_count', null, "n/a - ${t}", '')
        }

        // Staging publish templates (deprecated in 2026.Q4, deprecation feature flag LPD-101272): saved
        // export / import configurations of the publish-to-live types (drafts and trashed ones are not templates)
        try {
            def configurationClass = loadClass('com.liferay.exportimport.kernel.service.ExportImportConfigurationLocalServiceUtil')
            def constantsClass = loadClass('com.liferay.exportimport.kernel.configuration.constants.ExportImportConfigurationConstants') ?:
                    loadClass('com.liferay.exportimport.kernel.configuration.ExportImportConfigurationConstants')
            if (configurationClass == null || constantsClass == null) {
                report('publish_templates_count', null, 'Publish templates: n/a (not available in this release)', '')
            } else {
                def dynamicQuery = configurationClass.dynamicQuery()
                dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.in('type',
                        [constantsClass.TYPE_PUBLISH_LAYOUT_LOCAL, constantsClass.TYPE_PUBLISH_LAYOUT_REMOTE]))
                dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.eq('status',
                        com.liferay.portal.kernel.workflow.WorkflowConstants.STATUS_APPROVED))
                report('publish_templates_count', configurationClass.dynamicQueryCount(dynamicQuery),
                        'Staging publish templates: deprecated in 2026.Q4 (deprecation feature flag LPD-101272, on after an upgrade); switching the flag off removes the Publish Templates tab and menu options from Staging', '')
            }
        } catch (Throwable t) {
            report('publish_templates_count', null, "n/a - ${t}", '')
        }

        // Staging page variations (deprecated in 2026.Q4, deprecation feature flag LPD-105778): site pages variations
        // and page variations other than the main ones that page versioning creates
        try {
            def setBranchQuery = com.liferay.portal.kernel.service.LayoutSetBranchLocalServiceUtil.dynamicQuery()
            setBranchQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.eq('master', false))
            def branchQuery = com.liferay.portal.kernel.service.LayoutBranchLocalServiceUtil.dynamicQuery()
            branchQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.eq('master', false))
            def siteVariations = com.liferay.portal.kernel.service.LayoutSetBranchLocalServiceUtil.dynamicQueryCount(setBranchQuery)
            def pageVariations = com.liferay.portal.kernel.service.LayoutBranchLocalServiceUtil.dynamicQueryCount(branchQuery)
            report('staging_page_variations_count', siteVariations + pageVariations,
                    'Staging site pages variations and page variations (other than the main ones): deprecated in 2026.Q4 (deprecation feature flag LPD-105778, on after an upgrade), no direct replacement; use content pages for new work',
                    " - site pages variations: ${siteVariations}\n - page variations: ${pageVariations}")
        } catch (Throwable t) {
            report('staging_page_variations_count', null, "n/a - ${t}", '')
        }

        [
                [key: 'wiki_pages_count', classes: ['com.liferay.wiki.service.WikiPageLocalServiceUtil'], method: 'getWikiPagesCount', status: 'Wiki pages (all versions): Wiki deprecated in 2024.Q4'],
                [key: 'microblogs_entries_count', classes: ['com.liferay.microblogs.service.MicroblogsEntryLocalServiceUtil'], method: 'getMicroblogsEntriesCount', status: 'Microblogs entries: deprecated in 2024.Q4'],
                [key: 'ddl_record_sets_count', classes: ['com.liferay.dynamic.data.lists.service.DDLRecordSetLocalServiceUtil'], method: 'getDDLRecordSetsCount', status: 'Dynamic Data Lists (in 7.0 this also includes Forms): deprecated in 7.3, replaced by Objects'],
                [key: 'ddl_records_count', classes: ['com.liferay.dynamic.data.lists.service.DDLRecordLocalServiceUtil'], method: 'getDDLRecordsCount', status: 'Dynamic Data Lists records: deprecated in 7.3, replaced by Objects'],
                [key: 'kaleo_forms_processes_count', classes: ['com.liferay.portal.workflow.kaleo.forms.service.KaleoProcessLocalServiceUtil'], method: 'getKaleoProcessesCount', status: 'Kaleo Forms processes: deprecated in 2024.Q3'],
                [key: 'bookmarks_entries_count', classes: ['com.liferay.bookmarks.service.BookmarksEntryLocalServiceUtil'], method: 'getBookmarksEntriesCount', status: 'Bookmarks entries: archived in 7.3'],
                [key: 'forms_count', classes: ['com.liferay.dynamic.data.mapping.service.DDMFormInstanceLocalServiceUtil'], method: 'getDDMFormInstancesCount', status: 'Forms: maintenance mode in 2024.Q4; use the Form Container fragment if possible'],
                [key: 'custom_fields_count', classes: ['com.liferay.expando.kernel.service.ExpandoColumnLocalServiceUtil'], method: 'getExpandoColumnsCount', status: 'Custom Fields (expando columns, including default ones): maintenance mode in 2024.Q4; use Liferay Objects if possible'],
                [key: 'polls_questions_count', classes: ['com.liferay.polls.service.PollsQuestionLocalServiceUtil'], method: 'getPollsQuestionsCount', status: 'Polls: removed in 7.4, replaced by Forms'],
                [key: 'app_builder_apps_count', classes: ['com.liferay.app.builder.service.AppBuilderAppLocalServiceUtil'], method: 'getAppBuilderAppsCount', status: 'App Builder: removed in 7.4, replaced by Objects'],
                [key: 'knowledge_base_articles_count', classes: ['com.liferay.knowledge.base.service.KBArticleLocalServiceUtil'], method: 'getKBArticlesCount', status: 'Knowledge Base articles: maintenance mode in 2026.Q1; consider the Liferay CMS'],
                [key: 'blogs_entries_count', classes: ['com.liferay.blogs.service.BlogsEntryLocalServiceUtil', 'com.liferay.blogs.kernel.service.BlogsEntryLocalServiceUtil'], method: 'getBlogsEntriesCount', status: 'Blogs entries: maintenance mode in 2026.Q1; consider the Liferay CMS'],
        ].each { check ->
            def count = countVia(check.classes, check.method)
            report(check.key, count, check.status, naIfNull(count))
        }


        // Segments created locally in DXP (deprecated in 2026.Q1, use Analytics Cloud)
        try {
            def segmentsClass = loadClass('com.liferay.segments.service.SegmentsEntryLocalServiceUtil')
            def segments = segmentsClass ? segmentsClass.getSegmentsEntries(-1, -1).findAll { (it.segmentsEntryKey ?: '') != 'DEFAULT' } : null
            report('local_segments_count', segments?.size(), 'Segments authored locally in DXP: deprecated in 2026.Q1 (deprecation period of at least one year); use Analytics Cloud for segmentation', segments == null ? naIfNull(null) : '')
        } catch (Throwable t) {
            report('local_segments_count', null, "n/a - ${t}", '')
        }

        // Object 1:1 relationships (support within Form Container fragments deprecated in 2025.Q3)
        try {
            def relationshipsClass = loadClass('com.liferay.object.service.ObjectRelationshipLocalServiceUtil')
            def oneToOne = relationshipsClass ? relationshipsClass.getObjectRelationships(-1, -1).findAll { it.type == 'oneToOne' } : null
            report('object_one_to_one_relationships_count', oneToOne?.size(), 'Object 1:1 relationships: support within Form Container fragments deprecated in 2025.Q3, no direct replacement', oneToOne == null ? naIfNull(null) : '')
        } catch (Throwable t) {
            report('object_one_to_one_relationships_count', null, "n/a - ${t}", '')
        }

        // Widgets embedded in fragments (deprecated in 2024.Q4: add widgets directly to content pages)
        try {
            def fragmentLinkClass = loadClass('com.liferay.fragment.service.FragmentEntryLinkLocalServiceUtil')
            if (fragmentLinkClass == null) {
                report('fragments_embedded_widgets_count', null, 'Fragments: n/a (not available in this release)', '')
            } else {
                def dynamicQuery = fragmentLinkClass.dynamicQuery()
                dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.like('html', '%<lfr-widget-%'))
                report('fragments_embedded_widgets_count', fragmentLinkClass.dynamicQueryCount(dynamicQuery),
                        'Fragments on pages that embed widgets (<lfr-widget-...>): deprecated in 2024.Q4; add widgets directly to content pages', '')
            }
        } catch (Throwable t) {
            report('fragments_embedded_widgets_count', null, "n/a - ${t}", '')
        }

        // Portal properties of deprecated features
        [
                [key: 'live_users_enabled', property: 'live.users.enabled', status: 'Live Users: deprecated in 7.2, replaced by Analytics Cloud'],
                [key: 'soap_web_services_enabled', property: 'axis.servlet.enabled', status: 'SOAP Web Services: deprecated (disabled by default in 7.4), replaced by JSON web services, REST and GraphQL'],
        ].each { check ->
            def value = com.liferay.portal.kernel.util.PropsUtil.get(check.property)
            report(check.key, value == 'true' ? 1 : 0, "${check.status} (${check.property}=${value})", '')
        }

        // Velocity in workflow definitions (Velocity no longer available in workflow from 2025.Q4)
        try {
            def kaleoClass = loadClass('com.liferay.portal.workflow.kaleo.service.KaleoDefinitionLocalServiceUtil')
            if (kaleoClass == null) {
                report('workflow_velocity_definitions_count', null, 'Workflow: n/a (not available in this release)', '')
            } else {
                def velocityDefinitions = kaleoClass.getKaleoDefinitions(-1, -1).findAll {
                    (it.content ?: '').toLowerCase().contains('<template-language>velocity')
                }
                report('workflow_velocity_definitions_count', velocityDefinitions.size(),
                        'Workflow definitions with Velocity templates: Velocity is no longer available in workflow from 2025.Q4; use FreeMarker',
                        velocityDefinitions.collect { " - ${it.name} v${it.version}" }.join('\n'))
            }
        } catch (Throwable t) {
            report('workflow_velocity_definitions_count', null, "n/a - ${t}", '')
        }

        // Velocity (VM) templates for web content / widgets
        try {
            def templateService = com.liferay.dynamic.data.mapping.service.DDMTemplateLocalServiceUtil
            def vmQuery = templateService.dynamicQuery()
            vmQuery.add(restrictions.eq('language', 'vm'))
            report('velocity_templates_count', templateService.dynamicQueryCount(vmQuery),
                    'Velocity (vm) web content / widget templates: migrate to FreeMarker (see data_wc_templates_by_lang_vm_count, data_adt_templates_by_lang_vm_count)', '')
        } catch (Throwable t) {
            report('velocity_templates_count', null, "n/a - ${t}", '')
        }

        // ------------------------------------------------------------------
        // 4. Authentication / SSO integrations that are archived or deprecated
        // ------------------------------------------------------------------
        try {
            def configurationAdminReference = bundleContext?.getServiceReference('org.osgi.service.cm.ConfigurationAdmin')
            if (configurationAdminReference == null) {
                report('sso_integrations_enabled_count', null, 'n/a - ConfigurationAdmin not available', '')
            } else {
                def configurationAdmin = bundleContext.getService(configurationAdminReference)
                try {
                    def ssoTypes = [
                            '.sso.cas.'       : 'CAS (archived in 7.4; use SAML, OpenID Connect or token-based SSO)',
                            '.sso.ntlm.'      : 'NTLM (archived in 7.4; replaced by Kerberos)',
                            '.sso.opensso.'   : 'OpenSSO / OpenAM (all versions of OpenAM deprecated in 2024.Q4)',
                            '.sso.openam.'    : 'OpenAM (all versions deprecated in 2024.Q4)',
                            '.sso.google.'    : 'Google Login / SSO (archived in 7.4; use SAML, OpenID Connect or token-based SSO)',
                            '.sso.openid.'    : 'OpenID (deprecated in 7.2, replaced by OpenID Connect)',
                            '.oauth.'         : 'OAuth 1.0a (archived in 7.4; replaced by OAuth 2.0)',
                    ]
                    def enabled = []
                    (configurationAdmin.listConfigurations(null) ?: []).each { configuration ->
                        def pid = (configuration.pid ?: '').toLowerCase()
                        def match = ssoTypes.find { pid.contains(it.key) && !pid.contains('.oauth2.') && !pid.contains('.openid.connect.') }
                        if (match) {
                            def properties = configuration.properties
                            def isEnabled = properties?.get('enabled')
                            if (isEnabled != null && isEnabled.toString() == 'true') {
                                enabled << "${match.value} { pid=${configuration.pid} }"
                            }
                        }
                    }
                    report('sso_integrations_enabled_count', enabled.size(),
                            'Archived / deprecated authentication integrations that are enabled', enabled.collect { " - ${it}" }.join('\n'))

                    def akismet = (configurationAdmin.listConfigurations('(service.pid=*akismet*)') ?: []).findAll {
                        def apiKey = it.properties?.get('apiKey')
                        apiKey != null && apiKey.toString().trim()
                    }
                    report('akismet_configured_count', akismet.size(), 'Akismet spam filtering: deprecated in 2024.Q4, no direct replacement', '')

                    def openOfficeEnabled = com.liferay.portal.kernel.util.PropsUtil.get('openoffice.server.enabled') == 'true' ||
                            (configurationAdmin.listConfigurations('(service.pid=*OpenOffice*)') ?: []).any { it.properties?.get('serverEnabled')?.toString() == 'true' }
                    report('openoffice_integration_enabled', openOfficeEnabled ? 1 : 0,
                            'LibreOffice / OpenOffice document conversion enabled: Apache OpenOffice support deprecated in 2026.Q3, LibreOffice is the supported replacement (same settings)', '')
                } finally {
                    bundleContext.ungetService(configurationAdminReference)
                }
            }
        } catch (Throwable t) {
            report('sso_integrations_enabled_count', null, "n/a - ${t}", '')
        }

        // ------------------------------------------------------------------
        // 5. Platform: Java, application server, search engine, archived modules
        // ------------------------------------------------------------------
        def javaSpec = System.getProperty('java.specification.version', '')
        def javaMajor = javaSpec.startsWith('1.') ? javaSpec.substring(2) : javaSpec
        report('java_version_count', (javaMajor.isInteger() && javaMajor.toInteger() < 17) ? 1 : 0,
                "Java ${System.getProperty('java.version')}: JDK 8 support ended with the 2024.Q4 release (7.4 must then use JDK 11); Quarterly Releases require JDK 17 or 21 (2025.Q1 breaking changes)", '')

        try {
            def appServerIssue = ''
            if (com.liferay.portal.kernel.util.ServerDetector.isTomcat()) {
                def releaseNotes = new File(System.getProperty('catalina.home'), 'RELEASE-NOTES')
                def tomcatVersion = releaseNotes.canRead() ? (releaseNotes.text.find(/Apache Tomcat Version (\d+)/) { all, major -> major }) : null
                if (tomcatVersion != null && tomcatVersion.toInteger() < 10) {
                    appServerIssue = "Apache Tomcat ${tomcatVersion}: not supported from 2025.Q3 (Jakarta EE 10); upgrade to Tomcat 10.1.x"
                }
            } else {
                appServerIssue = "${com.liferay.portal.kernel.util.ServerDetector.getServerId()}: JBoss EAP 7.4, WildFly 26.1 and WebLogic 14c are not supported from 2025.Q3 (Jakarta EE 10, use JBoss EAP 8.0 or a newer WildFly); WebSphere support ended with 2024.Q4. Check the compatibility matrix"
            }
            report('app_server_count', appServerIssue ? 1 : 0, appServerIssue ?: 'Application server: no known deprecation', '')
        } catch (Throwable t) {
            report('app_server_count', null, "n/a - ${t}", '')
        }

        try {
            def searchReference = bundleContext?.getServiceReference('com.liferay.portal.search.engine.SearchEngineInformation')
            def searchIssue = ''
            def searchDetails = 'n/a'
            if (searchReference != null) {
                def searchEngineInformation = bundleContext.getService(searchReference)
                try {
                    def vendor = searchEngineInformation.vendorString ?: ''
                    def version = searchEngineInformation.clientVersionString ?: ''
                    searchDetails = "${vendor} ${version}"
                    if (vendor.toLowerCase().contains('solr')) {
                        searchIssue = 'Solr connector: maintenance mode in 7.4; use Elasticsearch / OpenSearch'
                    } else if (version.startsWith('7.') || version.startsWith('6.')) {
                        searchIssue = "Elasticsearch ${version}: Elasticsearch 7 has reached end-of-life and is not supported from 2026.Q1; upgrade to Elasticsearch 8"
                    }
                    if (vendor.toLowerCase().contains('sidecar') || vendor.toLowerCase().contains('embedded')) {
                        searchIssue = (searchIssue ? searchIssue + '; ' : '') + 'Sidecar / embedded Elasticsearch is not supported for production'
                    }
                } finally {
                    bundleContext.ungetService(searchReference)
                }
            }
            report('search_engine_count', searchIssue ? 1 : 0, searchIssue ?: "Search engine: ${searchDetails}", '')
        } catch (Throwable t) {
            report('search_engine_count', null, "n/a - ${t}", '')
        }

        try {
            def archivedBundles = (bundleContext?.bundles ?: []).findAll {
                def bsn = it.symbolicName ?: ''
                it.state == org.osgi.framework.Bundle.ACTIVE && (bsn.startsWith('com.liferay.sync.') || bsn.contains('.solr'))
            }*.symbolicName.sort()
            report('archived_modules_active_count', archivedBundles.size(),
                    'Active modules of archived / maintenance features (Liferay Sync: archived in 7.4; Solr connector: maintenance mode in 7.4)',
                    archivedBundles.collect { " - ${it}" }.join('\n'))
        } catch (Throwable t) {
            report('archived_modules_active_count', null, "n/a - ${t}", '')
        }

        // ------------------------------------------------------------------
        // 6. Custom code using removed / deprecated frontend and plugin technologies
        // ------------------------------------------------------------------
        try {
            def liferayHome = com.liferay.portal.kernel.util.PropsUtil.get('liferay.home')
            def moduleDir = com.liferay.portal.kernel.util.PropsUtil.get('module.framework.modules.dir') ?: "${liferayHome}/osgi/modules"
            def warDir = com.liferay.portal.kernel.util.PropsUtil.get('module.framework.war.dir') ?: "${liferayHome}/osgi/war"
            def customArtifacts = [moduleDir, warDir].collect { new File(it as String) }.findAll { it.isDirectory() }.collect {
                (it.listFiles() ?: []).findAll { f -> f.name.endsWith('.jar') || f.name.endsWith('.war') }
            }.flatten()

            def soy = [], npmBundler = [], auiNav = [], oauth2Js = [], javaxEE = [], autoFields = []
            customArtifacts.each { File artifact ->
                def zip = null
                try {
                    zip = new java.util.zip.ZipFile(artifact)
                    def hasSoy = false, hasNpm = false, hasAuiNav = false, hasOAuth2 = false, hasAutoFields = false
                    def hasJavax = false
                    def manifestEntry = zip.getEntry('META-INF/MANIFEST.MF')
                    if (manifestEntry != null) {
                        def manifest = zip.getInputStream(manifestEntry).getText('UTF-8').replaceAll(/\r?\n /, '')
                        if (manifest.contains('Liferay-JS-Config')) {
                            hasNpm = true
                        }
                        def imports = manifest.find(/(?m)^Import-Package: .*$/) ?: ''
                        if (imports.contains('javax.servlet') || imports.contains('javax.portlet')) {
                            hasJavax = true
                        }
                    }
                    def webXml = zip.getEntry('WEB-INF/web.xml')
                    if (webXml != null) {
                        def text = zip.getInputStream(webXml).getText('UTF-8')
                        if (text.contains('java.sun.com/xml/ns') || text.contains('xmlns.jcp.org/xml/ns')) {
                            hasJavax = true
                        }
                    }
                    zip.entries().each { entry ->
                        def name = entry.name
                        if (name.endsWith('.soy')) {
                            hasSoy = true
                        } else if (!entry.isDirectory() && entry.size < 2000000 &&
                                (name.endsWith('.jsp') || name.endsWith('.jspf') || name.endsWith('.js') || name.endsWith('package.json'))) {
                            def text = zip.getInputStream(entry).getText('UTF-8')
                            if (name.endsWith('package.json') && text.contains('liferay-npm-bundler')) {
                                hasNpm = true
                            }
                            if (text.contains('<aui:nav ') || text.contains('<aui:nav>') || text.contains('<aui:nav-bar')) {
                                hasAuiNav = true
                            }
                            if (text.contains('Liferay.OAuth2')) {
                                hasOAuth2 = true
                            }
                            if (text.contains('liferay-auto-fields')) {
                                hasAutoFields = true
                            }
                        }
                    }
                    if (hasSoy) soy << artifact.name
                    if (hasNpm) npmBundler << artifact.name
                    if (hasAuiNav) auiNav << artifact.name
                    if (hasOAuth2) oauth2Js << artifact.name
                    if (hasJavax) javaxEE << artifact.name
                    if (hasAutoFields) autoFields << artifact.name
                } catch (Throwable ignored) {
                } finally {
                    try {
                        zip?.close()
                    } catch (Throwable ignored) {
                    }
                }
            }

            report('custom_javax_modules_count', javaxEE.size(), 'Custom modules / WARs using Java EE (javax.servlet, javax.portlet): Liferay moved to Jakarta EE 10 in 2025.Q3; javax.* code must be migrated to jakarta.*', javaxEE.collect { " - ${it}" }.join('\n'))
            report('custom_soy_modules_count', soy.size(), 'Custom modules with Soy templates: Soy is no longer used in Liferay frontend builds (2026.Q3) and the Soy-based components were removed; rewrite with React or JSP', soy.collect { " - ${it}" }.join('\n'))
            report('custom_npm_bundler_modules_count', npmBundler.size(), 'Custom modules built with liferay-npm-bundler (AMD): npm bundler deprecated in 2024.Q4 and the AMD loader removed in 2025.Q2; use ECMAScript modules', npmBundler.collect { " - ${it}" }.join('\n'))
            report('custom_aui_nav_tags_count', auiNav.size(), 'Custom JSPs using aui:nav-bar / aui:nav-item / aui:nav-bar-search: tags removed in 2025.Q2; use Clay', auiNav.collect { " - ${it}" }.join('\n'))
            report('custom_liferay_oauth2_js_count', oauth2Js.size(), 'Custom JavaScript using Liferay.OAuth2: deprecated in 2025.Q2', oauth2Js.collect { " - ${it}" }.join('\n'))
            report('custom_auto_fields_count', autoFields.size(), 'Custom code using the AlloyUI liferay-auto-fields module: AlloyUI deprecated in 7.2; from 2026.Q4 the module loads only with the deprecation feature flag LPD-57347 (on after an upgrade)', autoFields.collect { " - ${it}" }.join('\n'))
        } catch (Throwable t) {
            report('custom_modules_scan_count', null, "n/a - ${t}", '')
        }

        try {
            def extPlugins = uasInstalledPluginPackages().findAll {
                ('ext' in it.types) || (it.context ?: '').endsWith('-ext')
            }*.moduleId.unique().sort()
            report('ext_plugins_count', extPlugins.size(), 'EXT plugins: support removed in 7.4; replaced by configuration settings and standard extension points', extPlugins.collect { " - ${it}" }.join('\n'))
        } catch (Throwable t) {
            report('ext_plugins_count', null, "n/a - ${t}", '')
        }

        // ------------------------------------------------------------------
        // Summary
        // ------------------------------------------------------------------
        println UASUtils.toCSVLine('deprecations_in_use_count', found.size(),
                "Deprecated, archived, removed or maintenance-mode features in use (details in the deprecation_* lines):\n${found.collect { " - ${it}" }.join('\n')}")
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '6_deprecations.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')

        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__6_deprecations_groovy()
// END included '6_deprecations.groovy'

// BEGIN included '7_additional_info.groovy'
// Sizing and hidden customization data: Documents and Media storage, Marketplace apps, scripts in workflows /
// scheduled jobs, languages. Read-only and self-contained: works on Liferay 7.0 and later.

// Wrapper function for '7_additional_info.groovy'
def invoke__7_additional_info_groovy(Map<String, Object> uasContext) {

    try {
        def humanSize = { Number bytes ->
            if (bytes == null) {
                return 'n/a'
            }
            def units = ['B', 'KB', 'MB', 'GB', 'TB']
            double value = bytes.doubleValue()
            int unit = 0
            while (value >= 1024 && unit < units.size() - 1) {
                value /= 1024
                unit++
            }
            return String.format('%.1f %s', value, units[unit])
        }

        def bundleContext = null
        try {
            bundleContext = com.liferay.portal.kernel.module.util.SystemBundleUtil.getBundleContext()
        } catch (Throwable ignored) {
        }
        if (bundleContext == null) {
            try {
                bundleContext = org.osgi.framework.FrameworkUtil.getBundle(
                        com.liferay.dynamic.data.mapping.service.DDMStructureLocalService.class).getBundleContext()
            } catch (Throwable ignored) {
            }
        }
        def loadClass = { String className ->
            try {
                return Class.forName(className)
            } catch (Throwable ignored) {
            }
            def parts = className.tokenize('.')
            def appPrefix = parts.size() > 3 ? parts[0..3].join('.') : className
            for (candidate in (bundleContext?.bundles ?: []).findAll {
                it.state == org.osgi.framework.Bundle.ACTIVE && it.symbolicName && it.symbolicName.startsWith(appPrefix)
            }) {
                try {
                    return candidate.loadClass(className)
                } catch (Throwable ignored) {
                }
            }
            return null
        }

        // ------------------------------------------------------------------
        // Documents and Media storage (sizes from the database; the file store itself is not read)
        // ------------------------------------------------------------------
        // sums over every file and file version: a heavy part, skipped when it is not safe (see _uas_safety.groovy)
        String sizeSkip = uasSafetyCheck(true)
        if (sizeSkip != null) {
            String message = uasSafetySkipped(sizeSkip, 'Documents and Media sizes (data_dl_*_size_bytes)')
            ['data_dl_total_size_bytes', 'data_dl_files_by_mime_type', 'data_dl_all_versions_size_bytes'].each { println UASUtils.toCSVLine(it, '', message) }
        } else {
        try {
            def dlFileEntryService = com.liferay.document.library.kernel.service.DLFileEntryLocalServiceUtil
            def projections = com.liferay.portal.kernel.dao.orm.ProjectionFactoryUtil

            def sumQuery = dlFileEntryService.dynamicQuery()
            sumQuery.setProjection(projections.sum('size'))
            def totalSize = dlFileEntryService.dynamicQuery(sumQuery)?.find { it != null } ?: 0

            def byMimeQuery = dlFileEntryService.dynamicQuery()
            byMimeQuery.setProjection(projections.projectionList()
                    .add(projections.groupProperty('mimeType'))
                    .add(projections.rowCount())
                    .add(projections.sum('size')))
            def byMime = dlFileEntryService.dynamicQuery(byMimeQuery).collect { row ->
                [mimeType: row[0] ?: '(none)', count: (row[1] ?: 0) as long, size: (row[2] ?: 0) as long]
            }.sort { -it.size }

            def largestQuery = dlFileEntryService.dynamicQuery()
            largestQuery.setProjection(projections.max('size'))
            def largest = dlFileEntryService.dynamicQuery(largestQuery)?.find { it != null } ?: 0

            println UASUtils.toCSVLine('data_dl_total_size_bytes', totalSize,
                    "Latest versions of all Documents and Media files: ${humanSize(totalSize)}, largest file: ${humanSize(largest)} (from DLFileEntry.size)")
            println UASUtils.toCSVLine('data_dl_files_by_mime_type', byMime.size(),
                    "mimeType, files, size (largest first, top 25):\n${(byMime as List).subList(0, Math.min(25, byMime.size())).collect { " - ${it.mimeType}, ${it.count}, ${humanSize(it.size)}" }.join('\n')}")

            def versionsSumQuery = com.liferay.document.library.kernel.service.DLFileVersionLocalServiceUtil.dynamicQuery()
            versionsSumQuery.setProjection(projections.sum('size'))
            def versionsSize = com.liferay.document.library.kernel.service.DLFileVersionLocalServiceUtil.dynamicQuery(versionsSumQuery)?.find { it != null } ?: 0
            println UASUtils.toCSVLine('data_dl_all_versions_size_bytes', versionsSize,
                    "All versions of all Documents and Media files: ${humanSize(versionsSize)} (approximate size of the file store to migrate)")
        } catch (Throwable t) {
            println UASUtils.toCSVLine('data_dl_total_size_bytes', '', "n/a - ${t}")
        }
        }

        // ------------------------------------------------------------------
        // Marketplace apps (.lpkg) installed
        // ------------------------------------------------------------------
        try {
            def marketplaceDir = com.liferay.portal.kernel.util.PropsUtil.get('module.framework.marketplace.dir') ?:
                    "${com.liferay.portal.kernel.util.PropsUtil.get('liferay.home')}/osgi/marketplace"
            def lpkgs = (new File(marketplaceDir as String).listFiles() ?: []).findAll { it.isFile() && it.name.endsWith('.lpkg') }.sort { it.name }
            def liferayLpkgs = lpkgs.findAll { it.name.startsWith('Liferay') }
            def otherLpkgs = lpkgs - liferayLpkgs
            println UASUtils.toCSVLine('custom_code_marketplace_apps_count', otherLpkgs.size(),
                    "Marketplace apps (.lpkg) in '${marketplaceDir}' not named 'Liferay*' (${liferayLpkgs.size()} Liferay packages not listed):\n${otherLpkgs.collect { " - ${it.name} (${humanSize(it.length())})" }.join('\n')}")
        } catch (Throwable t) {
            println UASUtils.toCSVLine('custom_code_marketplace_apps_count', '', "n/a - ${t}")
        }

        // ------------------------------------------------------------------
        // Scripts in workflow definitions, scheduled jobs and Dispatch triggers (hidden custom code)
        // ------------------------------------------------------------------
        try {
            def kaleoClass = loadClass('com.liferay.portal.workflow.kaleo.service.KaleoDefinitionLocalServiceUtil')
            if (kaleoClass == null) {
                println UASUtils.toCSVLine('custom_code_workflow_scripts_count', '', 'n/a - workflow not available in this release')
            } else {
                def withScripts = kaleoClass.getKaleoDefinitions(-1, -1).collect { definition ->
                    def content = definition.content ?: ''
                    def languages = (content =~ /<script-language>\s*([a-zA-Z]+)\s*<\/script-language>/).collect { it[1].toLowerCase() }
                    [definition: definition, scripts: languages.size(), languages: languages.unique()]
                }.findAll { it.scripts > 0 }
                println UASUtils.toCSVLine('custom_code_workflow_scripts_count', withScripts.sum(0) { it.scripts },
                        "Scripts (actions / conditions / assignments) in workflow definitions, name vVersion: count (languages):\n${withScripts.collect { " - ${it.definition.name} v${it.definition.version}: ${it.scripts} (${it.languages.join(', ')})" }.join('\n')}")
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('custom_code_workflow_scripts_count', '', "n/a - ${t}")
        }

        try {
            def jobs = com.liferay.portal.kernel.scheduler.SchedulerEngineHelperUtil.getScheduledJobs()
            def customJobs = jobs.findAll { job ->
                def name = (job.jobName ?: '') + ' ' + (job.groupName ?: '')
                // Dispatch jobs are reported in custom_code_dispatch_triggers_count
                !name.contains('com.liferay.') && !name.startsWith('DISPATCH_')
            }
            println UASUtils.toCSVLine('custom_code_scheduled_jobs_count', customJobs.size(),
                    "Scheduled jobs not provided by Liferay, excluding Dispatch jobs (${jobs.size()} scheduled jobs in total), jobName | groupName:\n${customJobs.collect { " - ${it.jobName} | ${it.groupName}" }.join('\n')}")
        } catch (Throwable t) {
            println UASUtils.toCSVLine('custom_code_scheduled_jobs_count', '', "n/a - ${t}")
        }

        try {
            def dispatchClass = loadClass('com.liferay.dispatch.service.DispatchTriggerLocalServiceUtil')
            if (dispatchClass == null) {
                println UASUtils.toCSVLine('custom_code_dispatch_triggers_count', '', 'n/a - Dispatch not available in this release')
            } else {
                def triggers = dispatchClass.getDispatchTriggers(-1, -1)
                def system = triggers.findAll { t -> try { t.isSystem() } catch (Throwable ignored) { false } }
                def userTriggers = triggers - system
                def byType = userTriggers.countBy { it.dispatchTaskExecutorType }
                println UASUtils.toCSVLine('custom_code_dispatch_triggers_count', userTriggers.size(),
                        "Dispatch triggers created by users (${system.size()} system triggers not counted), by task executor type (e.g. groovy-script = Groovy code):\n${byType.collect { " - ${it.key}: ${it.value}" }.join('\n')}")
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('custom_code_dispatch_triggers_count', '', "n/a - ${t}")
        }

        // ------------------------------------------------------------------
        // Languages
        // ------------------------------------------------------------------
        try {
            def companyLocales = com.liferay.portal.kernel.service.CompanyLocalServiceUtil.getCompanies().collect { company ->
                def locales = com.liferay.portal.kernel.util.PrefsPropsUtil.getString(company.companyId, 'locales') ?:
                        com.liferay.portal.kernel.util.PropsUtil.get('locales.enabled')
                "${company.webId}: default ${company.locale}, available ${locales}"
            }
            // only sites whose settings mention inheritLocales (instead of loading every group, incl. one per user)
            def localesQuery = com.liferay.portal.kernel.service.GroupLocalServiceUtil.dynamicQuery()
            localesQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.eq('site', true))
            localesQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.like('typeSettings', '%inheritLocales%'))
            def sitesWithOwnLanguages = com.liferay.portal.kernel.service.GroupLocalServiceUtil.dynamicQuery(localesQuery).findAll {
                it.getTypeSettingsProperty('inheritLocales') == 'false'
            }
            def allLocales = com.liferay.portal.kernel.util.PropsUtil.get('locales.enabled')?.tokenize(',') ?: []
            println UASUtils.toCSVLine('data_locales_enabled_count', allLocales.size(),
                    "Languages per virtual instance:\n${companyLocales.collect { " - ${it}" }.join('\n')}\nSites with their own language settings: ${sitesWithOwnLanguages.size()}")
        } catch (Throwable t) {
            println UASUtils.toCSVLine('data_locales_enabled_count', '', "n/a - ${t}")
        }
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '7_additional_info.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')

        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__7_additional_info_groovy()
// END included '7_additional_info.groovy'

// BEGIN included '1_hosting.groovy'
// Hosting model: Liferay SaaS, Liferay PaaS (Liferay Cloud), self-hosted cloud native (Kubernetes / containers),
// self-hosted on a cloud platform or cloud VM, or self-hosted on premises. Best effort, based on what the JVM can
// see: environment variable NAMES (never their values), container / Kubernetes marker files, the machine vendor
// in /sys/class/dmi/id, and the suffixes of the database host and virtual host names (never the names themselves).
// Read-only, no network calls. Works on Liferay 6.1 and later.

// Wrapper function for '1_hosting.groovy'
def invoke__1_hosting_groovy(Map<String, Object> uasContext) {

    try {
        def loadClass = { String className ->
            try {
                return Class.forName(className, true, this.getClass().getClassLoader())
            } catch (Throwable ignored) {
                return null
            }
        }
        def readFile = { String path ->
            try {
                def file = new File(path)
                return (file.isFile() && file.canRead()) ? file.getText().trim() : ''
            } catch (Throwable ignored) {
                return ''
            }
        }
        def exists = { String path ->
            try {
                return new File(path).exists()
            } catch (Throwable ignored) {
                return false
            }
        }

        Map<String, String> env = [:]
        try {
            env = System.getenv() ?: [:]
        } catch (Throwable ignored) {
        }
        def envNames = env.keySet().collect { it.toString() }
        def hasEnv = { String name -> envNames.contains(name) }
        def envWithPrefix = { String prefix -> envNames.findAll { it.startsWith(prefix) }.sort() }

        def propsUtil = loadClass('com.liferay.portal.kernel.util.PropsUtil')
        def prop = { String key ->
            try {
                return propsUtil?.get(key)?.toString() ?: ''
            } catch (Throwable ignored) {
                return ''
            }
        }

        List<String> signals = []

        // ---- host names Liferay is reached with / database host: only the suffix is used ----------------------
        List<String> hostNames = []
        try {
            def companyService = loadClass('com.liferay.portal.kernel.service.CompanyLocalServiceUtil') ?: loadClass('com.liferay.portal.service.CompanyLocalServiceUtil')
            companyService?.getCompanies()?.each { company ->
                try {
                    if (company.virtualHostname) {
                        hostNames << company.virtualHostname.toString().toLowerCase()
                    }
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        try {
            loadClass('com.liferay.portal.kernel.service.VirtualHostLocalServiceUtil')?.getVirtualHosts(-1, -1)?.each {
                hostNames << it.hostname.toString().toLowerCase()
            }
        } catch (Throwable ignored) {
        }
        if (prop('web.server.host')) {
            hostNames << prop('web.server.host').toLowerCase()
        }
        def hostSuffix = { List<String> suffixes -> hostNames.any { host -> suffixes.any { host.endsWith(it) } } }

        String dbHost = ''
        try {
            def matcher = (prop('jdbc.default.url') =~ /\/\/(?:[^@\/]*@)?([^\/:;?,]+)/)
            if (matcher.find()) {
                dbHost = matcher.group(1).toLowerCase()
            }
        } catch (Throwable ignored) {
        }

        // ---- Liferay SaaS / PaaS ---------------------------------------------------------------------------------
        def lcpVars = envWithPrefix('LCP_')
        boolean saas = hostSuffix(['.lxc.liferay.com'])
        boolean liferayCloud = !lcpVars.isEmpty() || hostSuffix(['.lfr.cloud'])
        if (saas) {
            signals << 'host names on lxc.liferay.com (Liferay SaaS)'
        }
        if (!lcpVars.isEmpty()) {
            signals << "Liferay Cloud environment variables (${lcpVars.size()}: ${(lcpVars as List).subList(0, Math.min(5, lcpVars.size())).join(', ')}${lcpVars.size() > 5 ? ', ...' : ''})"
        }
        if (hostSuffix(['.lfr.cloud'])) {
            signals << 'host names on lfr.cloud (Liferay Cloud)'
        }

        // ---- containers and Kubernetes ---------------------------------------------------------------------------
        boolean kubernetes = hasEnv('KUBERNETES_SERVICE_HOST') || exists('/var/run/secrets/kubernetes.io/serviceaccount')
        String cgroup = readFile('/proc/1/cgroup') + '\n' + readFile('/proc/self/cgroup')
        String mountInfo = ''
        if (!kubernetes) {
            mountInfo = readFile('/proc/self/mountinfo')
        }
        boolean docker = exists('/.dockerenv') || cgroup.contains('docker') || mountInfo.contains('/docker/containers/')
        boolean podman = exists('/run/.containerenv') || cgroup.contains('libpod')
        boolean container = kubernetes || docker || podman || cgroup.contains('kubepods') || cgroup.contains('containerd') ||
                hasEnv('container')
        boolean openShift = !envWithPrefix('OPENSHIFT_').isEmpty() || exists('/var/run/secrets/kubernetes.io/serviceaccount/service-ca.crt')
        boolean liferayImage = exists('/usr/local/bin/liferay_entrypoint.sh')
        if (kubernetes) {
            signals << (openShift ? 'Kubernetes (OpenShift) service account / environment' : 'Kubernetes service account / environment')
        }
        if (docker || podman || (container && !kubernetes)) {
            signals << "container runtime markers (${[docker ? 'Docker' : null, podman ? 'Podman' : null, cgroup.contains('containerd') ? 'containerd' : null].findAll { it }.join(', ') ?: 'container'})"
        }
        if (liferayImage) {
            signals << 'official Liferay Docker image (liferay_entrypoint.sh)'
        }

        // ---- cloud provider ----------------------------------------------------------------------------------------
        String dmi = ['sys_vendor', 'product_name', 'bios_vendor', 'bios_version', 'board_vendor', 'chassis_asset_tag']
                .collect { readFile("/sys/class/dmi/id/${it}") }.join(' | ').toLowerCase()
        String hypervisor = readFile('/sys/hypervisor/uuid').toLowerCase()
        Map<String, List<String>> providerSignals = [:]
        def addProvider = { String provider, String signal ->
            if (!providerSignals[provider]) {
                providerSignals[provider] = []
            }
            providerSignals[provider] << signal
        }
        if (dmi.contains('amazon') || hypervisor.startsWith('ec2')) addProvider('AWS', 'machine vendor')
        if (dmi.contains('7783-7084-3265-9085-8269-3286-77')) addProvider('Microsoft Azure', 'machine vendor')
        if (dmi.contains('google')) addProvider('Google Cloud', 'machine vendor')
        if (dmi.contains('oraclecloud') || dmi.contains('oracle cloud')) addProvider('Oracle Cloud', 'machine vendor')
        if (dmi.contains('alibaba')) addProvider('Alibaba Cloud', 'machine vendor')
        if (dmi.contains('digitalocean')) addProvider('DigitalOcean', 'machine vendor')
        if (dmi.contains('ibm') && dmi.contains('cloud')) addProvider('IBM Cloud', 'machine vendor')
        // only variables set by the platform itself: AWS_* / AZURE_* SDK settings (e.g. credentials for S3) are also used on premises
        if (['AWS_EXECUTION_ENV', 'AWS_WEB_IDENTITY_TOKEN_FILE', 'AWS_CONTAINER_CREDENTIALS_RELATIVE_URI', 'ECS_CONTAINER_METADATA_URI',
             'ECS_CONTAINER_METADATA_URI_V4'].any { hasEnv(it) }) addProvider('AWS', 'platform environment variables')
        if (['WEBSITE_SITE_NAME', 'WEBSITE_INSTANCE_ID', 'CONTAINER_APP_NAME', 'AZURE_FEDERATED_TOKEN_FILE'].any { hasEnv(it) }) addProvider('Microsoft Azure', 'platform environment variables')
        if (['K_SERVICE', 'GAE_APPLICATION'].any { hasEnv(it) }) addProvider('Google Cloud', 'platform environment variables')
        if (dbHost.endsWith('.rds.amazonaws.com')) addProvider('AWS', 'Amazon RDS database')
        if (dbHost.endsWith('.database.azure.com') || dbHost.endsWith('.database.windows.net')) addProvider('Microsoft Azure', 'Azure database')
        if (dbHost.endsWith('.oraclecloud.com')) addProvider('Oracle Cloud', 'Oracle Cloud database')
        if (dbHost.contains('cloudsql') || prop('jdbc.default.url').contains('cloudSqlInstance')) addProvider('Google Cloud', 'Cloud SQL database')

        // ---- managed services ----------------------------------------------------------------------------------------
        List<String> managed = []
        if (dbHost.endsWith('.rds.amazonaws.com')) managed << 'Database: Amazon RDS / Aurora'
        if (dbHost.endsWith('.database.azure.com')) managed << 'Database: Azure Database (PostgreSQL / MySQL)'
        if (dbHost.endsWith('.database.windows.net')) managed << 'Database: Azure SQL'
        if (dbHost.contains('cloudsql') || prop('jdbc.default.url').contains('cloudSqlInstance')) managed << 'Database: Google Cloud SQL'
        if (dbHost.endsWith('.oraclecloud.com')) managed << 'Database: Oracle Cloud database'
        String store = prop('dl.store.impl')
        String storeName = store ? store.substring(store.lastIndexOf('.') + 1) : ''
        if (storeName.toLowerCase().contains('s3')) managed << "File store: Amazon S3 (${storeName})"
        if (storeName.toLowerCase().contains('gcs')) managed << "File store: Google Cloud Storage (${storeName})"
        if (storeName.toLowerCase().contains('azure')) managed << "File store: Azure Blob Storage (${storeName})"
        if (exists('/mnt/persistent-storage')) managed << 'File store: Liferay Cloud persistent storage'

        // ---- platform services (third-party PaaS) ------------------------------------------------------------------
        String platformService = ''
        if (hasEnv('WEBSITE_SITE_NAME') || hasEnv('WEBSITE_INSTANCE_ID')) platformService = 'Azure App Service'
        else if (hasEnv('CONTAINER_APP_NAME')) platformService = 'Azure Container Apps'
        else if (hasEnv('ECS_CONTAINER_METADATA_URI') || hasEnv('ECS_CONTAINER_METADATA_URI_V4')) platformService = 'Amazon ECS / Fargate'
        else if (hasEnv('K_SERVICE')) platformService = 'Google Cloud Run'
        else if (hasEnv('GAE_APPLICATION')) platformService = 'Google App Engine'

        String provider = providerSignals ? providerSignals.keySet().join(' / ') : ''
        if (provider) {
            signals << "cloud provider ${provider} (${providerSignals.collect { k, v -> "${k}: ${v.unique().join(', ')}" }.join('; ')})"
        }
        if (platformService) {
            signals << "platform service environment variables (${platformService})"
        }

        // ---- conclusion --------------------------------------------------------------------------------------------
        String model
        String confidence
        if (saas) {
            model = 'Liferay SaaS (Liferay Experience Cloud)'
            confidence = 'medium (Liferay SaaS does not normally allow Groovy scripts: please confirm)'
        } else if (liferayCloud) {
            model = 'Liferay PaaS (Liferay Cloud)'
            confidence = lcpVars ? 'high' : 'medium'
        } else if (platformService) {
            model = "Self-hosted - cloud platform service (${platformService})"
            confidence = 'high'
        } else if (kubernetes) {
            model = "Self-hosted - cloud native (${openShift ? 'OpenShift / Kubernetes' : 'Kubernetes'}${provider ? ' on ' + provider : ''})"
            confidence = 'high'
        } else if (container) {
            model = "Self-hosted - containers (${podman && !docker ? 'Podman' : 'Docker'}${provider ? ' on ' + provider : ''})"
            confidence = 'high'
        } else if (provider) {
            model = "Self-hosted - cloud virtual machine (${provider})"
            confidence = providerSignals.values().flatten().any { it == 'machine vendor' || it.startsWith('platform') } ? 'high' : 'medium'
        } else {
            model = 'Self-hosted - on premises or private virtual machine'
            confidence = System.getProperty('os.name', '').toLowerCase().contains('windows') ?
                    'low (Windows: container and machine-vendor checks are not available)' : 'medium (no cloud or container signals found)'
        }

        println UASUtils.toCSVLine('infra_hosting_model', model,
                "Best-effort detection, confidence ${confidence}. Possible values: Liferay SaaS, Liferay PaaS (Liferay Cloud), " +
                "Self-hosted - cloud native (Kubernetes), Self-hosted - containers, Self-hosted - cloud platform service, " +
                "Self-hosted - cloud virtual machine, Self-hosted - on premises.\nSignals found:\n" +
                (signals ? signals.collect { " - ${it}" }.join('\n') : ' - none'))
        println UASUtils.toCSVLine('infra_hosting_container_platform',
                kubernetes ? (openShift ? 'OpenShift / Kubernetes' : 'Kubernetes') : (container ? (podman && !docker ? 'Podman' : 'Docker') : 'none detected'),
                "Via Kubernetes service account / environment, /.dockerenv, /run/.containerenv and /proc cgroups" +
                (liferayImage ? '. Runs the official Liferay Docker image' : ''))
        println UASUtils.toCSVLine('infra_hosting_cloud_provider', provider ?: 'none detected',
                providerSignals ? providerSignals.collect { k, v -> "${k}: ${v.unique().join(', ')}" }.join('\n') :
                        'Via machine vendor (/sys/class/dmi/id), environment variable names and the database host suffix')
        println UASUtils.toCSVLine('infra_hosting_managed_services', managed.size(),
                managed ? managed.collect { " - ${it}" }.join('\n') :
                        "No cloud-managed database or file store detected (file store: ${storeName ?: 'default'})")
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '1_hosting.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')

        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__1_hosting_groovy()
// END included '1_hosting.groovy'

// BEGIN included '1_compatibility.groovy'
// Support lifecycle of the running version, and the running stack (JDK, application server, database, operating
// system, search engine, editor) compared with the Liferay DXP compatibility matrix of the current upgrade targets
// (2026.Q1 LTS and 2026.Q4), plus breaking changes of recent releases that can be detected in the installation.
// Sources: the public Liferay end of service life dates, compatibility matrices and release breaking changes.
// Read-only, no network calls. Works on Liferay 6.1 and later.

// Wrapper function for '1_compatibility.groovy'
def invoke__1_compatibility_groovy(Map<String, Object> uasContext) {

    try {
        def TARGET = '2026.Q1 LTS / 2026.Q4'
        def CERTIFIED = 'certified'
        def DEPRECATED = 'deprecated'
        def NOT_CERTIFIED = 'not certified'
        def UNKNOWN = 'unknown'
        List<String> issues = []

        def loadClass = { String className ->
            try {
                return Class.forName(className, true, this.getClass().getClassLoader())
            } catch (Throwable ignored) {
                return null
            }
        }
        def readFile = { String path ->
            try {
                def file = new File(path)
                return (file.isFile() && file.canRead()) ? file.getText() : ''
            } catch (Throwable ignored) {
                return ''
            }
        }
        def propsUtil = loadClass('com.liferay.portal.kernel.util.PropsUtil')
        def prop = { String key ->
            try {
                return propsUtil?.get(key)?.toString() ?: ''
            } catch (Throwable ignored) {
                return ''
            }
        }
        def status = { String key, String component, String state, String detected, String details ->
            if (state == DEPRECATED || state == NOT_CERTIFIED) {
                issues << "${component}: ${detected} (${state})".toString()
            }
            println UASUtils.toCSVLine(key, state, "${detected}. ${details}".toString())
        }

        // ---- 1. Support lifecycle ----------------------------------------------------------------------------------
        def releaseInfo = com.liferay.portal.kernel.util.ReleaseInfo.getReleaseInfo() ?: ''
        def version = com.liferay.portal.kernel.util.ReleaseInfo.getVersion() ?: ''
        String displayName = ''
        try {
            displayName = com.liferay.portal.kernel.util.ReleaseInfo.getVersionDisplayName() ?: ''
        } catch (Throwable ignored) {
        }
        boolean communityEdition = releaseInfo.contains('Community Edition') || (releaseInfo =~ /\bCE\b/).find()
        def quarterlyMatcher = ((displayName + ' ' + releaseInfo) =~ /(\d{4})\.Q([1-4])/)
        String quarterly = quarterlyMatcher.find() ? "${quarterlyMatcher.group(1)}.Q${quarterlyMatcher.group(2)}".toString() : ''
        def parts = version.tokenize('.')
        String majorMinor = parts.size() >= 2 ? parts[0] + '.' + parts[1] : version
        Integer update = null
        def updateMatcher = ((displayName + ' ' + releaseInfo) =~ /(?:Update |\bU)(\d+)\b/)
        if (updateMatcher.find()) {
            update = updateMatcher.group(1).toInteger()
        }

        // First ship date, end of Premium Support, end of life (public Liferay end of service life dates)
        Map<String, List<String>> lifecycle = [
                '2026.Q4': ['2026-11-11', '2027-11-10', '2027-11-10'],
                '2026.Q3': ['2026-08-19', '2027-08-18', '2027-08-18'],
                '2026.Q2': ['2026-05-13', '2027-05-12', '2027-05-12'],
                '2026.Q1': ['2026-03-18', '2029-03-17', '2031-03-17'],
                '2025.Q4': ['2025-11-26', '2026-11-25', '2026-11-25'],
                '2025.Q3': ['2025-09-03', '2026-09-02', '2026-09-02'],
                '2025.Q2': ['2025-05-28', '2026-05-27', '2026-05-27'],
                '2025.Q1': ['2025-02-19', '2028-02-18', '2030-02-18'],
                '2024.Q4': ['2024-12-11', '2025-12-10', '2025-12-10'],
                '2024.Q3': ['2024-09-12', '2025-09-11', '2025-09-11'],
                '2024.Q2': ['2024-06-12', '2025-06-11', '2025-06-11'],
                '2024.Q1': ['2024-03-13', '2027-03-13', '2029-03-12'],
                '2023.Q4': ['2023-12-13', '2025-12-31', '2025-12-31'],
                '2023.Q3': ['2023-10-20', '2025-12-31', '2025-12-31'],
                '7.4'    : ['2023-09-01', '2027-09-01', '2030-09-01'],
                '7.3'    : ['2020-10-13', '2024-10-12', '2027-10-12'],
                '7.2'    : ['2019-06-04', '2023-06-03', '2026-06-03'],
                '7.1'    : ['2018-07-10', '2022-11-13', '2025-11-13'],
                '7.0'    : ['2016-06-15', '2020-06-14', '2023-06-14'],
                '6.2'    : ['2013-12-02', '2017-12-01', '2020-12-01'],
                '6.1'    : ['2012-02-22', '2016-02-21', '2016-02-21']]
        def LTS = ['2024.Q1', '2025.Q1', '2026.Q1']
        def dateFormat = new java.text.SimpleDateFormat('yyyy-MM-dd')
        String today = dateFormat.format(new Date())
        String releaseKey = quarterly ?: majorMinor
        String releaseLabel = quarterly ? "Liferay DXP ${quarterly}${quarterly in LTS ? ' LTS' : ''}" :
                "Liferay ${communityEdition ? 'Portal CE' : (majorMinor.startsWith('6.') ? 'Portal EE' : 'DXP')} ${majorMinor}${update != null ? ' (update ' + update + ')' : ''}"
        def dates = lifecycle[releaseKey]
        if (communityEdition) {
            println UASUtils.toCSVLine('compat_support_phase', 'Community Edition - no Liferay support',
                    "${releaseLabel}: Liferay Portal CE has community support only. Liferay DXP subscriptions include Premium Support, " +
                    "security fixes and upgrade help. The DXP equivalent of this version reaches end of life on " +
                    "${lifecycle[majorMinor]?.get(2) ?: 'n/a'}.")
        } else if (dates == null) {
            println UASUtils.toCSVLine('compat_support_phase', UNKNOWN, "${releaseLabel}: no service life dates known for this release")
        } else {
            String phase
            String note = ''
            if (today < dates[1]) {
                phase = 'Premium Support'
            } else if (today < dates[2]) {
                phase = 'Limited Support'
                note = ' Limited Support: existing fixes and upgrade help only, no new fixes (unless Extended Premium Support was purchased).'
            } else {
                phase = 'End of life'
                note = ' End of life: no Liferay support services (unless Extended Premium or Sustained Support was agreed). Upgrade to a supported release.'
            }
            if (releaseKey == '7.4' && update != 92 && today >= '2025-08-31') {
                phase = today < dates[2] ? 'Limited Support' : phase
                note = ' DXP 7.4 updates other than Update 92 stopped receiving hotfixes on 2025-08-31; only 7.4 Update 92 has Premium Support until 2027-09-01.' + note
            }
            long daysLeft = (dateFormat.parse(today < dates[1] ? dates[1] : dates[2]).time - dateFormat.parse(today).time).intdiv(86400000L)
            println UASUtils.toCSVLine('compat_support_phase', phase,
                    "${releaseLabel}: first ship date ${dates[0]}, end of Premium Support ${dates[1]}, end of life ${dates[2]}" +
                    (daysLeft > 0 ? " (${daysLeft} days until the end of ${today < dates[1] ? 'Premium Support' : 'life'})" : '') +
                    ". Quarterly Releases: LTS (2024.Q1, 2025.Q1, 2026.Q1) have 3 years of Premium Support and 2 years of Limited Support, " +
                    "other Quarterly Releases 1 year of Premium Support.${note}")
            if (phase != 'Premium Support') {
                issues << "Support: ${releaseLabel} is in ${phase}".toString()
            }
        }

        println UASUtils.toCSVLine('compat_target_release', TARGET,
                'The compat_* lines compare this installation with the Liferay DXP compatibility matrices of 2026.Q1 LTS and 2026.Q4. ' +
                '"certified" means certified for 2026.Q4; "deprecated" means deprecated in 2026.Q4, or still certified for 2026.Q1 LTS ' +
                'but no longer for 2026.Q4; "not certified" means it must change before or during the upgrade.')

        // ---- 2. JDK -------------------------------------------------------------------------------------------------
        try {
            def javaSpec = System.getProperty('java.specification.version', '')
            def javaMajor = javaSpec.startsWith('1.') ? javaSpec.substring(2) : javaSpec
            String state = javaMajor == '21' ? CERTIFIED : (javaMajor == '17' ? DEPRECATED : NOT_CERTIFIED)
            status('compat_jdk', 'JDK', state, "Java ${System.getProperty('java.version')} (${System.getProperty('java.vendor')})",
                    'Certified: JDK 21. JDK 17 is deprecated in 2026.Q1 LTS and no longer supported from 2026.Q4 (JDK 21 is required). ' +
                    'All Java TCK compliant builds of these versions are certified.')
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_jdk', '', "n/a - ${t}")
        }

        // ---- 3. Application server ----------------------------------------------------------------------------------
        try {
            def serverDetector = loadClass('com.liferay.portal.kernel.util.ServerDetector')
            String serverId = (serverDetector?.getServerId() ?: '').toString().toLowerCase()
            String detected = serverId ?: 'unknown'
            String state = UNKNOWN
            if (serverId.contains('tomcat')) {
                String tomcatVersion = ''
                try {
                    tomcatVersion = loadClass('org.apache.catalina.util.ServerInfo')?.getServerNumber() ?: ''
                } catch (Throwable ignored) {
                }
                if (!tomcatVersion) {
                    def notes = readFile(new File(System.getProperty('catalina.home', '.'), 'RELEASE-NOTES').path)
                    tomcatVersion = notes.find(/Apache Tomcat Version (\d+(?:\.\d+)*)/) { all, v -> v } ?: ''
                }
                detected = "Apache Tomcat ${tomcatVersion ?: '(version not detected)'}"
                state = tomcatVersion.startsWith('10.1') ? CERTIFIED : (tomcatVersion ? NOT_CERTIFIED : UNKNOWN)
            } else if (serverId.contains('wildfly') || serverId.contains('jboss')) {
                String jbossVersion = System.getProperty('jboss.product.version') ?: System.getProperty('jboss.version') ?: ''
                String product = System.getProperty('jboss.product.name') ?: (serverId.contains('wildfly') ? 'WildFly' : 'JBoss EAP')
                detected = "${product} ${jbossVersion ?: '(version not detected)'}"
                if (jbossVersion) {
                    state = (product.toLowerCase().contains('eap') && jbossVersion.startsWith('8.')) ||
                            (!product.toLowerCase().contains('eap') && jbossVersion.startsWith('30.')) ? CERTIFIED : NOT_CERTIFIED
                }
            } else if (serverId.contains('weblogic')) {
                String weblogicVersion = ''
                try {
                    weblogicVersion = loadClass('weblogic.version')?.getReleaseBuildVersion() ?: ''
                } catch (Throwable ignored) {
                }
                detected = "Oracle WebLogic ${weblogicVersion ?: '(version not detected)'}"
                state = weblogicVersion ? (weblogicVersion.startsWith('15.') ? CERTIFIED : NOT_CERTIFIED) : UNKNOWN
            } else if (serverId) {
                state = NOT_CERTIFIED
            }
            status('compat_app_server', 'Application server', state, detected,
                    'Certified: Apache Tomcat 10.1, JBoss EAP 8.x, WildFly 30, Oracle WebLogic 15c (Jakarta EE 10). ' +
                    'Tomcat 9, JBoss EAP 7.4, WildFly 26.1 and WebLogic 14c are not supported from 2025.Q3; WebSphere is not supported')
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_app_server', '', "n/a - ${t}")
        }

        // ---- 4. Database ----------------------------------------------------------------------------------------------
        try {
            def dataAccess = loadClass('com.liferay.portal.kernel.dao.jdbc.DataAccess')
            def connection = uasProtectConnection(dataAccess.getConnection())
            String product = ''
            String productVersion = ''
            int major = 0
            int minor = 0
            try {
                def metaData = connection.getMetaData()
                product = metaData.getDatabaseProductName() ?: ''
                productVersion = metaData.getDatabaseProductVersion() ?: ''
                major = metaData.getDatabaseMajorVersion()
                minor = metaData.getDatabaseMinorVersion()
            } finally {
                dataAccess.cleanUp(connection)
            }
            String name = product.toLowerCase()
            String jdbcUrl = prop('jdbc.default.url').toLowerCase()
            String detected = "${product} ${productVersion}".trim()
            String state = NOT_CERTIFIED
            if (jdbcUrl.contains('.rds.amazonaws.com') && jdbcUrl.contains('.cluster-')) {
                detected = "Amazon Aurora (${detected})"
                state = CERTIFIED
            } else if (productVersion.toLowerCase().contains('mariadb') || name.contains('mariadb')) {
                def m = (productVersion =~ /(?:5\.5\.5-)?(\d+)\.(\d+)/)
                String v = m.find() ? "${m.group(1)}.${m.group(2)}" : "${major}.${minor}"
                detected = "MariaDB ${v}"
                state = v == '11.8' ? CERTIFIED : ((v in ['10.2', '10.4', '10.6']) ? DEPRECATED : NOT_CERTIFIED)
            } else if (name.contains('mysql')) {
                String v = "${major}.${minor}"
                detected = "MySQL ${productVersion}"
                state = (v in ['8.0', '8.4', '9.7']) ? CERTIFIED : (v == '5.7' ? DEPRECATED : NOT_CERTIFIED)
            } else if (name.contains('postgresql')) {
                detected = "PostgreSQL ${productVersion}"
                state = (major in [15, 16, 17, 18]) ? CERTIFIED : ((major in [12, 13, 14]) ? DEPRECATED : NOT_CERTIFIED)
            } else if (name.contains('sql server')) {
                Map<Integer, String> releases = [11: '2012', 12: '2014', 13: '2016', 14: '2017', 15: '2019', 16: '2022', 17: '2025']
                detected = "SQL Server ${releases[major] ?: ''} (${productVersion})"
                state = (major in [16, 17]) ? CERTIFIED : ((major in [14, 15]) ? DEPRECATED : NOT_CERTIFIED)
            } else if (name.contains('oracle')) {
                // Oracle AI Database 26ai reports version 23.26 (23.x releases before 23.26 are 23ai)
                boolean oracle26 = major == 26 || (major == 23 && minor >= 26)
                detected = "Oracle Database ${major}.${minor}${oracle26 ? ' (26ai)' : ''}"
                state = (major == 19 || oracle26) ? CERTIFIED : NOT_CERTIFIED
            } else if (name.contains('db2')) {
                detected = "IBM DB2 ${major}.${minor}"
                state = (major == 11 && minor == 5) ? CERTIFIED : ((major == 11 && minor == 1) ? DEPRECATED : NOT_CERTIFIED)
            } else if (name.contains('hsql')) {
                detected = "HSQLDB ${productVersion} (embedded demo database)"
            }
            status('compat_database', 'Database', state, detected,
                    'Certified: Amazon Aurora, MySQL 8.0 / 8.4 / 9.7, MariaDB 11.8, PostgreSQL 15 - 18, Oracle 19c / 26ai, SQL Server 2022 / 2025, DB2 11.5. ' +
                    'Deprecated in 2026.Q4: MariaDB 10.6, PostgreSQL 14, SQL Server 2019. Certified for 2026.Q1 LTS only (deprecated, not supported ' +
                    'from 2026.Q4): MySQL 5.7, MariaDB 10.2 / 10.4, PostgreSQL 12 / 13, SQL Server 2017, DB2 11.1. HSQLDB is for demos only. ' +
                    'Oracle, SQL Server and DB2 require a DXP Enterprise subscription')
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_database', '', "n/a - ${t}")
        }

        // ---- 5. Operating system ------------------------------------------------------------------------------------
        try {
            String osName = System.getProperty('os.name', '')
            String osVersion = System.getProperty('os.version', '')
            String detected = "${osName} ${osVersion}"
            String state = NOT_CERTIFIED
            boolean liferayImage = new File('/usr/local/bin/liferay_entrypoint.sh').exists()
            if (osName.toLowerCase().contains('linux')) {
                def release = readFile('/etc/os-release')
                def value = { String key ->
                    def m = java.util.regex.Pattern.compile('(?m)^' + key + '="?([^"\\n]*)"?\\s*$').matcher(release)
                    m.find() ? m.group(1) : ''
                }
                String id = value('ID').toLowerCase()
                String versionId = value('VERSION_ID')
                String major = versionId.tokenize('.') ? versionId.tokenize('.')[0] : ''
                detected = value('PRETTY_NAME') ?: "${id} ${versionId}"
                Map<String, Map<String, List<String>>> matrix = [
                        alpine: [certified: ['3'], deprecated: []],
                        amzn  : [certified: ['2023'], deprecated: ['2']],
                        centos: [certified: [], deprecated: ['7', '8']],
                        debian: [certified: ['13'], deprecated: ['10', '11', '12']],
                        fedora: [certified: ['*'], deprecated: []],
                        ol    : [certified: ['8', '9', '10'], deprecated: ['7']],
                        rhel  : [certified: ['8', '9', '10'], deprecated: ['7']],
                        rocky : [certified: ['9'], deprecated: []],
                        sles  : [certified: ['15'], deprecated: ['12']],
                        ubuntu: [certified: ['22.04', '24.04', '26.04'], deprecated: ['18.04', '20.04']]]
                def entry = matrix[id]
                String key = id == 'ubuntu' ? versionId : major
                if (entry != null) {
                    state = (entry.certified.contains('*') || entry.certified.contains(key)) ? CERTIFIED :
                            (entry.deprecated.contains(key) ? DEPRECATED : NOT_CERTIFIED)
                }
                if (liferayImage) {
                    detected += ' (official Liferay Docker image)'
                    state = CERTIFIED
                }
            } else if (osName.toLowerCase().contains('windows')) {
                state = (osName =~ /Windows Server (2022|2025)/).find() ? CERTIFIED :
                        ((osName =~ /Windows Server (2016|2019)/).find() ? DEPRECATED : NOT_CERTIFIED)
            } else if (osName.toLowerCase().contains('aix')) {
                state = osVersion.startsWith('7.2') ? CERTIFIED : NOT_CERTIFIED
            } else if (osName.toLowerCase().contains('sunos')) {
                detected = "Oracle Solaris (SunOS ${osVersion})"
                state = osVersion.startsWith('5.11') ? CERTIFIED : NOT_CERTIFIED
            }
            status('compat_os', 'Operating system', state, detected,
                    'Certified: Alpine 3.x, Amazon Linux 2023, Debian 13, Fedora, IBM AIX 7.2, Oracle Linux 8 / 9 / 10, Oracle Solaris 11, ' +
                    'RHEL 8 / 9 / 10, Rocky Linux 9, SUSE 15, Ubuntu 22.04 / 24.04 / 26.04, Windows Server 2022 / 2025. Deprecated in 2026.Q4: ' +
                    'Amazon Linux 2, Debian 12, Windows Server 2016 / 2019. Certified for 2026.Q1 LTS only (deprecated, not supported from 2026.Q4): ' +
                    'CentOS 7 / 8, Debian 10 / 11, Oracle Linux 7, RHEL 7, SUSE 12, Ubuntu 18.04 / 20.04. Containers are fine when the components are certified')
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_os', '', "n/a - ${t}")
        }

        // ---- 6. Search engine ---------------------------------------------------------------------------------------
        try {
            String detected = majorMinor.startsWith('6.') ? 'Lucene / Solr (Liferay 6.x search)' : 'not detected'
            String state = majorMinor.startsWith('6.') ? NOT_CERTIFIED : UNKNOWN
            def bundleContext = null
            try {
                bundleContext = loadClass('com.liferay.portal.kernel.module.util.SystemBundleUtil')?.getBundleContext()
            } catch (Throwable ignored) {
            }
            def reference = bundleContext?.getServiceReference('com.liferay.portal.search.engine.SearchEngineInformation')
            if (reference != null) {
                def information = bundleContext.getService(reference)
                try {
                    String vendor = information.getVendorString() ?: ''
                    String nodes = ''
                    try {
                        nodes = information.getNodesString() ?: ''
                    } catch (Throwable ignored) {
                    }
                    String clientVersion = ''
                    try {
                        clientVersion = information.getClientVersionString() ?: ''
                    } catch (Throwable ignored) {
                    }
                    def nodeVersion = (nodes =~ /(\d+\.\d+\.\d+)/)
                    String serverVersion = nodeVersion.find() ? nodeVersion.group(1) : ''
                    String v = serverVersion ?: clientVersion
                    String lowerVendor = vendor.toLowerCase()
                    detected = "${vendor} ${serverVersion ? 'server ' + serverVersion : 'connector ' + clientVersion}".trim()
                    if (lowerVendor.contains('solr')) {
                        state = NOT_CERTIFIED
                    } else if (lowerVendor.contains('opensearch')) {
                        state = v.startsWith('2.19') ? CERTIFIED : NOT_CERTIFIED
                    } else if (v) {
                        state = (v.startsWith('8.19') || v.startsWith('9.5')) ? CERTIFIED : NOT_CERTIFIED
                    }
                    if (lowerVendor.contains('sidecar') || lowerVendor.contains('embedded')) {
                        detected += ' (sidecar / embedded: not for production)'
                        state = NOT_CERTIFIED
                    }
                } finally {
                    bundleContext.ungetService(reference)
                }
            }
            status('compat_search_engine', 'Search engine', state, detected,
                    'Certified: Elasticsearch 8.19.x and 9.5.x (through the bundled connector) and OpenSearch 2.19.x (connector on Liferay Marketplace). ' +
                    'Elasticsearch 7 reached end of life on 2026-01-15 and is not supported from 2026.Q1: upgrade the Elastic stack to 8.19 before upgrading Liferay. ' +
                    'Solr and the sidecar / embedded Elasticsearch are not supported for production')
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_search_engine', '', "n/a - ${t}")
        }

        // ---- 7. Rich text editor --------------------------------------------------------------------------------------
        try {
            String editor = prop('editor.wysiwyg.default') ?: 'ckeditor'
            String state = editor.toLowerCase().contains('ckeditor5') ? CERTIFIED : (editor.toLowerCase().startsWith('ckeditor') ? DEPRECATED : NOT_CERTIFIED)
            status('compat_wysiwyg_editor', 'Default rich text editor', state, "editor.wysiwyg.default=${editor}",
                    'CKEditor 4 is deprecated from 2026.Q3; CKEditor 5 is the supported editor. Other editors (TinyMCE, AlloyEditor) are no longer certified. ' +
                    'Custom CKEditor 4 plugins or configurations must be reviewed')
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_wysiwyg_editor', '', "n/a - ${t}")
        }

        // ---- 8. Breaking changes that can be detected -------------------------------------------------------------------
        def bundleContext = null
        try {
            bundleContext = loadClass('com.liferay.portal.kernel.module.util.SystemBundleUtil')?.getBundleContext()
        } catch (Throwable ignored) {
        }

        // 8a. Portal properties that moved to System / Instance Settings (2025.Q3, 2025.Q4)
        try {
            String liferayHome = prop('liferay.home')
            Map<String, String> moved = [
                    'dl.file.entry.raw.metadata.processor.excluded.mime.types': '2025.Q3: moved to Instance / System Settings, reconfigure it there',
                    'mail.session.mail'                                         : '2025.Q4: Server Administration > Mail moved to System Settings > Email > Mail Settings; settings stored in the database are migrated, portal properties must be checked']
            List<String> found = []
            def files = []
            if (liferayHome) {
                new File(liferayHome).listFiles()?.each { file ->
                    if (file.isFile() && file.name.startsWith('portal-') && file.name.endsWith('.properties')) {
                        files << file
                    }
                }
            }
            files.each { file ->
                file.eachLine { line ->
                    def key = line.trim().tokenize('=')[0]?.trim()
                    if (key && !key.startsWith('#')) {
                        moved.each { prefix, why ->
                            if (key.startsWith(prefix)) {
                                found << "${key} in ${file.name} (${why})".toString()
                            }
                        }
                    }
                }
            }
            System.getenv()?.keySet()?.each { name ->
                if (name.startsWith('LIFERAY_MAIL_PERIOD_SESSION_PERIOD_MAIL') || name.startsWith('LIFERAY_DL_PERIOD_FILE_PERIOD_ENTRY_PERIOD_RAW_PERIOD_METADATA')) {
                    found << "environment variable ${name}".toString()
                }
            }
            found = found.unique()
            println UASUtils.toCSVLine('compat_breaking_moved_properties_count', found.size(),
                    found ? "Portal properties that moved to System / Instance Settings in recent releases:\n${found.collect { " - ${it}" }.join('\n')}" :
                            "None of the known moved portal properties are set (checked portal-*.properties in liferay.home and LIFERAY_* environment variables)")
            if (found) {
                issues << "Breaking change: portal properties moved to System / Instance Settings (properties: ${found.size()})".toString()
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_moved_properties_count', '', "n/a - ${t}")
        }

        // 8b. Configurations removed or changed in 2026.Q1 (Data Cleanup / Removal, Amazon S3 store on AWS SDK 2) and
        //     2026.Q4 (Virtual Instance Migration, XML Sitemap regeneration schedule)
        try {
            if (bundleContext == null) {
                println UASUtils.toCSVLine('compat_breaking_configurations_count', '', 'n/a - OSGi configuration not available in this release')
            } else {
                List<String> found = []
                def reference = bundleContext.getServiceReference('org.osgi.service.cm.ConfigurationAdmin')
                if (reference != null) {
                    def configurationAdmin = bundleContext.getService(reference)
                    try {
                        ['com.liferay.data.cleanup.internal.configuration.DataCleanupConfiguration',
                         'com.liferay.data.cleanup.internal.configuration.DataRemovalConfiguration'].each { pid ->
                            if (configurationAdmin.listConfigurations("(service.pid=${pid})")) {
                                found << "${pid.tokenize('.').last()}: removed in 2026.Q1, the cleanup actions are now in Server Administration > Resources (System / Module Cleanup Actions)".toString()
                            }
                        }
                        // 2026.Q4: Virtual Instance Migration (Instance Copy / Export / Import) configurations no longer run (LPD-92622)
                        (configurationAdmin.listConfigurations('(|(service.pid=com.liferay.portal.instances.internal.configuration.*)(service.factoryPid=com.liferay.portal.instances.internal.configuration.*))') ?: []).each { configuration ->
                            def pid = configuration.factoryPid ?: configuration.pid
                            if (pid =~ /(Copy|Export|Import)PortalInstanceConfiguration/) {
                                found << "${pid.tokenize('.').last()}: from 2026.Q4 Virtual Instance Migration configurations (System Settings or osgi/configs) no longer start the operation and no error is logged; use the Virtual Instances page or /o/headless-portal-instances/v1.0/portal-instances".toString()
                            }
                        }
                        // 2026.Q4: XML Sitemap regeneration schedule removed (LPD-103660)
                        def sitemapSchedules = 0
                        (configurationAdmin.listConfigurations('(|(service.pid=com.liferay.site.internal.configuration.SitemapCompanyConfiguration*)(service.factoryPid=com.liferay.site.internal.configuration.SitemapCompanyConfiguration*))') ?: []).each { configuration ->
                            if (['xmlSitemapRegenerationFrequency', 'xmlSitemapRegenerationDayOfWeek', 'xmlSitemapRegenerationTime', 'xmlSitemapRegenerationTimeZoneId'].any {
                                configuration.properties?.get(it)?.toString()?.trim()
                            }) {
                                sitemapSchedules++
                            }
                        }
                        if (sitemapSchedules) {
                            found << "XML Sitemap regeneration schedule set (configurations: ${sitemapSchedules}): removed in 2026.Q4, saved Daily / Weekly schedules are ignored and Scheduled Cached regenerates changed sitemaps hourly; click Save and Generate after the upgrade".toString()
                        }
                        if (prop('dl.store.impl').contains('S3Store')) {
                            (configurationAdmin.listConfigurations('(service.pid=com.liferay.portal.store.s3.configuration.S3StoreConfiguration)') ?: []).each { configuration ->
                                def used = ['ntlmProxyDomain', 'ntlmProxyWorkstation', 'signerOverride', 'connectionProtocol'].findAll {
                                    configuration.properties?.get(it)?.toString()?.trim()
                                }
                                if (used) {
                                    found << "Amazon S3 store uses ${used.join(', ')}: from 2026.Q1 (AWS SDK for Java 2) these settings only apply to IBM S3; NTLM proxy authentication to AWS no longer works".toString()
                                }
                            }
                        }
                    } finally {
                        bundleContext.ungetService(reference)
                    }
                }
                println UASUtils.toCSVLine('compat_breaking_configurations_count', found.size(),
                        found ? found.collect { " - ${it}" }.join('\n') : 'No configurations affected by known breaking changes (2026.Q1: Data Cleanup / Data Removal, Amazon S3 store settings; 2026.Q4: Virtual Instance Migration, XML Sitemap regeneration schedule)')
                if (found) {
                    issues << "Breaking change: configurations removed or changed in 2026.Q1 / 2026.Q4 (items: ${found.size()})".toString()
                }
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_configurations_count', '', "n/a - ${t}")
        }

        // 8c. Portlet frameworks that need new versions from 2025.Q3 (Jakarta EE): PortletMVC4Spring, Liferay Faces (JSF)
        try {
            List<String> found = []
            if (bundleContext != null) {
                bundleContext.bundles.each { bundle ->
                    def name = bundle.symbolicName ?: ''
                    def imports = bundle.headers?.get('Import-Package')?.toString() ?: ''
                    // only modules and WARs deployed by the customer (not the libraries shipped with Liferay)
                    def location = (bundle.location ?: '').toLowerCase()
                    if (!(location.contains('/osgi/modules/') || location.contains('/osgi/war/') || location.startsWith('webbundle:') ||
                            location.contains('/deploy/'))) {
                        return
                    }
                    def frameworks = []
                    if (imports.contains('com.liferay.portletmvc4spring') || imports.contains('org.springframework.web.portlet')) {
                        frameworks << 'PortletMVC4Spring / Spring Portlet MVC'
                    }
                    if (imports.contains('javax.faces') || imports.contains('com.liferay.faces')) {
                        frameworks << 'Liferay Faces (JSF)'
                    }
                    if (frameworks) {
                        found << "${name} ${bundle.version}: ${frameworks.join(', ')}".toString()
                    }
                }
            } else {
                // Liferay 6.x: look at the libraries of the deployed web applications
                def webapps = new File(System.getProperty('catalina.base', System.getProperty('catalina.home', '.')), 'webapps')
                webapps.listFiles()?.each { app ->
                    def libs = new File(app, 'WEB-INF/lib').list() ?: []
                    def frameworks = []
                    if (libs.any { it.contains('portletmvc4spring') || it.contains('spring-webmvc-portlet') }) {
                        frameworks << 'Spring Portlet MVC'
                    }
                    if (libs.any { it.contains('liferay-faces') || it.contains('jsf-api') || it.contains('javax.faces') }) {
                        frameworks << 'Liferay Faces (JSF)'
                    }
                    if (frameworks) {
                        found << "${app.name}: ${frameworks.join(', ')}".toString()
                    }
                }
            }
            println UASUtils.toCSVLine('compat_breaking_portlet_frameworks_count', found.size(),
                    (found ? "Custom portlets built with frameworks that need a Jakarta EE version from 2025.Q3 (PortletMVC4Spring 6.x, new Liferay Faces release):\n" +
                            found.collect { " - ${it}" }.join('\n') : 'No PortletMVC4Spring / Spring Portlet MVC or Liferay Faces (JSF) portlets found'))
            if (found) {
                issues << "Breaking change: PortletMVC4Spring / JSF portlets that need a Jakarta EE version (portlets: ${found.size()})".toString()
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_portlet_frameworks_count', '', "n/a - ${t}")
        }

        // 2026.Q4 breaking changes (8d to 8j). Source: the public 2026.Q4 breaking changes page on learn.liferay.com.
        boolean beforeQ4 = !quarterly || quarterly < '2026.Q4'
        String home = prop('liferay.home')
        // Loads a class from portal-kernel or from an active module (null when not available, e.g. on Liferay 6.x)
        def loadModuleClass = { String className ->
            def clazz = loadClass(className)
            if (clazz != null || bundleContext == null) {
                return clazz
            }
            def nameParts = className.tokenize('.')
            def appPrefix = nameParts.size() > 3 ? nameParts[0..3].join('.') : className
            for (bundle in bundleContext.bundles.findAll { it.state == 32 && it.symbolicName && it.symbolicName.startsWith(appPrefix) }) {
                try {
                    return bundle.loadClass(className)
                } catch (Throwable ignored) {
                }
            }
            return null
        }
        // Modules and WARs deployed by the customer (not the ones shipped with Liferay)
        def isCustomerBundle = { bundle ->
            def location = (bundle.location ?: '').toLowerCase()
            return location.contains('/osgi/modules/') || location.contains('/osgi/war/') || location.startsWith('webbundle:') || location.contains('/deploy/')
        }

        // 8d. Cluster Link on JGroups 5.5 (2026.Q4): no rolling upgrade, MD5 stacks removed, custom stack attributes removed
        try {
            if (prop('cluster.link.enabled') != 'true') {
                println UASUtils.toCSVLine('compat_breaking_cluster_count', 0, 'Cluster Link is not enabled (cluster.link.enabled): the 2026.Q4 JGroups 5.5 changes do not apply')
            } else {
                List<String> found = []
                if (beforeQ4) {
                    found << "Cluster Link is enabled on ${releaseLabel}: from 2026.Q4 (JGroups 5.5) nodes of 2026.Q3 or earlier cannot share a cluster with 2026.Q4 nodes; upgrade with every node shut down or with a Blue-Green deployment, not a rolling restart".toString()
                }
                Map<String, String> channelProperties = [:]
                try {
                    propsUtil.getProperties('cluster.link.channel.properties.', false).each { key, value ->
                        channelProperties[key.toString()] = value?.toString()?.trim() ?: ''
                    }
                } catch (Throwable ignored) {
                }
                ['cluster.link.channel.properties.control', 'cluster.link.channel.properties.transport.0'].each { key ->
                    if (!channelProperties.containsKey(key) && prop(key)) {
                        channelProperties[key] = prop(key).trim()
                    }
                }
                // Only properties set by the customer: with the default value 2026.Q4 switches to the new default stacks
                Set<String> explicitKeys = [] as Set
                if (home) {
                    (new File(home).listFiles() ?: []).findAll { it.isFile() && it.name.startsWith('portal-') && it.name.endsWith('.properties') }.each { file ->
                        file.eachLine { line ->
                            def key = line.trim().tokenize('=')[0]?.trim()
                            if (key?.startsWith('cluster.link.channel.properties.')) {
                                explicitKeys << key
                            }
                        }
                    }
                }
                System.getenv()?.keySet()?.findAll { it.startsWith('LIFERAY_CLUSTER_PERIOD_LINK_PERIOD_CHANNEL_PERIOD_PROPERTIES_PERIOD_') }?.each { name ->
                    explicitKeys << name.substring('LIFERAY_'.length()).toLowerCase().replace('_period_', '.')
                }
                channelProperties.each { key, value ->
                    if (value.contains('/md5/') && explicitKeys.contains(key)) {
                        found << "${key}=${value}: the jgroups/secure/md5/* stacks are removed in 2026.Q4; remove the property (default jgroups/secure/sym_encrypt/*), use jgroups/secure/x509/* or your own stack".toString()
                    }
                    // Custom stacks: files on the file system or outside the Liferay JARs (the stacks shipped with Liferay are replaced in 2026.Q4)
                    String text = ''
                    String where = ''
                    try {
                        if (value.startsWith('<')) {
                            text = value
                            where = key
                        } else if (value) {
                            def file = new File(value)
                            if (!file.isAbsolute() && home) {
                                file = new File(home, value)
                            }
                            if (file.isFile()) {
                                text = file.getText('UTF-8')
                                where = file.path
                            } else {
                                def url = loadClass('com.liferay.portal.kernel.util.PortalClassLoaderUtil')?.getClassLoader()?.getResource(value)
                                if (url != null && url.protocol == 'file') {
                                    text = url.getText('UTF-8')
                                    where = url.path
                                }
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    if (text) {
                        def problems = []
                        if (text.contains('stability_delay')) {
                            problems << 'pbcast.STABLE stability_delay (removed)'
                        }
                        if (text.contains('view_bundling')) {
                            problems << 'pbcast.GMS view_bundling (removed)'
                        }
                        if (text.contains('S3_PING')) {
                            problems << 'S3_PING (no S3 discovery in JGroups 5.5, use JDBC_PING)'
                        }
                        def auth = text =~ /(?s)<AUTH\b([^>]*)>/
                        while (auth.find()) {
                            def names = (auth.group(1) =~ /([\w.]+)\s*=/).collect { it[1] }
                            if (names.any { it != 'auth_class' && !it.startsWith('auth_token.') }) {
                                problems << 'AUTH token attributes without the auth_token. prefix'
                                break
                            }
                        }
                        if (problems) {
                            found << "${key} uses a custom stack (${where}): ${problems.join('; ')}. A stack with removed attributes fails at startup with JGRP000001: configuration error".toString()
                        }
                    }
                }
                println UASUtils.toCSVLine('compat_breaking_cluster_count', found.size(),
                        found ? "Cluster Link changes in 2026.Q4 (JGroups 4.1 to 5.5):\n${found.collect { " - ${it}" }.join('\n')}" :
                                "Cluster Link is enabled; no MD5 stacks and no custom stack settings removed in JGroups 5.5 found (checked ${channelProperties.size()} cluster.link.channel.properties.* values)")
                if (found) {
                    issues << "Breaking change: Cluster Link on JGroups 5.5 in 2026.Q4 (items to review: ${found.size()})".toString()
                }
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_cluster_count', '', "n/a - ${t}")
        }

        // 8e. Fragments with self-closing non-void HTML tags (jsoup 1.23 in 2026.Q4 and 2026.Q3.2): <div ... /> no longer
        //     closes the element, so the markup after it ends up inside it, without any error
        try {
            def entryClass = loadModuleClass('com.liferay.fragment.service.FragmentEntryLocalServiceUtil')
            def linkClass = loadModuleClass('com.liferay.fragment.service.FragmentEntryLinkLocalServiceUtil')
            if (entryClass == null || linkClass == null) {
                println UASUtils.toCSVLine('compat_breaking_fragments_count', '', 'n/a - fragments not available in this release')
            } else {
                Set<String> nonVoid = ('a abbr address article aside audio b bdi bdo blockquote body button canvas caption cite code colgroup data datalist dd ' +
                        'del details dfn dialog div dl dt em fieldset figcaption figure footer form h1 h2 h3 h4 h5 h6 head header hgroup html i iframe ins kbd ' +
                        'label legend li main map mark menu meter nav noscript object ol optgroup option output p picture pre progress q rp rt ruby s samp ' +
                        'script search section select slot small span strong style sub summary sup table tbody td template textarea tfoot th thead time ' +
                        'title tr u ul var video').tokenize(' ') as Set
                // Only fragments that Liferay processes: editable elements, drop zones, widgets, background images, styles
                def markers = ['lfr-editable', 'lfr-drop-zone', 'lfr-widget', 'data-lfr-background-image', 'data-lfr-styles']
                def findTags = { String html ->
                    if (!html || !markers.any { html.contains(it) }) {
                        return []
                    }
                    def cleaned = html.replaceAll(/(?s)<!--.*?-->/, '').replaceAll(/(?is)<svg\b.*?<\/svg\s*>/, '').replaceAll(/(?is)<math\b.*?<\/math\s*>/, '')
                    def tags = []
                    def matcher = cleaned =~ /<([A-Za-z][A-Za-z0-9]*)(\s[^<>]*)?\/\s*>/
                    while (matcher.find()) {
                        if (nonVoid.contains(matcher.group(1).toLowerCase())) {
                            tags << matcher.group(0).replaceAll(/\s+/, ' ')
                        }
                    }
                    return tags
                }
                long deadline = System.currentTimeMillis() + 60000L
                boolean truncated = false
                def scan = { clazz, String primaryKey, Closure handle ->
                    def query = { ->
                        def dynamicQuery = clazz.dynamicQuery()
                        dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.like('html', '%/>%'))
                        return dynamicQuery
                    }
                    long total = clazz.dynamicQueryCount(query())
                    for (int start = 0; start < total; start += 500) {
                        if (System.currentTimeMillis() > deadline) {
                            truncated = true
                            break
                        }
                        def dynamicQuery = query()
                        dynamicQuery.addOrder(com.liferay.portal.kernel.dao.orm.OrderFactoryUtil.asc(primaryKey))
                        clazz.dynamicQuery(dynamicQuery, start, start + 500).each { handle(it) }
                    }
                }
                Map<String, String> library = [:]
                List<String> libraryExamples = []
                scan(entryClass, 'fragmentEntryId') { entry ->
                    def tags = findTags(entry.html)
                    if (tags) {
                        String id = "${entry.groupId}/${entry.fragmentEntryKey}".toString()
                        if (!library.containsKey(id)) {
                            library[id] = entry.name
                            if (libraryExamples.size() < 10) {
                                libraryExamples << "   ${entry.name} (key ${entry.fragmentEntryKey}, group ${entry.groupId}): ${(tags as List).subList(0, Math.min(3, tags.size())).join(' ')}".toString()
                            }
                        }
                    }
                }
                int pageFragments = 0
                Set<Long> plids = [] as Set
                List<String> pageExamples = []
                scan(linkClass, 'fragmentEntryLinkId') { link ->
                    def tags = findTags(link.html)
                    if (tags) {
                        pageFragments++
                        plids << link.plid
                        if (pageExamples.size() < 10) {
                            pageExamples << "   page plid ${link.plid}, group ${link.groupId}, fragment entry link ${link.fragmentEntryLinkId}: ${(tags as List).subList(0, Math.min(3, tags.size())).join(' ')}".toString()
                        }
                    }
                }
                int count = library.size() + pageFragments
                println UASUtils.toCSVLine('compat_breaking_fragments_count', count,
                        (count ? "Fragments with self-closing non-void HTML tags such as <div ... />: from 2026.Q4 (jsoup 1.23, also 2026.Q3.2) " +
                                "such a tag no longer closes the element, so the markup after it nests inside it, without any error. " +
                                "Change each one to an open and close pair (<div ...></div>); void elements, SVG and MathML are not affected.\n" +
                                " - fragments in the library: ${library.size()}\n${libraryExamples.join('\n')}${libraryExamples ? '\n' : ''}" +
                                " - fragments on pages: ${pageFragments} (pages or page drafts: ${plids.size()})\n${pageExamples.join('\n')}" :
                                'No fragments with self-closing non-void HTML tags (<div ... />) found') +
                                (truncated ? '\nStopped after 60 seconds: the counts are a minimum.' : ''))
                if (count) {
                    issues << "Breaking change: fragments with self-closing tags, jsoup 1.23 in 2026.Q4 (fragments: ${count})".toString()
                }
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_fragments_count', '', "n/a - ${t}")
        }

        // 8f. Control Panel Configuration category removed (2026.Q4): split into System and a new Instance category
        try {
            if (bundleContext == null) {
                println UASUtils.toCSVLine('compat_breaking_control_panel_count', '', 'n/a - OSGi modules not available in this release')
            } else {
                List<String> found = []
                try {
                    def objectDefinitionClass = loadModuleClass('com.liferay.object.service.ObjectDefinitionLocalServiceUtil')
                    objectDefinitionClass?.getObjectDefinitions(-1, -1)?.findAll { it.panelCategoryKey == 'control_panel.configuration' }?.each {
                        found << "object definition ${it.name} (company ${it.companyId}): panelCategoryKey control_panel.configuration".toString()
                    }
                } catch (Throwable ignored) {
                }
                byte[] needle = 'control_panel.configuration'.getBytes('UTF-8')
                def containsNeedle = { byte[] bytes ->
                    outer:
                    for (int i = 0; i <= bytes.length - needle.length; i++) {
                        for (int j = 0; j < needle.length; j++) {
                            if (bytes[i + j] != needle[j]) {
                                continue outer
                            }
                        }
                        return true
                    }
                    return false
                }
                def directories = [prop('module.framework.modules.dir') ?: "${home}/osgi/modules", prop('module.framework.war.dir') ?: "${home}/osgi/war"]
                directories.collect { new File(it as String) }.findAll { it.isDirectory() }.each { directory ->
                    (directory.listFiles() ?: []).findAll { it.name.endsWith('.jar') || it.name.endsWith('.war') }.each { File artifact ->
                        def zip = null
                        try {
                            zip = new java.util.zip.ZipFile(artifact)
                            def where = [] as Set
                            zip.entries().each { entry ->
                                def name = entry.name
                                if (entry.isDirectory() || entry.size > 5000000 || name.contains('/lib/') || name.contains('node_modules/')) {
                                    return
                                }
                                if (name.endsWith('liferay-portlet.xml')) {
                                    if (zip.getInputStream(entry).getText('UTF-8') =~ /<control-panel-entry-category>\s*configuration\s*<\/control-panel-entry-category>/) {
                                        where << "${name} (control-panel-entry-category configuration, update by hand)".toString()
                                    }
                                } else if (['.class', '.json', '.jsp', '.jspf', '.properties', '.xml'].any { name.endsWith(it) }) {
                                    if (containsNeedle(zip.getInputStream(entry).bytes)) {
                                        where << (name.endsWith('.class') ? 'Java classes' : name)
                                    }
                                }
                            }
                            if (where) {
                                found << "${artifact.name}: ${(where as List).subList(0, Math.min(5, where.size())).join(', ')}".toString()
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            try {
                                zip?.close()
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }
                println UASUtils.toCSVLine('compat_breaking_control_panel_count', found.size(),
                        found ? "Custom code and object definitions in the Control Panel Configuration category, which is removed in 2026.Q4 " +
                                "(split into System and a new Instance category): these entries no longer appear. Use the Instance or System key " +
                                "(control_panel.object in object JSON); the Workspace task upgradeSourceCode updates Java, JSP and JSON, " +
                                "liferay-portlet.xml must be updated by hand.\n${found.collect { " - ${it}" }.join('\n')}" :
                                'No custom modules, WARs or object definitions in the Control Panel Configuration category (removed in 2026.Q4)')
                if (found) {
                    issues << "Breaking change: Control Panel Configuration category removed in 2026.Q4 (items: ${found.size()})".toString()
                }
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_control_panel_count', '', "n/a - ${t}")
        }

        // 8g. Libraries that changed in 2026.Q4, imported by custom modules (jsoup 1.23, PDFBox 3, JempBox, RawMetadataProcessor,
        //     Log4j plugins, JGroups 5)
        try {
            if (bundleContext == null) {
                println UASUtils.toCSVLine('compat_breaking_custom_libraries_count', '', 'n/a - OSGi modules not available in this release')
            } else {
                Map<String, String> libraries = [
                        'org.jsoup'                                    : 'jsoup 1.23 (also 2026.Q3.2): e.g. org.jsoup.UncheckedIOException, Document.normalise() removed',
                        'org.apache.pdfbox'                            : 'PDFBox 3.0 (also 2026.Q3.3): e.g. Loader.loadPDF replaces PDDocument.load',
                        'org.apache.jempbox'                           : 'JempBox removed (also 2026.Q3.3)',
                        'com.liferay.portal.kernel.metadata'           : 'RawMetadataProcessor changed: getRawMetadata replaces getRawMetadataMap, RawMetadataProcessorUtil removed',
                        'org.apache.logging.log4j.core.config.plugins' : 'custom Log4j plugin: Log4j 2.25+ rejects @PluginBuilderAttribute fields without a public setter at compile time (compiled plugins still work)',
                        'org.jgroups'                                  : 'JGroups 5.5: JGroups 4 APIs changed']
                List<String> found = []
                bundleContext.bundles.findAll { isCustomerBundle(it) }.each { bundle ->
                    def imports = bundle.headers?.get('Import-Package')?.toString() ?: ''
                    def used = libraries.findAll { pkg, why -> imports =~ ('(?<![\\w.])' + java.util.regex.Pattern.quote(pkg) + '(?=[.;,]|$)') }
                    if (used) {
                        found << "${bundle.symbolicName} ${bundle.version}: ${used.values().join('; ')}".toString()
                    }
                }
                println UASUtils.toCSVLine('compat_breaking_custom_libraries_count', found.size(),
                        found ? "Custom modules that import libraries or APIs changed in 2026.Q4: recompile and test them against 2026.Q4.\n${found.collect { " - ${it}" }.join('\n')}" :
                                'No custom modules import jsoup, PDFBox, JempBox, RawMetadataProcessor, Log4j plugin or JGroups packages (changed in 2026.Q4)')
                if (found) {
                    issues << "Breaking change: libraries changed in 2026.Q4 used by custom modules (modules: ${found.size()})".toString()
                }
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_custom_libraries_count', '', "n/a - ${t}")
        }

        // 8h. Log4j 2.26 (2026.Q4): %ex{ansi} / %throwable{ansi} no longer apply, LevelRangeFilter defaults changed
        try {
            List<String> found = []
            List<String> checked = []
            def check = { String where, String text ->
                if (!text.contains('<Configuration') && !text.contains('<configuration')) {
                    return // Log4j 1 configuration (older releases)
                }
                checked << where
                if (text.contains('{ansi}')) {
                    found << "${where}: %ex{ansi} / %throwable{ansi} no longer apply ANSI colours, remove {ansi}".toString()
                }
                def filters = text =~ /(?s)<LevelRangeFilter\b([^>]*)>/
                while (filters.find()) {
                    def attributes = filters.group(1).toLowerCase()
                    if (!attributes.contains('minlevel') || !attributes.contains('maxlevel')) {
                        found << "${where}: LevelRangeFilter without both minLevel and maxLevel (defaults are now minLevel OFF and maxLevel ALL), set both".toString()
                        break
                    }
                }
            }
            try {
                loadClass('com.liferay.portal.kernel.util.PortalClassLoaderUtil')?.getClassLoader()?.getResources('META-INF/portal-log4j-ext.xml')?.each { url ->
                    check(url.toString().replaceFirst(/^file:/, ''), url.getText('UTF-8'))
                }
            } catch (Throwable ignored) {
            }
            if (home) {
                (new File(home, 'osgi/log4j').listFiles() ?: []).findAll { it.name.endsWith('.xml') }.each { check(it.path, it.getText('UTF-8')) }
            }
            println UASUtils.toCSVLine('compat_breaking_logging_count', found.size(),
                    (found ? "Custom Log4j configuration affected by Log4j 2.26 (2026.Q4):\n${found.collect { " - ${it}" }.join('\n')}" :
                            "No custom Log4j 2 configuration affected by Log4j 2.26 (2026.Q4) found (checked: ${checked ? checked.join(', ') : 'no META-INF/portal-log4j-ext.xml or osgi/log4j files'})") +
                            '\nNote: from 2026.Q4 stack traces in the log files are formatted differently (no [jar:version] suffixes); update log-parsing rules.')
            if (found) {
                issues << "Breaking change: Log4j 2.26 in 2026.Q4, custom Log4j configuration (items: ${found.size()})".toString()
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_logging_count', '', "n/a - ${t}")
        }

        // 8i. Beta features enabled in 2026.Q3 whose 2026.Q4 changes are not backward compatible
        try {
            Map<String, String> betaFeatures = [
                    'LPD-85746': 'Segments: the segment criteria key is replaced by batch_segments and real_time_segments with no upgrade (replace each segment rule); the audiences cookie no longer holds matched audiences and getPriority() is removed',
                    'LPD-58677': 'CMP: project and task descriptions are rich text; /o/cmp/projects and /o/cmp/tasks return HTML (new descriptionRawText) and description can no longer be used in filter / sort',
                    'LPD-63311': 'MCP server: profile tools moved to /o/mcp/server-profile-tools; profiles need profileStatus (inactive by default, requests to inactive profiles return 404)']
            if (!beforeQ4) {
                println UASUtils.toCSVLine('compat_breaking_beta_features_count', 0, "Running ${quarterly}: the 2026.Q4 changes of the Segments, CMP and MCP beta features already apply")
            } else {
                List<String> found = []
                def manager = null
                def reference = bundleContext?.getServiceReference('com.liferay.portal.kernel.feature.flag.FeatureFlagManager')
                try {
                    manager = reference != null ? bundleContext.getService(reference) : null
                    betaFeatures.each { key, why ->
                        def where = []
                        if (prop("feature.flag.${key}".toString()) == 'true') {
                            where << "portal property feature.flag.${key}"
                        } else if (manager != null) {
                            com.liferay.portal.kernel.service.CompanyLocalServiceUtil.getCompanies().each { company ->
                                try {
                                    if (manager.isEnabled(company.companyId, key)) {
                                        where << company.webId
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                        if (where) {
                            found << "${key} (${where.join(', ')}): ${why}".toString()
                        }
                    }
                } finally {
                    if (manager != null) {
                        bundleContext.ungetService(reference)
                    }
                }
                println UASUtils.toCSVLine('compat_breaking_beta_features_count', found.size(),
                        found ? "Beta features that are enabled and change in 2026.Q4 in ways that are not backward compatible:\n${found.collect { " - ${it}" }.join('\n')}" :
                                'The Segments (LPD-85746), CMP (LPD-58677) and MCP server (LPD-63311) beta features are not enabled')
                if (found) {
                    issues << "Breaking change: enabled beta features that change in 2026.Q4 (features: ${found.size()})".toString()
                }
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_beta_features_count', '', "n/a - ${t}")
        }

        // 8j. Commerce order rules limited to product IDs (2026.Q4: the key products-limit-field-product-ids becomes
        //     products-limit-field-product-external-reference-codes; the old key matches no products)
        try {
            def orderRuleClass = loadModuleClass('com.liferay.commerce.order.rule.service.COREntryLocalServiceUtil')
            if (orderRuleClass == null) {
                println UASUtils.toCSVLine('compat_breaking_commerce_rules_count', '', 'n/a - Commerce order rules not available in this release')
            } else {
                def dynamicQuery = orderRuleClass.dynamicQuery()
                dynamicQuery.add(com.liferay.portal.kernel.dao.orm.RestrictionsFactoryUtil.like('typeSettings', '%products-limit-field-product-ids%'))
                def rules = orderRuleClass.dynamicQuery(dynamicQuery, 0, 20)
                long count = orderRuleClass.dynamicQueryCount(dynamicQuery)
                println UASUtils.toCSVLine('compat_breaking_commerce_rules_count', count,
                        count ? "Commerce order rules limited to product IDs (products-limit-field-product-ids): from 2026.Q4 the key is " +
                                "products-limit-field-product-external-reference-codes and the old key matches no products; update each rule " +
                                "(also the /order-rules API clients).\n${rules.collect { " - ${it.name} (id ${it.COREntryId})" }.join('\n')}" :
                                'No Commerce order rules use products-limit-field-product-ids (changed in 2026.Q4)')
                if (count) {
                    issues << "Breaking change: Commerce order rules limited to product IDs, changed in 2026.Q4 (rules: ${count})".toString()
                }
            }
        } catch (Throwable t) {
            println UASUtils.toCSVLine('compat_breaking_commerce_rules_count', '', "n/a - ${t}")
        }

        // ---- 9. Summary -------------------------------------------------------------------------------------------------
        println UASUtils.toCSVLine('compat_issues_count', issues.size(),
                issues ? "Items to address for an upgrade to ${TARGET}:\n${issues.collect { " - ${it}" }.join('\n')}" :
                        "No support lifecycle or compatibility issues found for ${TARGET}")
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '1_compatibility.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')

        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__1_compatibility_groovy()
// END included '1_compatibility.groovy'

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

// BEGIN included '_uas_large_installations.groovy'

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

// BEGIN included 'ce_edition.groovy' (Liferay Portal Community Edition only)
// Only uses APIs available from Liferay Portal 6.1 to 7.4, and only reads data.

// Wrapper function for 'ce_edition.groovy'
def invoke__ce_edition_groovy(Map<String, Object> uasContext) {

    try {
        def ceTarget = uasContext['ceTargetVersion'] as String
        def ceScript = uasContext['ceScriptFileName'] as String
        def releaseInfo = com.liferay.portal.kernel.util.ReleaseInfo.getReleaseInfo()
        def version = com.liferay.portal.kernel.util.ReleaseInfo.getVersion()

        def isCE = (releaseInfo =~ /Community Edition|\bCE\b/).find()
        def gaMatcher = (releaseInfo =~ /\bGA(\d+)\b/)
        def ga = gaMatcher.find() ? gaMatcher.group(1) : ''
        def versionParts = version.tokenize('.')
        def runningMajorMinor = versionParts.size() >= 2 ? versionParts[0] + '.' + versionParts[1] : version
        def versionMatch = (runningMajorMinor == ceTarget)

        // Edition
        println UASUtils.toCSVLine('ce_edition_detected', isCE ? 'CE' : 'not CE',
                isCE ? "Liferay Portal Community Edition: ${releaseInfo}" :
                        "WARNING: this is not a Community Edition installation (${releaseInfo}); use the EE / DXP script for this version instead")

        // Is this the right CE script?
        def matchComment = (versionMatch && isCE) ?
                "Script '${ceScript}' targets Liferay Portal CE ${ceTarget}, running ${version}${ga ? ' GA' + ga : ''}" :
                "WARNING: script '${ceScript}' targets Liferay Portal CE ${ceTarget} but the running version is ${releaseInfo}; use ce_${runningMajorMinor.replace('.', '_')}/ce_${runningMajorMinor.replace('.', '_')}-all.groovy"
        println UASUtils.toCSVLine('ce_target_version', ceTarget, matchComment)
        println UASUtils.toCSVLine('ce_target_match', versionMatch && isCE, (versionMatch && isCE) ? 'OK' : matchComment)

        // GA level
        // Some releases (e.g. 6.1.2) do not print the GA in the release info: up to 7.3, CE x.y.z is GA(z + 1)
        def gaComment = "Liferay Portal CE ${version} GA${ga}"
        if (!ga && versionParts.size() >= 3 && versionParts[2].isInteger() && ceTarget != '7.4') {
            ga = (versionParts[2].toInteger() + 1).toString()
            gaComment = "Liferay Portal CE ${version} GA${ga} (derived from the version number)"
        }
        println UASUtils.toCSVLine('ce_ga_level', ga, ga ? gaComment : 'GA level not found in the release info')

        // Commercial (EE / DXP) equivalent of the running CE version
        def commercialEquivalent
        def commercialComment
        if (ceTarget.startsWith('6.')) {
            commercialEquivalent = "Liferay Portal EE ${ceTarget}"
            commercialComment = "CE ${ceTarget} GA${ga} corresponds to Liferay Portal EE ${ceTarget}"
        } else if (ceTarget == '7.4') {
            commercialEquivalent = ga ? "Liferay DXP 7.4 Update ${ga}" : 'Liferay DXP 7.4'
            commercialComment = "CE 7.4 GA${ga} is built from the same code base as Liferay DXP 7.4 Update ${ga}. DXP continues with Quarterly Releases (2023.Q3+)."
        } else {
            commercialEquivalent = "Liferay DXP ${ceTarget}"
            commercialComment = "CE ${ceTarget} GA${ga} corresponds to Liferay DXP ${ceTarget}"
        }
        println UASUtils.toCSVLine('ce_commercial_equivalent', commercialEquivalent, commercialComment)

        // Health check flags: things Liferay typically looks at when validating a CE to DXP move
        def flags = []

        def connection = null
        try {
            connection = uasProtectConnection(com.liferay.portal.kernel.dao.jdbc.DataAccess.getConnection())
            def dbProduct = connection.getMetaData().getDatabaseProductName()
            if (dbProduct =~ /(?i)hsql/) {
                flags << "Database is Hypersonic (HSQL): not supported for production; migrate to a supported database before upgrading"
            }
        } catch (Throwable t) {
            flags << "Unable to read the database type: ${t}"
        } finally {
            try {
                com.liferay.portal.kernel.dao.jdbc.DataAccess.cleanUp(connection)
            } catch (Throwable ignored) {
            }
        }

        def javaSpec = System.getProperty('java.specification.version', '')
        def javaMajor = javaSpec.startsWith('1.') ? javaSpec.substring(2) : javaSpec
        if (javaMajor.isInteger() && javaMajor.toInteger() < 11) {
            flags << "Java ${System.getProperty('java.version')}: current Liferay DXP releases require Java 17 or 21"
        }

        def clusterEnabled = com.liferay.portal.kernel.util.PropsUtil.get('cluster.link.enabled')
        if (clusterEnabled != 'true') {
            flags << "Clustering is not enabled (cluster.link.enabled=${clusterEnabled}): single node installation"
        }

        if (ceTarget.startsWith('6.')) {
            flags << "Liferay Portal ${ceTarget}: plugins (portlets, hooks, themes, ext) need to be migrated to the OSGi / modular architecture of Liferay DXP 7.x+"
        }

        println UASUtils.toCSVLine('ce_health_flags_count', flags.size(),
                "Items for the Liferay health check (see also infra_database, infra_jvm and infra_search):\n${flags.collect { " - ${it}" }.join('\n')}")
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script 'ce_edition.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')

        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__ce_edition_groovy()
// END included 'ce_edition.groovy'

// invoke the topic scripts' wrapper functions                         
import groovy.time.TimeCategory 
import groovy.time.TimeDuration
// BEGIN report run (in the background, see UAS_WAIT_SECONDS)
def uasRunReport = {
uasInitPrivacy(UAS_MASK_PRIVATE_DATA)

def uasContext = [
        debug: false,
        // The release this script was built for
        targetRelease: '7.4',
        targetReleaseLts: false,
        targetScriptFileName: 'ce_7_4-all.groovy'
]

def uasSectionTimings = [:]

uasTimed(uasSectionTimings, '1_infra') { invoke__1_infra_groovy(uasContext) }
uasTimed(uasSectionTimings, 'ce_edition') { invoke__ce_edition_groovy(uasContext + [ceTargetVersion: '7.4', ceScriptFileName: 'ce_7_4-all.groovy']) }
uasTimed(uasSectionTimings, '1_hosting') { invoke__1_hosting_groovy(uasContext) }
uasTimed(uasSectionTimings, '1_compatibility') { invoke__1_compatibility_groovy(uasContext) }
uasTimed(uasSectionTimings, '2_data') { invoke__2_data_groovy(uasContext) }
uasTimed(uasSectionTimings, '3_database_info') { invoke__3_database_info_groovy(uasContext) }
uasTimed(uasSectionTimings, '4_custom_code') { invoke__4_custom_code_groovy(uasContext) }
uasTimed(uasSectionTimings, '5_new_items') { invoke__5_new_items_groovy(uasContext) }
uasTimed(uasSectionTimings, '6_deprecations') { invoke__6_deprecations_groovy(uasContext) }
uasTimed(uasSectionTimings, '7_additional_info') { invoke__7_additional_info_groovy(uasContext) }
// BEGIN common/_combined-footer.groovy


// 'Map uasMetadata' should have been defined in _combined-header.groovy
uasMetadata['endDate'] = new Date()
uasMetadata['endDateFormatted'] = uasMetadata['endDate'].format(DEFAULT_DATE_FORMAT)
uasMetadata['duration'] =
        uasMetadata['startDate'] ?
            TimeCategory.minus( uasMetadata['endDate'], uasMetadata['startDate'] ) :
            'n/a'
println """\
    ${UASUtils.toCSVLine('uas_version', uasMetadata['projectVersion'])}
    ${UASUtils.toCSVLine('uas_target_liferay_version', uasMetadata['sourceSetLabel'])}
    ${UASUtils.toCSVLine('uas_target_liferay_edition', 'CE')}
    ${UASUtils.toCSVLine('uas_private_data_masked', UAS_MASK_PRIVATE_DATA)}
    ${UASUtils.toCSVLine('uas_start_date', uasMetadata['startDateFormatted'])}  
    ${UASUtils.toCSVLine('uas_end_date', uasMetadata['endDateFormatted'])}  
    ${UASUtils.toCSVLine('uas_duration', uasMetadata['duration'])}  
    ${UASUtils.toCSVLine('uas_section_durations', uasSectionTimings.values().sum(0), uasSectionTimings.collect { "${it.key}: ${it.value} ms" }.join(', '))}
    """.stripIndent()

println uasCompletenessLine()
// END common/_combined-footer.groovy
}

uasRunReportInBackground(uasRunReport, uasMetadata, UAS_MASK_PRIVATE_DATA, UAS_WAIT_SECONDS, 10, UAS_STOP)
// END report run (in the background, see UAS_WAIT_SECONDS)

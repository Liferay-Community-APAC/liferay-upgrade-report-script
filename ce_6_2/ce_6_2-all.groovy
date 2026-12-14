// Liferay Portal Community Edition (CE) 6.2 - upgrade assessment script (read-only)
// Run on a UAT / test copy of Liferay Portal CE 6.2 (any GA), never on production, at your own risk.
// Control Panel > Server Administration > Script (language: Groovy). Save the output as a .txt file.
// Output is CSV: "Key", "Value", "Description" - same keys as ee_6_2-all.groovy, plus ce_* keys.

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
                Liferay Portal EE 6.2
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


// BEGIN included '1_infra.groovy'  

// Imports for '1_infra.groovy' 
import com.liferay.portal.kernel.dao.jdbc.DataAccess
import com.liferay.portal.kernel.patcher.PatcherUtil
import com.liferay.portal.kernel.search.SearchEngine
import com.liferay.portal.kernel.search.SearchEngineUtil
import com.liferay.portal.kernel.util.ReleaseInfo
import com.liferay.portal.kernel.util.ServerDetector
import com.liferay.portal.kernel.util.PropsUtil
              
// Wrapper function for '1_infra.groovy'
def invoke__1_infra_groovy(Map<String, Object> uasContext) {

    try {
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.jdbc.DataAccess
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.patcher.PatcherUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.search.SearchEngine
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.search.SearchEngineUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.ReleaseInfo
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.ServerDetector
//import com.liferay.portal.scripting.groovy.internal.GroovyExecutor
//import com.liferay.portal.search.engine.SearchEngineInformation
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.PropsUtil
//import org.osgi.framework.FrameworkUtil
//import org.osgi.util.tracker.ServiceTracker

println("${UASUtils.toCSVLine('Key', 'Value', 'Description')}")

// Version
println("${UASUtils.toCSVLine('infra_liferay_version', ReleaseInfo.getVersion(), ReleaseInfo.getReleaseInfo())}")


// Patches
def patches = PatcherUtil.getInstalledPatches().size()
def fixedIssues = PatcherUtil.getFixedIssues()
def fixedIssuesDisplayedMax = 10
def fixedIssuesDisplayed =
        (fixedIssues.size() <= fixedIssuesDisplayedMax) ?
                fixedIssues :
                fixedIssues.toList().subList(0, fixedIssuesDisplayedMax).toArray()

def patchesDetails = """\
Via PatcherUtil:
- installed patches: ${PatcherUtil.getInstalledPatches().join(', ')}
- fixed issues: ${fixedIssuesDisplayed.join(', ')}\
${fixedIssues.size() > fixedIssuesDisplayedMax ? "... (${fixedIssues.size()} total)" : ''}
- patch levels: ${PatcherUtil.getPatchLevels().join(', ')}
- separation ID: n/a (7.1+ only)
- patching tool: n/a (7.0+ only)"""

println("${UASUtils.toCSVLine('infra_liferay_patches', patches, patchesDetails)}")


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
// There's no OSGi in 6.x
// TODO: Can't get "client version" -- not in the API (~ the SearchEngine class)
def searchEnginesIds =
        SearchEngineUtil.getSearchEngineIds()

Map<String, SearchEngine> searchEnginesById = [:]
searchEnginesIds.each { searchEnginesById[it] = SearchEngineUtil.getSearchEngine(it) }

def searchEngine = searchEnginesById[SearchEngineUtil.getDefaultSearchEngineId()].getVendor()
def searchEngineDetails = """\
Via SearchEngineUtil::getSearchEngineIds:
${searchEnginesById.collect {"- ${it.key} { vendor=${it.value.getVendor()} }"}.join('\n')}"""

println("${UASUtils.toCSVLine('infra_search', searchEngine, searchEngineDetails)}")   
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '1_infra.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')
        
        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__1_infra_groovy()
                
// the function 'invoke__1_infra_groovy' will be invoked at the very end of the 'ce_6_2-all.groovy'
// invoke__1_infra_groovy([ debug: false ])              
// END included '1_infra.groovy'

// BEGIN included '2_data.groovy'  

// Imports for '2_data.groovy' 
import com.liferay.portal.kernel.template.TemplateConstants
import com.liferay.portal.service.PortletLocalServiceUtil
import com.liferay.portlet.documentlibrary.service.DLFileEntryLocalServiceUtil
import com.liferay.portlet.dynamicdatamapping.model.DDMStructure
import com.liferay.portlet.dynamicdatamapping.model.DDMTemplate
import com.liferay.portlet.dynamicdatamapping.model.DDMTemplateConstants
import com.liferay.portlet.dynamicdatamapping.service.DDMStructureLocalServiceUtil
import com.liferay.portlet.dynamicdatamapping.service.DDMTemplateLocalServiceUtil
import com.liferay.portlet.dynamicdatamapping.service.DDMContentLocalServiceUtil
import com.liferay.portal.kernel.staging.StagingUtil
import com.liferay.portlet.expando.model.ExpandoBridge
import com.liferay.portlet.expando.util.ExpandoBridgeFactoryUtil
import com.liferay.portlet.expando.model.ExpandoTable
import com.liferay.portlet.expando.service.ExpandoTableLocalServiceUtil
import com.liferay.portlet.journal.service.JournalArticleLocalServiceUtil
import com.liferay.portal.kernel.dao.orm.QueryUtil
import com.liferay.portal.kernel.util.PropsUtil
import com.liferay.portal.kernel.util.PropsKeys
import com.liferay.portal.security.auth.CompanyThreadLocal
import com.liferay.portal.service.ClassNameLocalServiceUtil
import com.liferay.portal.service.CompanyLocalServiceUtil
import com.liferay.portal.service.GroupLocalServiceUtil
import com.liferay.portal.service.LayoutLocalServiceUtil
import com.liferay.portal.service.PortletPreferencesLocalServiceUtil
import com.liferay.portal.service.UserLocalServiceUtil
import com.liferay.portlet.journal.service.JournalTemplateLocalServiceUtil
              
// Wrapper function for '2_data.groovy'
def invoke__2_data_groovy(Map<String, Object> uasContext) {

    try {
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.template.TemplateConstants
//__GRADLE_COMMENT__ import com.liferay.portal.service.PortletLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portlet.documentlibrary.service.DLFileEntryLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portlet.dynamicdatamapping.model.DDMStructure
//__GRADLE_COMMENT__ import com.liferay.portlet.dynamicdatamapping.model.DDMTemplate
//__GRADLE_COMMENT__ import com.liferay.portlet.dynamicdatamapping.model.DDMTemplateConstants
//__GRADLE_COMMENT__ import com.liferay.portlet.dynamicdatamapping.service.DDMStructureLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portlet.dynamicdatamapping.service.DDMTemplateLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portlet.dynamicdatamapping.service.DDMContentLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.staging.StagingUtil
//__GRADLE_COMMENT__ import com.liferay.portlet.expando.model.ExpandoBridge
//__GRADLE_COMMENT__ import com.liferay.portlet.expando.util.ExpandoBridgeFactoryUtil
//__GRADLE_COMMENT__ import com.liferay.portlet.expando.model.ExpandoTable
//__GRADLE_COMMENT__ import com.liferay.portlet.expando.service.ExpandoTableLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portlet.journal.service.JournalArticleLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.orm.QueryUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.PropsUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.PropsKeys
//__GRADLE_COMMENT__ import com.liferay.portal.security.auth.CompanyThreadLocal
//__GRADLE_COMMENT__ import com.liferay.portal.service.ClassNameLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.CompanyLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.GroupLocalServiceUtil
//import com.liferay.portal.kernel.service.LayoutFriendlyURLLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.LayoutLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.PortletPreferencesLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.UserLocalServiceUtil
//import com.liferay.portal.kernel.template.TemplateConstants
//__GRADLE_COMMENT__ import com.liferay.portlet.journal.service.JournalTemplateLocalServiceUtil
//import com.liferay.fragment.service.FragmentEntryLocalServiceUtil
//import com.liferay.layout.page.template.service.LayoutPageTemplateEntryLocalServiceUtil

def DEFAULT_DATE_FORMAT = "yyyy-MM-dd HH.mm.ss.SSSSS Z"

// Groups and Sites
def groups = GroupLocalServiceUtil.getGroups(QueryUtil.ALL_POS, QueryUtil.ALL_POS)
def sites = groups.findAll { it.site }

// DDM
def wcTemplateClassnameId =
        ClassNameLocalServiceUtil.getClassNameId(DDMStructure.class)
def ddmTemplates = DDMTemplateLocalServiceUtil.getDDMTemplates(QueryUtil.ALL_POS, QueryUtil.ALL_POS)
def companyIds = CompanyLocalServiceUtil.getCompanies()*.companyId
def defaultUserIds = companyIds.collect { companyId -> UserLocalServiceUtil.getDefaultUserId(companyId) }
def templatesCategorized = ddmTemplates.inject([adt: [], wc: []]) { templateCategories, template ->
    // Ignore BASIC-WEB-CONTENT
    if (template.getClassNameId() == wcTemplateClassnameId && template.getTemplateKey() != 'BASIC-WEB-CONTENT') {
        templateCategories.wc.push(template)
    // Only show custom ADTs
    } else if (!(template.getUserId() in defaultUserIds)) {
        templateCategories.adt.push(template)
    }
    return templateCategories
}
List<DDMTemplate> webContentTemplates = templatesCategorized.wc
def webContentTemplatesCount = webContentTemplates.size()
List<DDMTemplate> applicationDisplayTemplates = templatesCategorized.adt
def applicationDisplayTemplatesCount = applicationDisplayTemplates.size()
def dDMStructuresCount = DDMStructureLocalServiceUtil.getDDMStructuresCount()
def dDMTemplatesCount = DDMTemplateLocalServiceUtil.getDDMTemplatesCount()
def dDMContentsCount = DDMContentLocalServiceUtil.getDDMContentsCount()

// Others
def companiesCount = CompanyLocalServiceUtil.getCompaniesCount()
def usersCount = UserLocalServiceUtil.getUsersCount()
def layouts = LayoutLocalServiceUtil.getLayouts(QueryUtil.ALL_POS, QueryUtil.ALL_POS)
def layoutsCount = LayoutLocalServiceUtil.getLayoutsCount()
def journalArticlesCount = JournalArticleLocalServiceUtil.getJournalArticlesCount()
def dLFileEntriesCount = DLFileEntryLocalServiceUtil.getDLFileEntriesCount()
// There is no LayoutFriendlyURLLocalServiceUtil until 7.0+
//def totalLayoutFriendlyURLs = LayoutFriendlyURLLocalServiceUtil.getLayoutFriendlyURLsCount()
//def layoutFriendlyURLs = LayoutFriendlyURLLocalServiceUtil.getLayoutFriendlyURLs(QueryUtil.ALL_POS, QueryUtil.ALL_POS)
//def uniqueFriendlyURLs =
//      layoutFriendlyURLs.findAll { it.mvccVersion == 1 }
//def totalFragments = FragmentEntryLocalServiceUtil.getFragmentEntriesCount()
//def totalPageTemplates = LayoutPageTemplateEntryLocalServiceUtil.getLayoutPageTemplateEntriesCount()

// Portlets
def portletPreferences = PortletPreferencesLocalServiceUtil.getPortletPreferences()
def portletIds = portletPreferences.collect {
    it.portletId - ~/_INSTANCE.*/
}.unique()

// before 7.0, the portlet IDs are numeric, not saying much
def portlets = portletIds.collect { portletId ->
    def portlet = PortletLocalServiceUtil.getPortletById(portletId)
    return "${portletId.padRight(3)} { displayName=${portlet?.getDisplayName()}, pluginPackageId=${portlet?.getPluginPackage()?.getPackageId()} }"
}.sort()

def liferayPortlets =
        portlets.findAll { it.contains('liferay') }
def customPortlets =
        portlets.findAll { !it.contains('liferay') }

def webContentTemplatesByLang =
        webContentTemplates.groupBy { DDMTemplate it -> it.language }

[
        TemplateConstants.LANG_TYPE_VM,
        TemplateConstants.LANG_TYPE_FTL,
        TemplateConstants.LANG_TYPE_XSL
].each { supportedLang ->
    if (!webContentTemplates.contains(supportedLang)) {
        webContentTemplatesByLang.put(supportedLang, Collections.emptyList())
    }
}

def adtTemplatesByLang =
        applicationDisplayTemplates.groupBy { DDMTemplate it -> it.language }

[
        TemplateConstants.LANG_TYPE_VM,
        TemplateConstants.LANG_TYPE_FTL
].each { supportedLang ->
    if (!adtTemplatesByLang.containsKey(supportedLang)) {
        adtTemplatesByLang.put(supportedLang, Collections.emptyList())
    }
}

// Questions keys

println UASUtils.toCSVLine("data_companies_count", "${companiesCount}", "")
println UASUtils.toCSVLine("data_custom_application_display_templates_adt_count", "${applicationDisplayTemplatesCount}", "")
println UASUtils.toCSVLine("data_custom_web_content_templates_wc_count", "${webContentTemplatesCount}", "")
println UASUtils.toCSVLine("data_ddm_contents_count", "${dDMContentsCount}", "")
println UASUtils.toCSVLine("data_ddm_structures_count", "${dDMStructuresCount}", "")
println UASUtils.toCSVLine("data_ddm_templates_count", "${dDMTemplatesCount}", "")
println UASUtils.toCSVLine("data_dl_files_count", "${dLFileEntriesCount}", "")
println UASUtils.toCSVLine("data_journal_articles_count", "${journalArticlesCount}", "")
println UASUtils.toCSVLine("data_layouts_count", "${layoutsCount}", "")
println UASUtils.toCSVLine("data_used_custom_portlets_count", "${customPortlets.size()}", "\n${customPortlets.collect { "      * ${it}" }.join('\n')}")
println UASUtils.toCSVLine("data_used_liferay_portlets_count", "${liferayPortlets.size()}", "\n${liferayPortlets.collect { "      * ${it}" }.join('\n')}")
println UASUtils.toCSVLine("data_user_private_pages_enabled", "${com.liferay.portal.util.PropsUtil.get('layout.user.private.layouts.enabled')}", "")
println UASUtils.toCSVLine("data_user_public_pages_enabled", "${com.liferay.portal.util.PropsUtil.get('layout.user.public.layouts.enabled')}", "")
println UASUtils.toCSVLine("data_users_count", "${usersCount}", "")


if (layoutsCount > usersCount) {
    println UASUtils.toCSVLine("data_users_layouts_count", "${(usersCount * 2)}", "")
    println UASUtils.toCSVLine("data_custom_layouts_count", "${(layoutsCount - (usersCount * 2))}", "")
}

webContentTemplatesByLang.each { lang, templates ->
    println UASUtils.toCSVLine(
            "data_wc_templates_by_lang_${lang}_count", templates.size(),
            "Custom WC templates with '${lang}' as the language:\n${templates.collect { " - ${it.nameCurrentValue} { templateId=${it.templateId}, templateKey=${it.templateKey} }" }.join('\n')}")
}

adtTemplatesByLang.each { lang, templates ->
    println UASUtils.toCSVLine(
            "data_adt_templates_by_lang_${lang}_count", templates.size(),
            "Custom ADT templates with '${lang}' as the language:\n${templates.collect { " - ${it.nameCurrentValue} { templateKey=${it.templateKey}, templateId=${it.templateId} }" }.join('\n')}")
}

def siteDetails = ''<<''
def childGroupCount = 0;

siteDetails <<= "type, companyId, groupId, friendlyURL, name, staging, parent site name"

sites.each { it ->
    def parentGroupName = "N/A"
    def type = "PARENT_GROUP"
    def liveGroup = StagingUtil.getLiveGroup(it.groupId)
    def parentGroupId = it.parentGroupId

    if (!parentGroupId==0) {
        type = "CHILD_GROUP"
        parentGroupName = GroupLocalServiceUtil.getGroup(parentGroupId).getName()
        childGroupCount++
    }

    siteDetails <<= "\n\t${type}, ${it.companyId}, ${it.groupId}, ${it.friendlyURL}, ${it.name}, ${liveGroup.staged}, ${parentGroupName}"
}

// data_sites_count
def siteSize = sites.size()
println UASUtils.toCSVLine('data_sites_count',"${siteSize}","${siteDetails.toString()}")
println UASUtils.toCSVLine('data_sites_details', "", "${siteSize-childGroupCount} Parent Sites, ${childGroupCount} Child Sites")

def stagingEnabled = sites.any{StagingUtil.getLiveGroup(it.groupId).staged}

// data_staging_enabled
println UASUtils.toCSVLine('data_staging_enabled',"${stagingEnabled}",'see data_sites_count for more details')

// data_file_store_method
println UASUtils.toCSVLine('data_file_store_method', PropsUtil.get(PropsKeys.DL_STORE_IMPL), "");
// data_live_users_enabled
println UASUtils.toCSVLine('data_live_users_enabled', PropsUtil.get(PropsKeys.LIVE_USERS_ENABLED), "");

// Expando Fields
int expandoTablesCount = 0;
String expandoTableDetails = "ExpandoClassName, ExpandoColumnsCount";
List<ExpandoTable> expandoTables =
        ExpandoTableLocalServiceUtil.getExpandoTables(QueryUtil.ALL_POS, QueryUtil.ALL_POS);

for (e in  expandoTables) {
    String expandoClassName =
            ClassNameLocalServiceUtil.fetchClassName(e.getClassNameId()).value;

    ExpandoBridge expandoBridge =
            ExpandoBridgeFactoryUtil.getExpandoBridge(CompanyThreadLocal.getCompanyId(), expandoClassName, 0L);

    if (expandoBridge.getAttributes().size() > 0) {
        expandoTableDetails <<= "\n\t${expandoClassName}, ${expandoBridge.getAttributes().size()}"
        expandoTablesCount++;
    }
}

println UASUtils.toCSVLine('expando_count', "${expandoTablesCount}", "")
println UASUtils.toCSVLine('expando_tables_info', "", "${expandoTableDetails.toString()}")   
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '2_data.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')
        
        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__2_data_groovy()
                
// the function 'invoke__2_data_groovy' will be invoked at the very end of the 'ce_6_2-all.groovy'
// invoke__2_data_groovy([ debug: false ])              
// END included '2_data.groovy'

// BEGIN included '3_database_info.groovy'  

// Imports for '3_database_info.groovy' 
import com.liferay.portal.kernel.dao.db.DB;
import com.liferay.portal.kernel.dao.db.DBFactoryUtil;
import com.liferay.portal.kernel.dao.jdbc.DataAccess
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
              
// Wrapper function for '3_database_info.groovy'
def invoke__3_database_info_groovy(Map<String, Object> uasContext) {

    try {
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.db.DB;
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.db.DBFactoryUtil;
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.jdbc.DataAccess

//__GRADLE_COMMENT__ import java.sql.Connection;
//__GRADLE_COMMENT__ import java.sql.DatabaseMetaData;
//__GRADLE_COMMENT__ import java.sql.PreparedStatement;
//__GRADLE_COMMENT__ import java.sql.ResultSet;
//__GRADLE_COMMENT__ import java.util.ArrayList;
//__GRADLE_COMMENT__ import java.util.Collections;
//__GRADLE_COMMENT__ import java.util.List;

try {
    Connection connection = null;
    ResultSet rs = null;
    PreparedStatement ps = null;

    DB db = DBFactoryUtil.getDB();

    String dbType = db.getType();

    try {
        connection = uasProtectConnection(DataAccess.getConnection());

        DatabaseMetaData metadata = connection.getMetaData();

        String catalog = connection.getCatalog();
        String schema = null;

        if ((catalog == null) && (dbType.equals(DB.TYPE_ORACLE))) {
            catalog = metadata.getUserName();
            schema = catalog;
        }

        rs = metadata.getTables(catalog, schema, "%", null);

        List<TableInfo> tables = new ArrayList<TableInfo>();

        def uasEstimates = uasQueryRowEstimates(connection)
        def uasEstimated = []

        while (rs.next()) {
            String tableName = rs.getString("TABLE_NAME");
            String tableType = rs.getString("TABLE_TYPE");

            if (!"TABLE".equals(tableType)) {
                continue;
            }

            ResultSet rs2 = null;

            try {
                Long uasEstimate = uasEstimates[tableName.toLowerCase()]
                String uasSkip = uasSafetyCheck(true)
                if (uasSkip != null) {
                    // not safe to count (low memory, time limit or stopped): the estimate if there is one
                    uasSafetySkipped(uasSkip, 'exact row counts of data_tables_info', true)
                    if (uasEstimate != null) {
                        tables.add(new TableInfo(tableName, (int) Math.min(uasEstimate, (long) Integer.MAX_VALUE)));
                        uasEstimated << tableName
                    }
                    continue
                }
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
            }
            catch (Exception e) {
                System.out.println(
                    "Unable to recover data from " + tableName);
            }
            finally {
                DataAccess.cleanUp(rs2);
            }
        }

        Collections.sort(tables);

        def tableDetails = "tableName, rowsCount\n"

        for(TableInfo table : tables) {
            tableDetails <<= table;
            tableDetails <<= "\n";
        }

        println UASUtils.toCSVLine('data_tables_count', "${tables.size}", "");
        println UASUtils.toCSVLine('data_tables_info', "", "${tableDetails.toString()}");
        println UASUtils.toCSVLine('data_tables_estimated_count', uasEstimated.size(),
                "Tables with 1000000 or more rows: row count estimated from the database statistics instead of count(*), so that very large tables cannot make the run time out:\n${uasEstimated.collect { " - ${it}" }.join('\n')}");
    }
    finally {
        DataAccess.cleanUp(connection, ps, rs);
    }

    println "";
}
catch(Exception exception) {
    System.out.println(exception.getMessage());
}
   
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '3_database_info.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')
        
        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__3_database_info_groovy()
                
// the function 'invoke__3_database_info_groovy' will be invoked at the very end of the 'ce_6_2-all.groovy'
// invoke__3_database_info_groovy([ debug: false ])              
// END included '3_database_info.groovy'

// BEGIN included '4_custom_code.groovy'  

// Imports for '4_custom_code.groovy' 
import com.liferay.portal.deploy.DeployUtil
import com.liferay.portal.deploy.auto.HookAutoDeployListener
import com.liferay.portal.kernel.dao.orm.QueryUtil
import com.liferay.portal.kernel.plugin.PluginPackage
import com.liferay.portal.model.LayoutTemplate
import com.liferay.portal.model.Release
import com.liferay.portal.model.ReleaseConstants
import com.liferay.portal.plugin.PluginPackageUtil
import com.liferay.portal.service.LayoutTemplateLocalServiceUtil
import com.liferay.portal.service.PortletServiceUtil
import com.liferay.portal.service.ReleaseLocalServiceUtil
import com.liferay.portal.service.ThemeLocalServiceUtil
import com.liferay.portal.kernel.template.TemplateConstants
import com.liferay.portal.util.PortalUtil
import com.liferay.portal.kernel.util.PropsKeys
import com.liferay.portal.kernel.util.PropsUtil
import com.liferay.portal.kernel.xml.Document
import com.liferay.portal.kernel.xml.SAXReaderUtil
              
// Wrapper function for '4_custom_code.groovy'
def invoke__4_custom_code_groovy(Map<String, Object> uasContext) {

    try {
//__GRADLE_COMMENT__ import com.liferay.portal.deploy.DeployUtil
//__GRADLE_COMMENT__ import com.liferay.portal.deploy.auto.HookAutoDeployListener
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.dao.orm.QueryUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.plugin.PluginPackage
//__GRADLE_COMMENT__ import com.liferay.portal.model.LayoutTemplate
//__GRADLE_COMMENT__ import com.liferay.portal.model.Release
//__GRADLE_COMMENT__ import com.liferay.portal.model.ReleaseConstants
//__GRADLE_COMMENT__ import com.liferay.portal.plugin.PluginPackageUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.LayoutTemplateLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.PortletServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.ReleaseLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.service.ThemeLocalServiceUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.template.TemplateConstants
//__GRADLE_COMMENT__ import com.liferay.portal.util.PortalUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.PropsKeys
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.util.PropsUtil
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.xml.Document
//__GRADLE_COMMENT__ import com.liferay.portal.kernel.xml.SAXReaderUtil
//import com.liferay.portal.kernel.zip.ZipFileUtil


// 'uasContext' is a parameter to the wrapper function for this script when combining it with the others;
// see build.gradle -> buildTopicScriptsForSourceSet / buildCombinedScriptsForSourceSet
def uasUtils = new UASUtils(this, uasContext)

// 6.x vs. 7.0 vs. 7.1+ differences
// No OSGi in 6.x
String _PROPS_VALUES_MODULE_FRAMEWORK_MARKETPLACE_DIR =
        "n-a-in-6-x"
String _PROPS_VALUES_MODULE_FRAMEWORK_MODULES_DIR =
        "n-a-in-6-x"
String _PROPS_VALUES_MODULE_FRAMEWORK_WAR_DIR =
        "n-a-in-6-x"

// LayoutTemplateLocalServiceUtil
def _LayoutTemplateLocalServiceUtil_getLangType = { LayoutTemplate it ->
    // Method LayoutTemplateLocalServiceUtil::getLangType not present in 7.0-ga1; so inline the gist of the method
    if (it.templatePath.endsWith(".${TemplateConstants.LANG_TYPE_VM}")) {
        return TemplateConstants.LANG_TYPE_VM
    } else if (it.templatePath.endsWith(".${TemplateConstants.LANG_TYPE_FTL}")) {
        return TemplateConstants.LANG_TYPE_FTL
    } else {
        return TemplateConstants.LANG_TYPE_VM
    }
}

def allUniqueInstalledPlugins =
        uasInstalledPluginPackages().sort().reverse().unique { it.moduleId }

// custom_code_all_installed_plugins_count
println UASUtils.toCSVLine(
        'custom_code_all_installed_plugins_count', allUniqueInstalledPlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages, custom ones and also the ones from 'liferay':\n${allUniqueInstalledPlugins.collect { " - ${it}" }.join('\n')}")

uasUtils.debugCSVLine "allUniqueInstalledPlugins (${allUniqueInstalledPlugins.size()})", """${allUniqueInstalledPlugins.collect {"* ${it}\n${it.properties.collect { "  - ${it.key}: ${it.value}" }.join('\n')}"}.join('\n')}"""

// Themes

def themePlugins = allUniqueInstalledPlugins.findAll {
    'theme' in it.types
}
def defaultThemesList = [ ~/liferay\/classic-theme\/\d*\.\d*\.\d*\/war/, ~/liferay\/admin-theme\/\d*\.\d*\.\d*\/war/ ]
def liferayThemePluginPackages = [];

themePlugins.each { theme ->
    if (defaultThemesList.find { theme.moduleId.matches(it.pattern()) } ) {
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
        [ TemplateConstants.LANG_TYPE_VM, TemplateConstants.LANG_TYPE_FTL, 'jsp' ]

def customThemesByLang = customThemes.groupBy { it.templateExtension }
themesSupportedLangs.each { lang ->
    if (!customThemesByLang.containsKey(lang)) {
        customThemesByLang.put(lang, Collections.emptyList())
    }
}

customThemesByLang.each { lang, langThemes ->
    println UASUtils.toCSVLine(
            "custom_code_themes_by_lang_${lang}_count", langThemes.size(),
            "Custom themes with '${lang}' as the language:\n${langThemes.collect { " - ${it.name} { themeId=${it.themeId}, servletContextName=${it.servletContextName} }" }.join('\n')}")
}

// layout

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


def layoutTemplates = LayoutTemplateLocalServiceUtil.getLayoutTemplates()
def liferayLayoutTemplates =
        layoutTemplates.findAll { it.pluginPackage.groupId == 'liferay' || it.servletContextName == PortalUtil.getServletContextName() }

uasUtils.debugCSVLine 'liferayLayoutTemplates', liferayLayoutTemplates*.layoutTemplateId

def customLayoutTemplates =
        layoutTemplates.findAll {
            null == liferayLayoutTemplates.find { liferayTemplate ->
                it.servletContextName == liferayTemplate.servletContextName &&
                        it.layoutTemplateId == liferayTemplate.layoutTemplateId }
        }

println UASUtils.toCSVLine(
        'custom_code_layout_templates_count', customLayoutTemplates.size(),
        "Via LayoutTemplateLocalServiceUtil::getLayoutTemplates, excluding ${liferayLayoutTemplates.size()} authored by 'liferay' (${liferayLayoutTemplates*.layoutTemplateId}):\n${customLayoutTemplates.collect { " - ${it.name} { layoutTemplateId=${it.layoutTemplateId}, servletContextName=${it.servletContextName} }" }.join('\n')}")

def layoutTemplatesSupportedLangs = [ TemplateConstants.LANG_TYPE_VM, TemplateConstants.LANG_TYPE_FTL ]

def customLayoutTemplatesByLang =
        customLayoutTemplates.groupBy {
            _LayoutTemplateLocalServiceUtil_getLangType(it)
        }
layoutTemplatesSupportedLangs.each { lang ->
    if (!customLayoutTemplatesByLang.containsKey(lang)) {
        customLayoutTemplatesByLang.put(lang, Collections.emptyList())
    }
}

customLayoutTemplatesByLang.each { lang, langLayoutTemplates ->
    println UASUtils.toCSVLine(
            "custom_code_layout_templates_by_lang_${lang}_count", langLayoutTemplates.size(),
            "Custom layout templates with '${lang}' as the language:\n${langLayoutTemplates.collect { " - ${it.name} { layoutTemplateId=${it.layoutTemplateId}, servletContextName=${it.servletContextName} }" }.join('\n')}")
}

// Portlets

def portletPlugins = allUniqueInstalledPlugins.findAll {
    'portlet' in it.types
}

def defaultPluginsList = [ ~/liferay\/saml-hook\/\d*\.\d*\.\d*\.\d*\/war/ ]
def liferayPortletPlugins = [];

portletPlugins.each { plugin ->
    if (defaultPluginsList.find { plugin.moduleId.matches(it.pattern()) } ) {
        liferayPortletPlugins.add(plugin)
    }
}

def customPortletPlugins = portletPlugins.findAll { !(it.moduleId in liferayPortletPlugins*.moduleId) }

uasUtils.debugCSVLine 'portletPlugins', portletPlugins
uasUtils.debugCSVLine 'liferayPortletPlugins', liferayPortletPlugins

println UASUtils.toCSVLine(
        'custom_code_portlet_plugins_count', customPortletPlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages, excluding ${liferayPortletPlugins.size()} authored by 'liferay' (${liferayPortletPlugins}):\n${customPortletPlugins.collect { " - ${it.moduleId}" }.join('\n')}")

def portlets = []
def portletsJsonArray = PortletServiceUtil.getWARPortlets()

for(int i = 0; i < portletsJsonArray.length(); ++i) {
    def portletsJsonArrayItem = portletsJsonArray.getJSONObject(i)
    portlets.add([
            portlet_name: portletsJsonArrayItem.getString('portlet_name'),
            servlet_context_name: portletsJsonArrayItem.getString('servlet_context_name')
    ])
}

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


println UASUtils.toCSVLine(
        'custom_code_portlets_count', customPortlets.size(),
        "Via PortletServiceUtil::getWARPortlets, excluding ${liferayPortlets.size()} authored by 'liferay':\n${customPortlets.collect { " - ${it.portlet_name} { servletContextName=${it.servlet_context_name} }" }.join('\n')}")

// Liferay Service Builder

def releases = ReleaseLocalServiceUtil.getReleases(QueryUtil.ALL_POS, QueryUtil.ALL_POS)
def isLiferayRelease = { Release r ->
    PluginPackage plugin = allUniqueInstalledPlugins.find { it.context == r.servletContextName }

    r.servletContextName == ReleaseConstants.DEFAULT_SERVLET_CONTEXT_NAME ||
            r.servletContextName.startsWith('com.liferay.') ||
            (plugin && plugin.groupId == 'liferay')
}
def liferayReleases = releases.findAll { isLiferayRelease(it) }
def customReleases = releases.findAll { !isLiferayRelease(it) }


println UASUtils.toCSVLine(
        'custom_code_service_builder_modules',
        customReleases.size(),
        "Custom modules from ReleaseLocalServiceUtil::getReleases, excluding ${liferayReleases.size()} authored by 'liferay':\n${customReleases.collect { " - ${it.servletContextName} ${it}" }.join('\n')}")

// Webs

def webPlugins = allUniqueInstalledPlugins.findAll {
    'web' in it.types || it.name.endsWith('-web')
}

println UASUtils.toCSVLine(
        'custom_code_web_plugins_count', webPlugins.size(),
        "Via PluginPackageUtil::getInstalledPluginPackages:\n${webPlugins.collect { " - ${it.moduleId}" }.join('\n')}")

   
    } catch (Throwable t) {
        println "UAS ERROR: Execution failed for topic script '4_custom_code.groovy': ${t}"
        println t.getStackTrace().collect { "    ${it}" }.join('\n')
        
        // swallow the exception, to continue with run of the next topic file, if any
    }

    println ""
} // END invoke__4_custom_code_groovy()
                
// the function 'invoke__4_custom_code_groovy' will be invoked at the very end of the 'ce_6_2-all.groovy'
// invoke__4_custom_code_groovy([ debug: false ])              
// END included '4_custom_code.groovy'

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

def uasContext = [ debug: false ]

invoke__1_infra_groovy(uasContext)
invoke__ce_edition_groovy(uasContext + [ceTargetVersion: '6.2', ceScriptFileName: 'ce_6_2-all.groovy'])
invoke__1_hosting_groovy(uasContext)
invoke__1_compatibility_groovy(uasContext)
invoke__2_data_groovy(uasContext)
invoke__3_database_info_groovy(uasContext)
invoke__4_custom_code_groovy(uasContext)
  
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
    """.stripIndent()

println uasCompletenessLine()
// END common/_combined-footer.groovy
}

uasRunReportInBackground(uasRunReport, uasMetadata, UAS_MASK_PRIVATE_DATA, UAS_WAIT_SECONDS, 0, UAS_STOP)
// END report run (in the background, see UAS_WAIT_SECONDS)


"""Server protection (idempotent): adds the shared safety code (safety_section.groovy) to the given scripts and
connects it to the report run.

usage: safety.py <file> ...

- Adds / replaces the '_uas_safety.groovy' block (memory and time checks, stop flag, protected database connection,
  uas_report_completeness line).
- Wraps every DataAccess.getConnection() in uasProtectConnection(...): statement time-outs, cancel on stop, and no
  locks on SQL Server / DB2.
- Adds the UAS_STOP setting at the top and passes it to the report run.
- Prints the uas_report_completeness line at the end of the report.
- EE / CE 6.x: the row counts of the tables stop (estimates where available) when it is not safe to continue.
"""
import os, re, sys

HERE = os.path.dirname(os.path.abspath(__file__))
BEGIN, END = "// BEGIN included '_uas_safety.groovy'", "// END included '_uas_safety.groovy'\n"
BEFORE = "// BEGIN included '_uas_large_installations.groovy'"
WAIT_END = 'def UAS_WAIT_SECONDS = 25\n// ---------------------------------------------------------------------------------------------------------------\n'
STOP = '''
// ---------------------------------------------------------------------------------------------------------------
// STOP
// Set to true and click Execute to stop a report that is running in the background on this server, for example
// when the server is busy. The parts it had finished are shown as a light report. Set it back to false to run the
// report again. (The report also protects the server by itself: it skips heavy parts when memory or time runs
// short, and says so in its last line, uas_report_completeness.)
def UAS_STOP = false
// ---------------------------------------------------------------------------------------------------------------
'''
CALL = re.compile(r'(uasRunReportInBackground\(uasRunReport, uasMetadata, UAS_MASK_PRIVATE_DATA, UAS_WAIT_SECONDS, \d+)\)')
CONNECTION = re.compile(r'(?<!uasProtectConnection\()(?<![\w.])((?:com\.liferay\.portal\.kernel\.dao\.jdbc\.)?[dD]ataAccess\.getConnection\(\))')
FOOTER_END = '// END common/_combined-footer.groovy'
COMPLETENESS = 'println uasCompletenessLine()\n'
OLD_6X = '''                Long uasEstimate = uasEstimates[tableName.toLowerCase()]
                if (uasEstimate != null && uasEstimate >= 1000000L) {'''
NEW_6X = '''                Long uasEstimate = uasEstimates[tableName.toLowerCase()]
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
                if (uasEstimate != null && uasEstimate >= 1000000L) {'''


def apply(path, block):
    s = open(path).read()
    orig = s

    if BEGIN in s:
        i = s.index(BEGIN)
        j = s.index(END, i) + len(END)
        s = s[:i] + block + s[j:]
    else:
        assert s.count(BEFORE) == 1, path
        s = s.replace(BEFORE, block + '\n' + BEFORE, 1)

    if 'def UAS_STOP = ' not in s:
        assert s.count(WAIT_END) == 1, path
        s = s.replace(WAIT_END, WAIT_END + STOP, 1)

    if ', UAS_STOP)' not in s:
        s, n = CALL.subn(r'\1, UAS_STOP)', s)
        assert n == 1, path

    s = CONNECTION.sub(r'uasProtectConnection(\1)', s)

    if COMPLETENESS not in s:
        assert s.count(FOOTER_END) == 1, path
        s = s.replace(FOOTER_END, COMPLETENESS + FOOTER_END, 1)

    if OLD_6X in s and NEW_6X not in s:
        s = s.replace(OLD_6X, NEW_6X, 1)

    if s != orig:
        open(path, 'w').write(s)
        print('updated', path)


block = open(os.path.join(HERE, 'safety_section.groovy')).read()
assert block.startswith(BEGIN) and block.endswith(END)
for p in sys.argv[1:]:
    apply(p, block)

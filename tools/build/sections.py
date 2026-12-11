"""Sets the number of report sections passed to uasRunReportInBackground (idempotent), so that the progress shown
while the report runs in the background reads "section 4 of 9". Run on the generated *-all.groovy files.

usage: sections.py <file> ...
"""
import re, sys

CALL = re.compile(r'(uasRunReportInBackground\(uasRunReport, uasMetadata, UAS_MASK_PRIVATE_DATA, UAS_WAIT_SECONDS, )\d+((?:, UAS_STOP)?\))')

for path in sys.argv[1:]:
    s = open(path).read()
    count = s.count("uasTimed(uasSectionTimings, '")
    new, n = CALL.subn(lambda m: m.group(1) + str(count) + m.group(2), s)
    assert n == 1, path
    if new != s:
        open(path, 'w').write(new)
        print('updated', path)

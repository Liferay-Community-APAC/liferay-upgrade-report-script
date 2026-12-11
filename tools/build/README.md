# Build tools for the version scripts

The `*-all.groovy` scripts share most of their code. Edit the sources here and rebuild:

```
tools/build/build_all.sh
```

| Source | Used for |
| --- | --- |
| `quarterly_template.groovy` | `dxp_7_4` and every `dxp_YYYY_qN` script (via `gen.py`) |
| `helpers_section.groovy` | `uasClass` (runtime class loading), `uasGuard` (per-block error handling), `uasTimed` (durations) |
| `data_section.groovy` | the `2_data` section of all 7.x scripts (one implementation, `@@DATA_VARIANT@@` per version) |
| `dbinfo_section.groovy` | the `3_database_info` section of all 7.x scripts |
| `deprecations_section.groovy` | the `6_deprecations` section of all 7.x scripts |
| `additional_section.groovy` | the `7_additional_info` section of all 7.x scripts |
| `hosting_section.groovy` | the `1_hosting` section (hosting model) of all scripts, 6.1 and later (via `hosting.py`) |
| `compatibility_section.groovy` | the `1_compatibility` section (support lifecycle, compatibility matrix, detectable breaking changes) of all scripts, 6.1 and later (via `add_section.py`). Update the dates and matrix when a new release or matrix is published |
| `ce_section.groovy` | the CE-only section of the `ce_*` scripts (via `gen_ce.py`, from the matching EE / DXP script) |
| `harden.py` | applies the shared sections and robustness fixes to the template and to `dxp_7_0` - `dxp_7_3` (idempotent) |
| `scale.py` | row estimates for very large tables and the background report run (`uasRunReportInBackground`, `UAS_WAIT_SECONDS`) in all scripts |
| `safety_section.groovy`, `safety.py` | server protection in all scripts: memory and time checks before each part (heavy parts first), the `UAS_STOP` setting, statement time-outs and no locks on SQL Server / DB2 (`uasProtectConnection`), and the `uas_report_completeness` line (full or light report) |
| `sections.py` | sets the section count used in the progress messages of the background report run ("section 4 of 9") |

`build_all.sh` can be run any number of times: a second run does not change any file.

Rules for script code (they keep the scripts working when a module is not active):

- Import only portal-kernel / portal-impl classes. Load classes of OSGi modules with `uasClass('fully.qualified.Name')`.
- Wrap every independent part of the report in `uasGuard([keys]) { ... }` so a failure only affects its own keys. Use
  `uasHeavyGuard` for parts that scan large tables, and `uasSafetyCheck(true)` in long loops, so that they are skipped
  (or stop early) when memory or time runs short.
- Open database connections with `uasProtectConnection(DataAccess.getConnection())` (the build adds it).
- Code that goes into the 6.x scripts must work with the older Groovy of Liferay 6.1 / 6.2: no `@Field`, and use `binding.variables.containsKey(name)` instead of `binding.hasVariable(name)`, and no `take(n)` or `find()` without a closure: that Groovy (1.7) lacks them.
- Keep the output format: `"key", "value", "description"`, one key per line.

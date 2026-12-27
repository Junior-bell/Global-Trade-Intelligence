# GTIE - DeepSeek handoff (fresh session: read only this file first)

## Verified repo state (2026-12-27)
- Backend compiles: mvn compile = BUILD SUCCESS.
- Only 6 main Java files exist: GtieApplication, common/ApiException,
  common/ApiExceptionHandler, common/AnalyticsMath, config/EmbeddedPostgresConfig,
  market/AnalyticsService (18.5 KB, compiled but NEVER run against a DB).
- No controllers, no ingestion code, no frontend, no Docker files, not a git repo.
- DB: Flyway V1 schema (raw/core/analytics/intelligence), V2 countries,
  V3 HS versions + 20 HS-2 commodities. Never applied to a running Postgres yet.
- AnalyticsMathTest: 5/6 pass. hhiAndCr3 FAILS: expected 5000, actual 3800.
  The CODE is right: 50^2+30^2+20^2 = 3800. Fix the test, not the code.
  (Same earlier error: CAGR expected value was invented, correct is 10.6682.)

## Root causes of previous failures - do not repeat
1. Giant single file write (IngestionService, >12 KB in one tool call) failed
   JSON parsing and the file was lost. RULE: max ~150 lines / 6 KB per write.
   Split big classes into small ones; compile after every file.
2. Piping Maven through PowerShell with 2>&1 turns stderr warnings into a fake
   exit-code-1 even on BUILD SUCCESS. RULE: redirect inside cmd, then read the log:
   cmd /c "mvn -DskipTests compile > target\build.log 2>&1"; "exit=$LASTEXITCODE";
   Get-Content target\build.log -Tail 25
   (verified: exit=0 with file redirection; piping still reports 1).
3. Test expected values were invented without computing them.
   RULE: show the hand calculation in a comment before each assertion.
4. PGSimpleDataSource was used at compile time but the driver was runtime-scoped.
   RULE: compile immediately after each new file, fix first error before continuing.
5. Token burn: 91k tokens spent planning; unfiltered Maven metadata / licence
   page dumps added thousands more. RULES: never use the websearch tool (402 paywall);
   cap every command output (Select-Object -Last 25); do not re-read the whole repo
   or the full spec; read only files named in the current step.
6. Analytics was built before ingestion or any DB run - unverified code first.
   RULE: vertical slices only - parser (unit) -> ingestion -> DB test -> API -> UI.

## Your tasks, in order. One step per session, then STOP and report.
Step 1: Fix AnalyticsMathTest hhi expected 5000 -> 3800 
  (50^2 + 30^2 + 20^2 = 3800, as a comment). Run:
  cmd /c "mvn -q -Dtest=com.gtie.common.AnalyticsMathTest test > target\test.log 2>&1";
  "exit=$LASTEXITCODE"; Get-Content target\surefire-reports\com.gtie.common.AnalyticsMathTest.txt
  Also: git init (if absent) + .gitignore (target/, node_modules/, data/, *.log).
Step 2: Boot with embedded Postgres and prove Flyway V1-V3 apply:
  cmd /c "mvn spring-boot:run -Dspring-boot.run.profiles=local 2>&1"
  Check GET /actuator/health. If embedded PG fails on Windows, report the exact
  log tail - do not silently switch to H2.
Step 3: Ingestion as SMALL files, compile between each:
  ingestion/CsvTradeParser.java      (Commons CSV, alias headers, unit-tested)
  ingestion/TradeCsvValidator.java   (pure function on parsed rows, unit-tested)
  ingestion/IngestionService.java    (raw batch + rows, quarantine, dedupe by sha256)
  ingestion/IngestionController.java (POST/GET /api/ingestion/batches, issues list)
Step 4: Integration test on embedded Postgres with a small SYNTHETIC fixture in
  src/test/resources (label it synthetic, never present it as real data):
  upload -> raw rows + validation issues -> core.trade_record rows ->
  re-upload same file = rejected as duplicate.
Step 5: Only then: Trade Explorer API queries + minimal React page + Dockerfile /
  docker-compose.yml. Docker run stays UNVERIFIED until the user installs Docker.

## Non-goals for v0.1
No auth, no AI/forecasting, no tariff/sanctions logic, no new countries,
no microservices. Never commit real UN Comtrade CSVs (licence restricts
redistribution); raw files live outside git under GTIE_STORAGE_DIR.

## Report format after each step
Files changed | exact BUILD/test line | what is still unverified.

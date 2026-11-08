# R5 closure P0 diagnostic

This is a **failure reproduction tool**, not a regression suite that treats defects as passing behavior.
It prints expected/actual observations and exits 1 if differences exist. Each scenario creates a new
synthetic database via `TempDb`; no ledger path argument is accepted. It does not launch JavaFX or use credentials.

Run from the repository root, after compiling the current project and running its existing tests:

```powershell
[xml]$report = Get-Content target/surefire-reports/TEST-com.billing.trade.InventoryOperationsTest.xml -Raw
$cp = ($report.testsuite.properties.property | Where-Object name -EQ 'java.class.path').value
New-Item -ItemType Directory -Path target/r5-closure-probes -Force | Out-Null
javac -encoding UTF-8 -cp $cp -d target/r5-closure-probes tools/trade/probes/InventoryClosureProbe.java
java '-Dbilling.logs.dir=target/r5-closure-probes/logs' -cp ('target/r5-closure-probes;' + $cp) InventoryClosureProbe
```

On product commit `8578531`, eight scenarios returned DIFFERENCE (exit 1). See the P0 audit for severity and scope.
The fixed-date business period is November 2026. Preparation deliberately follows the existing low-level
trade fixtures (operators with explicit permissions); **no Billing login occurs**, which is the subject
of the direct-Service boundary probe, not a test bypass added to production code.

The tool leaves its synthetic temp directories in place for investigation. They must not be committed.
Convert each relevant expected behavior to ordinary JUnit assertions when implementing the fixes.

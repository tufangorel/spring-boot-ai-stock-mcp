param(
	[ValidateSet('stub', 'live')]
	[string]$Target = 'stub',
	[ValidateSet('SameKeyBurst', 'MixedSteady', 'DistinctKeys', 'Soak')]
	[string]$Simulation = 'SameKeyBurst',
	[int]$Users = 0,
	[int]$Duration = 0
)

$ErrorActionPreference = 'Stop'
Set-Location $PSScriptRoot

$jar = Join-Path $PSScriptRoot 'spring-boot-ai-stock-mcp-server\target\spring-boot-ai-stock-mcp-server-0.0.1-SNAPSHOT.jar'
if (-not (Test-Path $jar)) {
	& .\mvnw.cmd -pl spring-boot-ai-stock-mcp-server -am package -DskipTests
	if ($LASTEXITCODE -ne 0) { exit $LASTEXITCODE }
}

$javaArgs = @('-jar', $jar)
if ($Target -eq 'stub') {
	$javaArgs += '--stocks.trading-view-url=http://127.0.0.1:9090'
	$javaArgs += '--stocks.yahoo-url=http://127.0.0.1:9090'
}
$log = Join-Path $PSScriptRoot 'spring-boot-ai-stock-mcp-server\target\load-test-server.log'
$server = Start-Process -FilePath java -ArgumentList $javaArgs -PassThru -WindowStyle Hidden -RedirectStandardOutput $log -RedirectStandardError "$log.err"
try {
	$deadline = (Get-Date).AddSeconds(90)
	$up = $false
	while ((Get-Date) -lt $deadline) {
		try {
			if ((Invoke-RestMethod http://127.0.0.1:8081/actuator/health -TimeoutSec 3).status -eq 'UP') {
				$up = $true
				break
			}
		}
		catch { }
		Start-Sleep -Seconds 2
	}
	if (-not $up) {
		throw "The MCP server did not report UP. See $log"
	}

	$className = @{
		SameKeyBurst = 'org.example.stock.loadtest.SameKeyBurstSimulation'
		MixedSteady  = 'org.example.stock.loadtest.MixedSteadySimulation'
		DistinctKeys = 'org.example.stock.loadtest.DistinctKeysSimulation'
		Soak         = 'org.example.stock.loadtest.SoakSimulation'
	}[$Simulation]
	$mvnArgs = @(
		'-pl', 'spring-boot-ai-stock-mcp-server-load-test',
		'gatling:test',
		"-Dgatling.simulationClass=$className",
		"-Dtarget=$Target"
	)
	if ($Users -gt 0) { $mvnArgs += "-Dusers=$Users" }
	if ($Duration -gt 0) { $mvnArgs += "-Dduration=$Duration" }
	& .\mvnw.cmd @mvnArgs
	$code = $LASTEXITCODE
}
finally {
	Get-CimInstance Win32_Process -Filter "Name='java.exe'" |
		Where-Object { $_.CommandLine -match 'spring-boot-ai-stock-mcp-server-0.0.1-SNAPSHOT' } |
		ForEach-Object { Stop-Process -Id $_.ProcessId -Force -ErrorAction SilentlyContinue }
	if ($server -and -not $server.HasExited) {
		Stop-Process -Id $server.Id -Force -ErrorAction SilentlyContinue
	}
}

$report = Get-ChildItem 'spring-boot-ai-stock-mcp-server-load-test\target\gatling' -Directory -ErrorAction SilentlyContinue |
	Sort-Object LastWriteTime -Descending |
	Select-Object -First 1
if ($report) {
	"Report: $($report.FullName)\index.html"
}
exit $code

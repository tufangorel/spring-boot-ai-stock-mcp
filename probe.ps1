param(
	[string]$BaseUrl = 'http://127.0.0.1:8081'
)

$ErrorActionPreference = 'Stop'

$accept = 'application/json, text/event-stream'
$mcp = "$BaseUrl/mcp"

function Invoke-Mcp([string]$Body, [string]$Session) {
	$headers = @{
		Accept = $accept
		'X-User-Id' = 'probe'
	}
	if ($Session) {
		$headers['Mcp-Session-Id'] = $Session
	}
	return Invoke-WebRequest -Uri $mcp -Method Post -Headers $headers -ContentType 'application/json' -Body $Body -UseBasicParsing
}

function Assert-ToolOk([string]$Name, $Response) {
	if ($Response.StatusCode -ne 200) {
		throw "$Name returned HTTP $($Response.StatusCode)."
	}
	$text = [string]$Response.Content
	if ($text -notmatch '"isError"\s*:\s*false') {
		throw "$Name did not return `"isError`":false. Body: $text"
	}
	if ($text -notmatch 'ASELS') {
		throw "$Name did not contain ASELS. Body: $text"
	}
	Write-Output "$Name`: HTTP 200, `"isError`":false, ASELS"
}

$initialize = Invoke-Mcp '{"jsonrpc":"2.0","id":1,"method":"initialize","params":{"protocolVersion":"2025-06-18","capabilities":{},"clientInfo":{"name":"probe","version":"1"}}}' $null
if ($initialize.StatusCode -ne 200) {
	throw "initialize returned HTTP $($initialize.StatusCode)."
}
$session = @($initialize.Headers['Mcp-Session-Id'])[0]
if (-not $session) {
	throw 'initialize did not return Mcp-Session-Id.'
}

$initialized = Invoke-Mcp '{"jsonrpc":"2.0","method":"notifications/initialized"}' $session
if ($initialized.StatusCode -ne 202) {
	throw "notifications/initialized returned HTTP $($initialized.StatusCode)."
}

$find = Invoke-Mcp '{"jsonrpc":"2.0","id":2,"method":"tools/call","params":{"name":"findSymbol","arguments":{"query":"aselsan"}}}' $session
Assert-ToolOk 'findSymbol' $find

$quote = Invoke-Mcp '{"jsonrpc":"2.0","id":3,"method":"tools/call","params":{"name":"getQuote","arguments":{"symbols":["ASELS"]}}}' $session
Assert-ToolOk 'getQuote' $quote

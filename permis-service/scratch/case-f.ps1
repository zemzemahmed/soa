# Case F: reservation with P-OK client while permis-service is DOWN
# Expected: HTTP 202, statut=EN_ATTENTE_VERIFICATION

$baseUrl = "http://localhost:8080/api/v1"

# 1) Verify client 8 exists
Write-Host "=== Verify client id=8 ==="
try {
    $resp = Invoke-WebRequest -Uri "$baseUrl/clients/8" -UseBasicParsing
    Write-Host "HTTP $($resp.StatusCode)"
    Write-Host $resp.Content
} catch {
    Write-Host "ERROR checking client: $_"
    exit 1
}

Write-Host ""
Write-Host "=== Verify port 8081 is NOT listening (permis-service down) ==="
$listening = netstat -ano | Select-String ":8081\s.*LISTENING"
if ($listening) {
    Write-Host "FAIL: port 8081 is still listening!"
    exit 1
} else {
    Write-Host "OK: port 8081 is free (permis-service is down)"
}

Write-Host ""
Write-Host "=== Case F: POST reservation for client 8, vehicle V-STEP9-F ==="
$body = '{"clientId":8,"vehiculeId":"V-STEP9-F","dateDebut":"2026-12-15","dateFin":"2026-12-17"}'
$headers = @{ "Content-Type" = "application/json" }

try {
    $resp = Invoke-WebRequest -Uri "$baseUrl/reservations" -Method POST -Body $body -Headers $headers -UseBasicParsing
    Write-Host "HTTP $($resp.StatusCode)"
    Write-Host $resp.Content
} catch {
    $ex = $_.Exception
    if ($ex.Response) {
        $status = [int]$ex.Response.StatusCode
        $stream = $ex.Response.GetResponseStream()
        $reader = New-Object System.IO.StreamReader($stream)
        $errBody = $reader.ReadToEnd()
        $reader.Close()
        $stream.Close()
        Write-Host "HTTP $status"
        Write-Host $errBody
    } else {
        Write-Host "ERROR: $($ex.Message)"
    }
}

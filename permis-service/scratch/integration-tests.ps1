# integration-tests.ps1 – Compatible Windows PowerShell 5.1
# No -SkipHttpErrorCheck, no special modules required.
# Generates a unique run ID for emails and vehiculeIds.

Set-StrictMode -Version Latest
$ErrorActionPreference = 'Stop'

# Unique suffix per run (max 8 chars) to avoid email/vehiculeId collisions
$RunId = (Get-Date -Format 'HHmmss') + ([char](Get-Random -Min 97 -Max 123)) + ([char](Get-Random -Min 97 -Max 123))

function Invoke-Safe {
    param(
        [string]$Uri,
        [string]$Method = 'GET',
        [string]$ContentType = $null,
        [string]$Body = $null,
        [hashtable]$Headers = @{}
    )
    try {
        $params = @{ Uri = $Uri; Method = $Method; UseBasicParsing = $true }
        if ($ContentType) { $params.ContentType = $ContentType }
        if ($Body)        { $params.Body = [System.Text.Encoding]::UTF8.GetBytes($Body) }
        if ($Headers.Count -gt 0) { $params.Headers = $Headers }
        $resp = Invoke-WebRequest @params
        $text = [System.Text.Encoding]::UTF8.GetString([byte[]]$resp.RawContentStream.ToArray())
        return @{ StatusCode = [int]$resp.StatusCode; Body = $text }
    } catch {
        $ex = $_.Exception
        if ($ex.Response) {
            $code = [int]$ex.Response.StatusCode
            $stream = $ex.Response.GetResponseStream()
            $reader = New-Object System.IO.StreamReader($stream, [System.Text.Encoding]::UTF8)
            $text = $reader.ReadToEnd()
            $reader.Close()
            $stream.Close()
            return @{ StatusCode = $code; Body = $text }
        }
        return @{ StatusCode = 0; Body = $ex.Message }
    }
}

function Assert-Code {
    param([string]$Label, [int]$Actual, [int[]]$Expected)
    if ($Actual -notin $Expected) {
        Write-Host "FAIL: $Label returned HTTP $Actual (expected $($Expected -join ' or '))"
        Write-Host "Stopping tests."
        exit 1
    }
    Write-Host "OK: $Label -> HTTP $Actual"
}

# ======================================================================
# HEALTH CHECKS
# ======================================================================
Write-Host "=== HEALTH CHECKS ==="

$h1 = Invoke-Safe -Uri 'http://localhost:8081/actuator/health'
Write-Host "permis-service: HTTP $($h1.StatusCode) - $($h1.Body)"
if ($h1.StatusCode -ne 200 -or $h1.Body -notmatch '"UP"') {
    Write-Host "FAIL: permis-service health is not UP. Stopping."
    exit 1
}

$h2 = Invoke-Safe -Uri 'http://localhost:8080/actuator/health'
Write-Host "reservation-service: HTTP $($h2.StatusCode) - $($h2.Body)"
if ($h2.StatusCode -ne 200 -or $h2.Body -notmatch '"UP"') {
    Write-Host "FAIL: reservation-service health is not UP. Stopping."
    exit 1
}

# ======================================================================
# DIRECT SOAP TEST: VerifierPermis P-OK
# ======================================================================
Write-Host ""
Write-Host "=== DIRECT SOAP TEST: VerifierPermis P-OK ==="
$soapBody = @"
<soapenv:Envelope xmlns:soapenv="http://schemas.xmlsoap.org/soap/envelope/" xmlns:ws="http://permis.localdrive.com/ws">
  <soapenv:Body>
    <ws:VerifierPermis>
      <ws:numeroPermis>P-OK</ws:numeroPermis>
      <ws:dateNaissance>2000-01-01</ws:dateNaissance>
    </ws:VerifierPermis>
  </soapenv:Body>
</soapenv:Envelope>
"@
$r0 = Invoke-Safe -Uri 'http://localhost:8081/ws' -Method POST -ContentType 'text/xml;charset=UTF-8' -Body $soapBody -Headers @{SOAPAction='VerifierPermis'}
Write-Host "HTTP $($r0.StatusCode)"
Write-Host $r0.Body
if ($r0.StatusCode -ne 200 -or $r0.Body -notmatch 'valide.*true') {
    Write-Host "FAIL: Direct SOAP test did not return valide=true. Stopping."
    exit 1
}
Write-Host "OK: Direct SOAP test passed."

# ======================================================================
# HELPER: Create client, return id
# ======================================================================
function New-Client {
    param([string]$Nom, [string]$Prenom, [string]$EmailPrefix, [string]$NumeroPermis, [string]$DateNaissance)
    $email = "$EmailPrefix-$RunId@test.com"
    $json = @{nom=$Nom; prenom=$Prenom; email=$email; numeroPermis=$NumeroPermis; dateNaissance=$DateNaissance} | ConvertTo-Json
    $r = Invoke-Safe -Uri 'http://localhost:8080/api/v1/clients' -Method POST -ContentType 'application/json' -Body $json
    if ($r.StatusCode -ne 201) {
        Write-Host "FAIL: Client creation returned HTTP $($r.StatusCode): $($r.Body)"
        exit 1
    }
    $obj = $r.Body | ConvertFrom-Json
    Write-Host "Client created: id=$($obj.id), email=$email, permis=$NumeroPermis"
    return $obj.id
}

function New-Reservation {
    param([long]$ClientId, [string]$VehiculePrefix)
    $vid = "$VehiculePrefix-$RunId"
    if ($vid.Length -gt 64) { $vid = $vid.Substring(0, 64) }
    $json = @{clientId=$ClientId; vehiculeId=$vid; dateDebut='2026-12-10'; dateFin='2026-12-12'} | ConvertTo-Json
    $r = Invoke-Safe -Uri 'http://localhost:8080/api/v1/reservations' -Method POST -ContentType 'application/json' -Body $json
    Write-Host "HTTP $($r.StatusCode)"
    Write-Host $r.Body
    return $r
}

# ======================================================================
# CASE A: P-EXPIRE -> 422
# ======================================================================
Write-Host ""
Write-Host "==================== CASE A: P-EXPIRE -> 422 ===================="
$idA = New-Client -Nom "TestExpire" -Prenom "Alice" -EmailPrefix "expire9" -NumeroPermis "P-EXPIRE" -DateNaissance "2000-01-01"
$rA = New-Reservation -ClientId $idA -VehiculePrefix "V9A"
Assert-Code "Case A (P-EXPIRE)" $rA.StatusCode @(422)

# ======================================================================
# CASE B: P-INCONNU -> 422
# ======================================================================
Write-Host ""
Write-Host "==================== CASE B: P-INCONNU -> 422 ===================="
$idB = New-Client -Nom "TestInconnu" -Prenom "Bob" -EmailPrefix "inconnu9" -NumeroPermis "P-INCONNU" -DateNaissance "2000-01-01"
$rB = New-Reservation -ClientId $idB -VehiculePrefix "V9B"
Assert-Code "Case B (P-INCONNU)" $rB.StatusCode @(422)

# ======================================================================
# CASE C: P-SUSPENDU -> 422
# ======================================================================
Write-Host ""
Write-Host "==================== CASE C: P-SUSPENDU -> 422 ===================="
$idC = New-Client -Nom "TestSuspendu" -Prenom "Clara" -EmailPrefix "suspendu9" -NumeroPermis "P-SUSPENDU" -DateNaissance "2000-01-01"
$rC = New-Reservation -ClientId $idC -VehiculePrefix "V9C"
Assert-Code "Case C (P-SUSPENDU)" $rC.StatusCode @(422)

# ======================================================================
# CASE D: P-OK wrong DOB -> 422
# ======================================================================
Write-Host ""
Write-Host "==================== CASE D: P-OK wrong DOB -> 422 ===================="
$idD = New-Client -Nom "TestWrongDOB" -Prenom "David" -EmailPrefix "wrongdob9" -NumeroPermis "P-OK" -DateNaissance "1999-01-01"
$rD = New-Reservation -ClientId $idD -VehiculePrefix "V9D"
Assert-Code "Case D (P-OK wrong DOB)" $rD.StatusCode @(422)

# ======================================================================
# CASE E: P-OK correct -> 503 or 504 (no flotte-service)
# ======================================================================
Write-Host ""
Write-Host "==================== CASE E: P-OK correct -> 503/504 ===================="
$idE = New-Client -Nom "TestOK" -Prenom "Eva" -EmailPrefix "ok9" -NumeroPermis "P-OK" -DateNaissance "2000-01-01"
$rE = New-Reservation -ClientId $idE -VehiculePrefix "V9E"
Assert-Code "Case E (P-OK, no flotte)" $rE.StatusCode @(503, 504)

Write-Host ""
Write-Host "===== ALL CASES A-E PASSED ====="

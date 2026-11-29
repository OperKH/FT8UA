# FT8UA <-> OmniRig (Windows): міст для DeskOmni. stdin — команди Kenwood через «;» (FA; FA<Гц>; TX1; RX; MD2;),
# stdout — «FA<11 цифр>;» (частота), «ST<код> <текст>;» (стан OmniRig, коли змінився), «ER<текст>;» (помилка).
# Аргумент — номер трансивера в OmniRig (1 або 2). FT8UA_OMNI_MOCK=1 — без OmniRig (перевірка в CI): команди пишуться в stderr.
param([int]$n = 1)
$ErrorActionPreference = 'Stop'
[Console]::OutputEncoding = [Text.Encoding]::UTF8
# OmniRig RigParamX
$PM_FREQ = 0x2; $PM_FREQA = 0x4; $PM_RX = 0x200000; $PM_TX = 0x400000; $PM_SSB_U = 0x2000000; $PM_DIG_U = 0x8000000
function Say($s) { [Console]::Out.Write($s); [Console]::Out.Flush() }
function Clean($s) { return ([string]$s) -replace '[;\r\n]', ' ' }
$mock = [bool]$env:FT8UA_OMNI_MOCK
try {
    if ($mock) {
        $r = [pscustomobject]@{ Status = 4; StatusStr = 'On-line'; Freq = 7074000; FreqA = 7074000; Tx = $PM_RX; Mode = $PM_SSB_U }
        $r | Add-Member ScriptMethod IsParamWriteable { param($p) return $true }
        $r | Add-Member ScriptMethod IsParamReadable { param($p) return $true }
    } else {
        $o = New-Object -ComObject OmniRig.OmniRigX
        if ($n -eq 2) { $r = $o.Rig2 } else { $r = $o.Rig1 }
    }
} catch { Say ('ER' + (Clean $_.Exception.Message) + ';'); exit 2 }
$in = [Console]::In; $b = New-Object Text.StringBuilder; $st = -1
while ($true) {
    $c = $in.Read()
    if ($c -lt 0) { break }
    if ($c -ne 59) { if ($c -ge 32) { [void]$b.Append([char]$c) }; continue }
    $k = $b.ToString().Trim(); [void]$b.Clear()
    if ($k -eq '') { continue }
    try {
        $s = [int]$r.Status
        if ($s -ne $st) { $st = $s; Say ('ST' + $s + ' ' + (Clean $r.StatusStr) + ';') }
        if ($mock) { [Console]::Error.WriteLine('CMD ' + $k) }
        if ($k -eq 'FA') {
            if ($s -eq 4) {
                $f = 0
                if ($r.IsParamReadable($PM_FREQA)) { $f = [long]$r.FreqA }
                if ($f -le 0) { $f = [long]$r.Freq }
                if ($f -gt 0) { Say ('FA{0:D11};' -f $f) }
            }
        } elseif ($k -match '^FA(\d{4,12})$') {
            $f = [long]$Matches[1]
            if ($r.IsParamWriteable($PM_FREQA)) { $r.FreqA = [int]$f } elseif ($r.IsParamWriteable($PM_FREQ)) { $r.Freq = [int]$f } # COM: 32-бітне ціле
        } elseif ($k -eq 'TX1' -or $k -eq 'RX') {
            $p = $PM_RX; if ($k -eq 'TX1') { $p = $PM_TX }
            if ($r.IsParamWriteable($p)) { $r.Tx = $p } elseif ($s -eq 4 -and $k -eq 'TX1') { Say 'ERPTT;' } # модель OmniRig без PTT
        } elseif ($k -eq 'MD2') {
            if ($r.IsParamWriteable($PM_DIG_U)) { $r.Mode = $PM_DIG_U } elseif ($r.IsParamWriteable($PM_SSB_U)) { $r.Mode = $PM_SSB_U }
        }
    } catch { Say ('ER' + (Clean $_.Exception.Message) + ';') }
}
try { $r.Tx = $PM_RX } catch { } # FT8UA закрився (stdin закрито) — передачу не лишати

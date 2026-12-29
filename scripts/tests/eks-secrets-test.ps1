# scripts/eks-secrets.ps1 테스트. aws 와 입력은 가짜, helm·openssl 은 진짜: powershell -File scripts/tests/eks-secrets-test.ps1
$ErrorActionPreference = 'Stop'
$script = Join-Path (Split-Path $PSScriptRoot) 'eks-secrets.ps1'
$global:store = @{}
$global:calls = @()
$global:answers = New-Object Collections.Queue

function global:aws {
  $global:calls += ($args -join ' ')
  $global:LASTEXITCODE = 0
  switch ("$($args[0]) $($args[1])") {
    'sts get-caller-identity' { '000000000000' }
    'ssm describe-parameters' { ConvertTo-Json @($global:store.Keys) }
    'ssm put-parameter' {
      $name = $args[[array]::IndexOf($args, '--name') + 1]
      $value = $args[[array]::IndexOf($args, '--value') + 1]
      if ($global:store.ContainsKey($name) -or $name -eq $global:failOn) { $global:LASTEXITCODE = 254; return }
      $global:store[$name] = [IO.File]::ReadAllText($value.Substring('file://'.Length))
      $global:lastFile = $value.Substring('file://'.Length)
    }
    default { throw "예상하지 못한 aws 호출: $args" }
  }
}
function global:Read-Host([string]$Prompt, [switch]$AsSecureString) {
  if ($global:answers.Count -eq 0) { throw "예상하지 못한 입력 요청: $Prompt" }
  $answer = $global:answers.Dequeue()
  if ($AsSecureString) { ConvertTo-SecureString $answer -AsPlainText -Force } else { $answer }
}
function Assert([bool]$Ok, [string]$What) { if (-not $Ok) { throw "FAIL: $What" }; Write-Host "ok: $What" }

$admin = '/orderly/eks/auth/bootstrap-admin-password'
$jwt = '/orderly/eks/auth-jwt-key'
$orderDb = '/orderly/eks/db/order-password'

# 거절하면 아무것도 만들지 않는다
$global:answers.Enqueue('n')
& $script *> $null
Assert ($LASTEXITCODE -eq 1 -and $global:store.Count -eq 0) '확인에서 멈추면 만들지 않는다'

# 하나는 이미 있다. 관리자 비밀번호는 다르게·짧게 넣으면 다시 묻는다
$global:store[$orderDb] = 'keep'
'y', 'first-password-1', 'other-password-1', 'short', 'short', 'Right-password-1', 'Right-password-1' | ForEach-Object { $global:answers.Enqueue($_) }
$output = & $script *>&1 | Out-String
Assert ($global:store.Count -eq 12) '차트가 읽는 12개가 모두 있다'
Assert ($global:store[$orderDb] -ceq 'keep') '이미 있는 값은 그대로다'
Assert ($global:store[$admin] -ceq 'Right-password-1') '두 번 같게 넣은 관리자 비밀번호를 쓴다'
Assert ($global:answers.Count -eq 0) '틀리면 다시 묻는다'
$random = @($global:store.Keys | Where-Object { $_ -like '*/db/*' -and $_ -ne $orderDb } | ForEach-Object { $global:store[$_] })
Assert (@($random | Where-Object { $_ -cmatch '^[0-9a-f]{64}$' }).Count -eq 8) 'DB 비밀번호는 무작위 64자다'
Assert (@($random | Sort-Object -Unique).Count -eq 8) 'DB 비밀번호가 서로 다르다'
Assert ($global:store[$jwt].StartsWith('-----BEGIN PRIVATE KEY-----') -and $global:store[$jwt].Length -lt 4096) '서명 키는 PKCS#8 이고 표준 등급 4KB 안이다'
Assert ($global:store[$jwt] -cne $global:store['/orderly/eks/gateway-client-key']) '키 두 개가 다르다'
$seen = $output + ($global:calls -join "`n")
$leaked = @($global:store.Keys | Where-Object { $_ -ne $orderDb } | ForEach-Object { $global:store[$_].Trim() } | Where-Object { $seen.Contains($_) })
Assert ($leaked.Count -eq 0) '값이 화면과 명령 인자에 없다'
$puts = @($global:calls | Where-Object { $_ -like 'ssm put-parameter*' })
Assert (@($puts | Where-Object { $_ -notlike '*--type SecureString --tier Standard*' -or $_ -like '*--overwrite*' }).Count -eq 0) 'SecureString 표준 등급, 덮어쓰기 없음'
Assert (-not (Test-Path (Split-Path $global:lastFile))) '임시 파일을 지운다'

# 다시 돌리면 묻지도 만들지도 않는다
$global:calls = @()
& $script *> $null
Assert ($LASTEXITCODE -eq 0 -and @($global:calls | Where-Object { $_ -like 'ssm put*' }).Count -eq 0) '다시 돌려도 바뀌지 않는다'

# 넣다가 실패하면 멈추고 임시 파일을 지운다
$global:store.Remove($orderDb)
$global:failOn = $orderDb
$before = @(Get-ChildItem ([IO.Path]::GetTempPath()) -Directory).Count
$failed = $false
try { & $script -Yes *> $null } catch { $failed = $true }
Assert $failed 'put-parameter 가 실패하면 멈춘다'
Assert (@(Get-ChildItem ([IO.Path]::GetTempPath()) -Directory).Count -eq $before) '실패해도 임시 파일이 남지 않는다'
Write-Host 'OK'
exit 0   # 실패를 흉내 낸 가짜 aws 의 종료 코드가 남지 않게

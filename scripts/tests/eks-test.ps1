# scripts/eks.ps1 이 Git Bash 를 찾고 인자·프로필·종료 코드를 그대로 넘기는지. aws 는 가짜라 계정이 달라 멈춘다
$ErrorActionPreference = 'Stop'
$work = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
try {
  [IO.File]::WriteAllText("$work\aws", "#!/bin/sh`necho `"`$AWS_PROFILE `$*`" >> `"`$CALLS`"`necho 111111111111`n")
  foreach ($tool in 'terraform', 'kubectl', 'helm') { [IO.File]::WriteAllText("$work\$tool", "#!/bin/sh`necho $tool >> `"`$CALLS`"`n") }
  $env:CALLS = "$work\calls"
  $env:PATH = "$work;$env:PATH"
  $script = Join-Path (Split-Path $PSScriptRoot) 'eks.ps1'

  foreach ($action in 'up', 'down') {
    Remove-Item $env:CALLS -ErrorAction SilentlyContinue
    $ErrorActionPreference = 'Continue'   # 5.1 은 네이티브 명령의 stderr 를 오류로 본다
    $out = powershell -NoProfile -ExecutionPolicy Bypass -File $script $action -AccountId 222222222222 -AwsProfile personal 2>&1 | Out-String
    $code = $LASTEXITCODE
    $ErrorActionPreference = 'Stop'
    $calls = @(Get-Content $env:CALLS)
    if ($code -ne 1) { throw "${action}: 종료 코드 $code`n$out" }
    if ($out -notmatch '111111111111' -or $out -notmatch '222222222222') { throw "${action}: 두 계정을 알려 주지 않았다`n$out" }
    if ($calls.Count -ne 1 -or $calls[0] -ne 'personal sts get-caller-identity --query Account --output text') { throw "${action}: 호출이 다르다`n$calls" }
  }
  Write-Host 'OK: eks.ps1'
} finally {
  Remove-Item $work -Recurse -Force
}
exit 0   # 앞에서 일부러 실패시킨 명령의 종료 코드가 남지 않게

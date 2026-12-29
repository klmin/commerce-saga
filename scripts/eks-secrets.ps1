# EKS 비밀값을 AWS 파라미터 스토어(/orderly/eks/)에 처음 한 번 넣는다 (ADR 0065, deploy/README.md "EKS 비밀값")
# 실행 (Windows PowerShell 5.1, 저장소 폴더에서):
#   powershell -ExecutionPolicy Bypass -File scripts\eks-secrets.ps1 -AwsProfile personal
#
# - 만들 이름은 Helm 차트(templates/external-secrets.yaml)에서 읽는다. 서비스를 늘리면 다시 돌린다
# - 이미 있는 파라미터는 덮어쓰지 않는다. 값은 화면·명령 인자·기록에 남기지 않는다(임시 파일로 넘기고 바로 지운다)
# - 이 파일은 UTF-8 BOM 으로 저장한다. BOM 이 없으면 PowerShell 5.1 이 한글을 깨뜨린다
param(
  [string]$AwsProfile = $env:AWS_PROFILE,
  [string]$Region = 'ap-northeast-2',
  [switch]$Yes   # 계정 확인을 묻지 않는다
)
$ErrorActionPreference = 'Stop'
if ($AwsProfile) { $env:AWS_PROFILE = $AwsProfile }
$chart = Join-Path (Split-Path $PSScriptRoot) 'deploy/helm/commerce-saga'

function Assert-Native([string]$What) {
  if ($LASTEXITCODE -ne 0) { throw "$What 실패 (종료 코드 $LASTEXITCODE)" }
}

# PATH 에 없으면 Git for Windows 에 든 openssl 을 쓴다
function Find-OpenSsl {
  $found = Get-Command openssl -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
  if ($found) { return $found.Source }
  $git = Get-Command git -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
  if ($git) {
    $root = Split-Path (Split-Path $git.Source)
    foreach ($path in 'usr/bin/openssl.exe', 'mingw64/bin/openssl.exe') {
      if (Test-Path (Join-Path $root $path)) { return Join-Path $root $path }
    }
  }
  throw 'openssl 을 찾을 수 없다. Git for Windows 를 설치한다'
}

function New-RandomPassword {
  $bytes = New-Object byte[] 32
  $random = [Security.Cryptography.RandomNumberGenerator]::Create()
  try { $random.GetBytes($bytes) } finally { $random.Dispose() }
  return -join ($bytes | ForEach-Object { $_.ToString('x2') })
}

function ConvertTo-Plain([Security.SecureString]$Secure) {
  $pointer = [Runtime.InteropServices.Marshal]::SecureStringToBSTR($Secure)
  try { return [Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer) }
  finally { [Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
}

function Read-Password([string]$Name) {
  Write-Host "$Name : 직접 정한다. 로그인할 때 쓰므로 비밀번호 관리자에 적어 둔다 (영문·숫자·기호 12~64자)"
  while ($true) {
    $first = ConvertTo-Plain (Read-Host '  비밀번호' -AsSecureString)
    $second = ConvertTo-Plain (Read-Host '  한 번 더' -AsSecureString)
    if ($first -cne $second) { Write-Host '  두 값이 다르다. 다시 넣는다'; continue }
    if ($first -cnotmatch '^[\x21-\x7e]{12,64}$') { Write-Host '  영문·숫자·기호(공백 제외) 12~64자로 넣는다'; continue }
    return $first
  }
}

# 만들 파라미터 이름
$rendered = helm template commerce $chart -s templates/external-secrets.yaml `
  --set externalSecrets.enabled=true --set externalSecrets.provider.aws.service=ParameterStore
Assert-Native 'helm template'
$names = @($rendered | ForEach-Object { if ($_ -match '^\s*key: (/orderly/eks/\S+)\s*$') { $Matches[1] } } | Sort-Object -Unique)
if ($names.Count -eq 0) { throw '차트에서 파라미터 이름을 찾지 못했다' }

$account = aws sts get-caller-identity --query Account --output text
Assert-Native 'aws sts get-caller-identity'
$listed = aws ssm describe-parameters --region $Region --output json --query 'Parameters[].Name' `
  --parameter-filters 'Key=Path,Option=Recursive,Values=/orderly/eks'
Assert-Native 'aws ssm describe-parameters'
# 5.1 의 ConvertFrom-Json 은 배열을 한 덩어리로 내보낸다 → 변수에 받은 뒤 센다
$existing = ($listed -join '') | ConvertFrom-Json
$missing = @($names | Where-Object { $existing -notcontains $_ })

Write-Host "계정 $account, 리전 $Region : 필요한 파라미터 $($names.Count)개 중 $($missing.Count)개를 만든다"
if ($missing.Count -eq 0) { Write-Host 'OK: 모두 있다'; exit 0 }
$missing | ForEach-Object { Write-Host "  $_" }
if (-not $Yes) {
  if ((Read-Host '이 계정에 만들까? (y/N)') -ne 'y') { Write-Host '만들지 않았다'; exit 1 }
}

$work = Join-Path ([IO.Path]::GetTempPath()) ([Guid]::NewGuid().ToString('N'))
New-Item -ItemType Directory -Path $work | Out-Null
$file = Join-Path $work 'value'
try {
  foreach ($name in $missing) {
    if ($name -like '*/bootstrap-admin-password') {
      [IO.File]::WriteAllText($file, (Read-Password $name))
    } elseif ($name -like '*-password') {
      [IO.File]::WriteAllText($file, (New-RandomPassword))
    } elseif ($name -like '*-key') {
      & (Find-OpenSsl) genpkey -quiet -algorithm RSA -pkeyopt rsa_keygen_bits:2048 -out $file
      Assert-Native 'openssl genpkey'
      # 서비스는 PKCS#8 만 읽는다
      if ([IO.File]::ReadAllLines($file)[0] -cne '-----BEGIN PRIVATE KEY-----') { throw "$name : PKCS#8 키가 아니다" }
    } else {
      throw "$name : 어떻게 만들지 모르는 이름이다. 이 스크립트에 더한다"
    }
    # --overwrite 를 주지 않는다 → 그 사이 다른 곳에서 만들었으면 실패하고 그 값이 남는다
    aws ssm put-parameter --region $Region --name $name --type SecureString --tier Standard --value "file://$file" --output text | Out-Null
    Assert-Native "aws ssm put-parameter $name"
    Remove-Item $file
    Write-Host "만들었다: $name"
  }
} finally {
  Remove-Item $work -Recurse -Force
}
Write-Host "OK: $($missing.Count)개를 만들었다"

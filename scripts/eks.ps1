# EKS 켜기·끄기를 Windows PowerShell 에서 (deploy/eks/README.md). 저장소 폴더에서:
#   powershell -ExecutionPolicy Bypass -File scripts\eks.ps1 up   -AccountId <계정 번호> -AwsProfile <프로필>
#   powershell -ExecutionPolicy Bypass -File scripts\eks.ps1 down -AccountId <계정 번호> -AwsProfile <프로필>
#
# 하는 일은 scripts/eks-up.sh·eks-down.sh 에 있다. 여기서는 Git for Windows 의 bash 를 찾아 부르기만 한다(PATH 의 bash 는 WSL 일 수 있다)
# 이 파일은 UTF-8 BOM 으로 저장한다. BOM 이 없으면 PowerShell 5.1 이 한글을 깨뜨린다
param(
  [Parameter(Mandatory = $true, Position = 0)][ValidateSet('up', 'down')][string]$Action,
  [Parameter(Mandatory = $true)][string]$AccountId,
  [string]$AwsProfile = $env:AWS_PROFILE
)
$ErrorActionPreference = 'Stop'
if ($AwsProfile) { $env:AWS_PROFILE = $AwsProfile }

$git = Get-Command git -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1
if (-not $git) { throw 'git 이 없다. Git for Windows 를 설치한다' }
# <Git>\cmd\git.exe 또는 <Git>\mingw64\bin\git.exe → <Git>\bin\bash.exe
$dir = Split-Path $git.Source
while ($dir -and -not (Test-Path (Join-Path $dir 'bin\bash.exe'))) { $dir = Split-Path $dir }
if (-not $dir) { throw 'Git for Windows 의 bash 를 찾을 수 없다' }

$script = (Join-Path $PSScriptRoot "eks-$Action.sh").Replace('\', '/')
& (Join-Path $dir 'bin\bash.exe') $script $AccountId
exit $LASTEXITCODE

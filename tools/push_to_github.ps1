# 推送 I:\Projects\YuFanWeather 到 GitHub（走 api.github.com，因为本机 github.com:443 被重置）
# 用法：pwsh -File tools\push_to_github.ps1 -Message "改了什么"
param(
  [string]$Message = "update",
  [string]$Owner = 'f98126',
  [string]$Repo = 'YaotaWeather',
  [string]$Branch = 'main',
  [string]$TokenFile = 'I:\密钥与密码\GitHub_f98126@163.com_20261216.txt'
)

$ErrorActionPreference = 'Stop'
$repoPath = Split-Path -Parent $PSScriptRoot
$token = (Select-String -LiteralPath $TokenFile -Pattern '^ghp_[A-Za-z0-9]+$').Matches.Value | Select-Object -First 1
if (-not $token) { throw "token not found in $TokenFile" }

$api = "https://api.github.com/repos/$Owner/$Repo"
$headers = @{ Authorization = "token $token"; 'User-Agent' = 'yufan-push'; Accept = 'application/vnd.github+json' }

function Api($method, $url, $bodyObj) {
  if ($null -eq $bodyObj) { return Invoke-RestMethod -Method $method -Uri $url -Headers $headers }
  $json = $bodyObj | ConvertTo-Json -Depth 20 -Compress
  $bytes = [System.Text.Encoding]::UTF8.GetBytes($json)
  Invoke-RestMethod -Method $method -Uri $url -Headers $headers -ContentType 'application/json; charset=utf-8' -Body $bytes
}

Set-Location $repoPath

# 远端当前树
$remoteTree = Api 'GET' "$api/git/trees/$Branch" $null
$remoteMap = @{}
foreach ($e in $remoteTree.tree) { $remoteMap[$e.path] = $e }   # 仅顶层；子目录需递归
$remoteFull = Api 'GET' "$api/git/trees/$Branch`?recursive=1" $null
$remoteMap = @{}
foreach ($e in $remoteFull.tree) { if ($e.type -eq 'blob') { $remoteMap[$e.path] = $e.sha } }

$modeMap = @{}
$shaMap = @{}
& git add -A
& git ls-files -s | ForEach-Object {
  $parts = $_ -split "`t"
  $meta = $parts[0] -split ' '
  $modeMap[$parts[1]] = $meta[0]
  $shaMap[$parts[1]] = $meta[1]
}

$files = & git ls-files | Where-Object { $_ -notlike '.github/workflows/*' }
$items = New-Object System.Collections.ArrayList
$changed = 0
foreach ($f in $files) {
  $mode = '100644'; if ($modeMap.ContainsKey($f)) { $mode = $modeMap[$f] }
  $idxSha = $shaMap[$f]
  if ($remoteMap.ContainsKey($f) -and $remoteMap[$f] -eq $idxSha) {
    [void]$items.Add(@{ path = $f; mode = $mode; type = 'blob'; sha = $idxSha })
  } else {
    $tmp = "$env:TEMP\_blob.bin"
    & cmd.exe /c "git cat-file blob $idxSha > `"$tmp`"" | Out-Null
    $b64 = [Convert]::ToBase64String([IO.File]::ReadAllBytes($tmp))
    $r = Api 'POST' "$api/git/blobs" @{ content = $b64; encoding = 'base64' }
    [void]$items.Add(@{ path = $f; mode = $mode; type = 'blob'; sha = $r.sha })
    $changed++
    Write-Host "  uploaded $f"
  }
}
Write-Host "changed files: $changed / $($files.Count)"

if ($changed -eq 0) { Write-Host "nothing to push"; exit 0 }

$tree = Api 'POST' "$api/git/trees" @{ tree = $items.ToArray() }
$cur = Api 'GET' "$api/git/ref/heads/$Branch" $null
$now = (Get-Date).ToUniversalTime().ToString('yyyy-MM-ddTHH:mm:ssZ')
$commit = Api 'POST' "$api/git/commits" @{
  message = $Message
  tree    = $tree.sha
  parents = @($cur.object.sha)
  author  = @{ name = $Owner; email = 'f98126@163.com'; date = $now }
  committer = @{ name = $Owner; email = 'f98126@163.com'; date = $now }
}
Api 'PATCH' "$api/git/refs/heads/$Branch" @{ sha = $commit.sha; force = $true } | Out-Null
Write-Host "pushed: $($commit.sha)  https://github.com/$Owner/$Repo"

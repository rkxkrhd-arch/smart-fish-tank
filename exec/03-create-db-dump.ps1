$ErrorActionPreference = "Stop"

$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot "..")).Path
$outputPath = Join-Path $PSScriptRoot "03-db-dump.sql"
$containerDumpPath = "/tmp/smartfishtank-latest.sql"

Push-Location $repoRoot

try {
    if (-not (Get-Command docker -ErrorAction SilentlyContinue)) {
        throw "Docker 명령을 찾을 수 없습니다. Docker Desktop 또는 Docker Engine을 설치하세요."
    }

    docker info *> $null
    if ($LASTEXITCODE -ne 0) {
        throw "Docker Engine에 연결할 수 없습니다. Docker Desktop 또는 Docker 서비스를 시작하세요."
    }

    if (-not (Test-Path -LiteralPath (Join-Path $repoRoot ".env"))) {
        throw "루트 .env 파일이 없습니다. .env.example을 복사한 뒤 실제 DB 값을 입력하세요."
    }

    $runningServices = @(docker compose ps --status running --services)
    if ($LASTEXITCODE -ne 0 -or $runningServices -notcontains "mysql") {
        throw "mysql 서비스가 실행 중이 아닙니다. 먼저 'docker compose up -d mysql'을 실행하세요."
    }

    docker compose exec -T mysql sh -lc 'mysqldump -uroot -p"$MYSQL_ROOT_PASSWORD" --single-transaction --routines --triggers --events --set-gtid-purged=OFF "$MYSQL_DATABASE" > /tmp/smartfishtank-latest.sql'
    if ($LASTEXITCODE -ne 0) {
        throw "MySQL 덤프 생성에 실패했습니다. 컨테이너 로그와 .env 값을 확인하세요."
    }

    docker cp "sft-mysql:$containerDumpPath" $outputPath
    if ($LASTEXITCODE -ne 0) {
        throw "컨테이너에서 덤프 파일을 복사하지 못했습니다. 컨테이너 이름을 확인하세요."
    }

    if (-not (Test-Path -LiteralPath $outputPath)) {
        throw "덤프 파일이 생성되지 않았습니다."
    }

    $dumpFile = Get-Item -LiteralPath $outputPath
    if ($dumpFile.Length -le 0) {
        throw "생성된 덤프 파일이 비어 있습니다."
    }

    if (-not (Select-String -LiteralPath $outputPath -Pattern "CREATE TABLE" -Quiet)) {
        throw "덤프 파일에서 CREATE TABLE을 찾지 못했습니다. 제출 전에 내용을 확인하세요."
    }

    Write-Host "DB 덤프 생성 완료: $outputPath"
    Write-Host "파일 크기: $($dumpFile.Length) bytes"
    Write-Host "제출 전 개인정보, Push Token, 인증 토큰 포함 여부를 반드시 확인하세요."
}
finally {
    Pop-Location
}

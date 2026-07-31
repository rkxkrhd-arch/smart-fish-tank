# Nginx 리버스프록시 적용 런북 (S15P11E205-64)

`smartfishtank-api.conf` 를 EC2 Nginx 에 적용해 외부 요청을 Spring Boot 백엔드(`127.0.0.1:8081`)의 `/api`·`/actuator` 로 프록시한다.

> **포트 맵 (단일 EC2)**: Jenkins = **8080** · 앱(Spring Boot) = **8081** · nginx 가 `/api` 를 **8081** 로 프록시. (Jenkins 가 8080 을 점유하므로 앱을 8081 로 띄운다.)

- **프론트 서빙 없음**: FE 는 React Native(EAS 빌드). Nginx 는 백엔드 `/api` 프록시 전용이다.
- **SSE 주의**: `/api/v1/tanks/{id}/stream` 은 Server-Sent Events. 해당 location 은 `proxy_buffering off` 로 별도 처리되어 있다(버퍼링되면 실시간 스트림이 깨짐). 이 블록을 지우거나 일반 `/api/` 로 합치지 말 것.

## 사전 준비

- EC2 에 Nginx 설치됨(inactive) — 활성화만 하면 됨
- 앱 컨테이너가 `127.0.0.1:8081` 에서 실행 중일 것 (스켈레톤 -42 + 로컬 docker compose 배포 -65 완료 후)

## 적용 절차

1. 설정 파일 배치
   ```bash
   sudo cp infra/nginx/smartfishtank-api.conf /etc/nginx/sites-available/smartfishtank-api.conf
   ```

2. 플레이스홀더 치환 (`<...>`)
   - `server_name <EC2_PUBLIC_IP_OR_DOMAIN>;` → 실제 EC2 도메인/퍼블릭 IP
   - `upstream` 포트(8081)가 앱 컨테이너 공개 포트와 일치하는지 확인

3. 활성화 (symlink) + 기본 사이트 비활성화
   ```bash
   sudo ln -sf /etc/nginx/sites-available/smartfishtank-api.conf /etc/nginx/sites-enabled/smartfishtank-api.conf
   sudo rm -f /etc/nginx/sites-enabled/default
   ```

4. 문법 검사 → 무중단 reload
   ```bash
   sudo nginx -t
   sudo systemctl reload nginx
   ```

## 검증

```bash
# 헬스체크 (백엔드 기동 후 200)
curl -i http://<EC2_HOST>/actuator/health

# REST API 프록시 확인
curl -i http://<EC2_HOST>/api/v1/...

# SSE 스트림: 헤더에 Content-Type: text/event-stream, 버퍼링 없이 이벤트 수신
curl -N -H "Authorization: Bearer <JWT>" http://<EC2_HOST>/api/v1/tanks/1/stream
```

## 방화벽 / 보안그룹

- EC2 보안그룹 inbound 80(TLS 도입 시 443) 개방.
- 앱 포트 8081 은 외부에 직접 노출하지 말 것 (`127.0.0.1` 바인딩 + Nginx 경유만).
- Jenkins 8080 은 운영정책에 따라 개방(관리 UI). 앱과 포트가 달라 충돌 없음.

## TLS (후순위)

데모는 HTTP(80). 상용/원격 접속은 Let's Encrypt(certbot)로 443 확장 — `smartfishtank-api.conf` 하단 주석 템플릿 참고.

## 스켈레톤(-42) 정합 포인트

`smartfishtank-api.conf` 는 아래 두 가지를 스켈레톤 설정과 맞춰야 한다:

- **포트**: `upstream` 의 `8081` 이 앱 컨테이너 공개 포트(`docker-compose.yml` 의 `SERVER_PORT`/publish)와 일치할 것.
- **context-path**: How_to_Deploy 는 백엔드를 `--server.servlet.context-path=/api` 로 실행한다.
  스켈레톤이 이를 따르면 API·Actuator 가 모두 `/api/...` 아래로 들어와 `location /api` 가 커버한다.
  스켈레톤이 컨트롤러에 `/api/v1` 을 직접 매핑(context-path 미사용)해도 외부 URL 은 동일해 conf 는 그대로 유효하다.

> 참고: 트리거는 Jenkins Job UI 의 **Poll SCM** 이 담당한다(현 구성). Jenkins 는 8080, 앱은 8081 이라 포트 충돌이 없다. GitLab 웹훅(-62) 전환 시엔 Jenkins URL 로 웹훅을 건다.

## 관련

- 파이프라인 골격: 리포 루트 `Jenkinsfile`
- 배포 스테이지(-65): 로컬 `sudo docker compose up -d --build app` (Approach A, 같은 EC2 · SSH 불필요). `backend/Dockerfile`(-42) + 루트 `docker-compose.yml` 착지 후 활성화.

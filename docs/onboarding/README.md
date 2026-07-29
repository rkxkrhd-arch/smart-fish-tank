# 📦 namjun 온보딩 — 여기서 시작

이 폴더에 네가 백엔드 작업을 시작하는 데 필요한 가이드가 다 들어있어. **순서대로** 보면 돼.

## 읽는 순서
1. **`git-flow-guide.md`** — git 흐름·브랜치·커밋 규칙 (먼저 이것부터, 5분)
2. **`species-crud-guide.md`** — 어종 도감 조회 API 실습 (개념+실습 겸용, 이게 메인)

## 내 담당 태스크 (Jira)
| 키 | 내용 | 순서 |
|---|---|---|
| **S15P11E205-105** | 어종 도감 조회 API + 시드 (읽기 전용) | ① 먼저 |
| **S15P11E205-106** | 사육 생물 CRUD (등록·수정·삭제) | ② 105 끝나고 |

## 내 브랜치
`domain-crud-S15P11E205-104` (이미 develop에서 분기·원격에 있음)
```bash
git fetch && git checkout domain-crud-S15P11E205-104 && git pull
```

## 로컬 실행 (앱 띄우기)
```bash
# 워크트리 루트에서 DB·캐시 먼저
docker compose up -d mysql redis
# backend/ 에서 앱 실행
cd backend && ./gradlew bootRun
```
- 서버: `http://localhost:8080`
- API 문서(Swagger): `http://localhost:8080/swagger-ui.html`

## 막히면
명령이 헷갈리거나 에러가 나면 **일단 멈추고 물어봐.** 특히 push/merge 전엔 꼭 확인. 화이팅 🐟

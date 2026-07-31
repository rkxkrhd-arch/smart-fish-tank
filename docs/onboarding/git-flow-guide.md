# Git Flow 가이드 — SmartFishTank 팀 (비전공자용)

> 여러 명이 한 코드베이스에서 동시에 일하려면, 각자 격리된 공간에서 작업하고 나중에 합쳐야 충돌·사고가 안 난다. 그 규칙이 **Git Flow**다. 이 문서대로만 하면 안전하다.

---

## 1. 브랜치 3층 구조

```
master    ← 정본 / 배포용 (직접 건드리지 않음, CI가 자동 배포)
   ▲  (릴리스 시점에만 develop → master)
develop   ← 통합 브랜치 (모두의 "완성된" 작업이 여기 모인다)
   ▲  (MR + 리뷰 + squash 머지)
feature   ← 네 작업 브랜치 (여기선 자유롭게 커밋/푸시)
```

| 브랜치 | 뭐냐 | 규칙 |
|---|---|---|
| **master** | 최종 정본·실서버 배포 | **직접 커밋 절대 금지** |
| **develop** | 통합 브랜치 (앱·CI 기준) | feature에서 **MR로만** 들어옴 |
| **feature** | 네 개인 작업 공간 | 여기선 **마음껏** 커밋/푸시 |

---

## 2. 브랜치 이름 규칙: `{행동}-{토큰ID}`

예) `domain-crud-S15P11E205-104` · `feeder-mqtt-S15P11E205-93`

- **행동** = 뭘 하는지 (`domain-crud`, `feeder-mqtt`…)
- **토큰ID** = Jira 이슈 키 (`S15P11E205-XXX`)
- ⚠️ 이 키가 있어야 **GitLab ↔ Jira 자동 연동**된다 (커밋·MR이 이슈에 자동으로 붙음).

> 네 브랜치는 이미 만들어져 있다: **`domain-crud-S15P11E205-104`** (develop에서 분기·원격 push 완료).

---

## 3. 하루 작업 흐름 (실전)

```bash
# 0) 네 브랜치로 이동 (이미 만들어져 있음)
git fetch
git checkout domain-crud-S15P11E205-104
git pull                                  # 최신 받기

# 1) 작업하고, 자주 커밋
git add .
git commit -m "[be] 어종 도감 조회 API (S15P11E205-105)"

# 2) 내 브랜치에 push (자유롭게, 자주)
git push
```

그리고 기능이 **완성되면**:
```
3) GitLab 웹에서 MR(Merge Request) 생성
   - source(from) = domain-crud-S15P11E205-104
   - target(to)   = develop    ← ★ master 아님!
4) 리뷰 받기 → squash 머지 (여러 커밋이 1개로 합쳐지고 이슈키 유지)
```

---

## 4. 커밋 메시지 규칙 (중요)

```
[분류] 제목 (S15P11E205-XX)
```
- **분류**: `be` / `fe` / `hw` / `ai` / `docs`
- **끝의 이슈키**: 이게 있어야 Jira에 자동 연결. 빠뜨리면 연동 안 됨.
- 예: `[be] 사육 생물 등록 API 추가 (S15P11E205-106)`
- ❌ 커밋 메시지에 `Co-Authored-By: Claude` 넣지 않기 (팀 규칙)

---

## 5. 팀 약속 (꼭 지키기)

- ✅ **내 feature 브랜치엔 자유롭게 push** — 내 브랜치니까 안전.
- ❌ **develop / master 에 직접 커밋 금지** — 항상 feature → MR.
- ✅ **develop 머지는 MR + 리뷰 후** — 혼자 바로 머지하지 않기.
- ❌ **남의 브랜치·develop·master 에 force push 절대 금지.**
- ✅ 커밋 메시지에 **Jira 키** 꼭.

---

## 6. 자주 하는 실수

| 실수 | 바로잡기 |
|---|---|
| develop에서 바로 작업함 | feature 브랜치 먼저 (`git checkout -b ...` 또는 이미 있는 내 브랜치로) |
| 커밋에 이슈키 빠뜨림 | `(S15P11E205-XX)` 꼭 붙이기 |
| MR target을 master로 | **develop**이 맞음 |
| 커밋 전에 뭐 바뀌었나 모름 | `git status` / `git diff` 로 확인하고 커밋 |
| 실수로 커밋함 | push 전이면 `git reset --soft HEAD~1` (되돌리기). 막히면 물어보기 |

---

## 7. 막히면

- 명령이 헷갈리면 **일단 멈추고** 물어봐. `git`은 되돌리기 어려운 게 있어서, push/merge/reset 전에 확인하는 습관이 최고야.
- 네 작업 순서: 이 폴더의 **`README.md`** → **`species-crud-guide.md`** 보고 실습 → 커밋 → push → (완성 후) MR to develop.

# syntax=docker/dockerfile:1

# ---------- build stage ----------
# 래퍼 버전락(8.14.3)을 그대로 사용 → CI/로컬과 동일한 빌드 산출물
FROM eclipse-temurin:21-jdk-jammy AS build
WORKDIR /workspace

# 1) 의존성 레이어 캐시: 빌드 스크립트 먼저 복사 후 워밍업 (코드만 바뀔 때 재다운로드 방지)
COPY gradlew settings.gradle build.gradle ./
COPY gradle ./gradle
RUN chmod +x gradlew && ./gradlew --no-daemon dependencies > /dev/null 2>&1 || true

# 2) 소스 복사 후 bootJar (테스트는 배포 파이프라인에서 별도 → -x test)
COPY src ./src
RUN ./gradlew --no-daemon clean bootJar -x test

# ---------- runtime stage ----------
FROM eclipse-temurin:21-jre-jammy AS runtime
WORKDIR /app

# non-root 실행
RUN groupadd --system app && useradd --system --gid app --home /app app
COPY --from=build /workspace/build/libs/app.jar /app/app.jar
USER app

# 프로파일/DB/Redis/MQTT 값은 compose env(-37 .env)로 주입 — 하드코딩 없음
EXPOSE 8080
ENTRYPOINT ["java", "-jar", "app.jar"]

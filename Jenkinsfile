// SmartFishTank Backend — Jenkins CI/CD Pipeline (Story S15P11E205-47)
//
// 현재 상태(뼈대): Checkout 스테이지만 실제 동작한다.
//   - Build/Test   : S15P11E205-63 — -42 스켈레톤이 develop 에 merge 된 뒤 활성화 (backend/ 기준)
//   - Deploy       : S15P11E205-65 — EC2 SSH 크레덴셜 확보 후 활성화
//   - GitLab 트리거 : S15P11E205-62 — GitLab API 토큰 / GitLab connection 등록 후 활성화
// 위 항목은 크레덴셜/스켈레톤 준비 전까지 TODO 주석으로만 둔다 (활성화 금지).

pipeline {
    agent any

    options {
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 20, unit: 'MINUTES')
        disableConcurrentBuilds()
    }

    // 트리거는 Jenkinsfile 이 아니라 Job UI 의 Poll SCM 이 담당한다(현 구성).
    //   아래 triggers 블록은 주석 유지 — GitLab 웹훅(-62)로 전환 시에만 해제.
    // triggers {
    //     gitlab(triggerOnPush: true, triggerOnMergeRequest: true, branchFilterType: 'All')
    // }

    stages {
        stage('Checkout') {
            steps {
                checkout scm
            }
        }

        stage('Build') {
            steps {
                // TODO(S15P11E205-63): -42 스켈레톤이 develop 에 merge 된 뒤 활성화.
                //   backend/ 디렉토리 기준으로 빌드한다 (How_to_Deploy §6.4.3 의 Maven → Gradle 각색).
                //   산출물: backend/build/libs/*.jar (bootJar; *-plain.jar 아님)
                // dir('backend') {
                //     sh './gradlew clean build'
                // }
                echo 'Build — pending -42 skeleton (backend/). 활성화 전 no-op.'
            }
        }

        stage('Test') {
            steps {
                // TODO(S15P11E205-63): backend/ 스켈레톤 이후 테스트 실행 + 리포트 수집.
                // dir('backend') { sh './gradlew test' }
                // junit 'backend/build/test-results/test/*.xml'
                echo 'Test — pending -42 skeleton. 활성화 전 no-op.'
            }
        }

        stage('Deploy') {
            steps {
                // TODO(S15P11E205-65): 로컬 docker compose 배포 (Approach A — Jenkins·앱 동일 EC2, SSH 불필요).
                //   EC2 Docker 는 snap 설치 → jenkins 유저는 sudo(NOPASSWD) 로 docker 실행.
                //   app 만 재빌드·교체, 인프라(MySQL/Redis/Mosquitto)는 named volume 로 보존.
                //   선행조건: backend/Dockerfile(-42) + repo 루트 docker-compose.yml.
                // sh 'sudo docker compose -f docker-compose.yml up -d --build app'
                echo 'Deploy — pending -42 skeleton(backend/Dockerfile) + compose. 활성화 전 no-op.'
            }
        }
    }

    post {
        // TODO(S15P11E205-62): updateGitlabCommitStatus 로 MR 에 빌드 상태(success/failed) 회신.
        success { echo "Pipeline SUCCESS: ${env.JOB_NAME} #${env.BUILD_NUMBER}" }
        failure { echo "Pipeline FAILURE: ${env.JOB_NAME} #${env.BUILD_NUMBER}" }
        always  { echo "Pipeline result: ${currentBuild.currentResult}" }
    }
}

// SmartFishTank Backend — Jenkins CI/CD Pipeline (Story S15P11E205-47)
//
// 현재 상태: Checkout·Build 활성. Test=no-op(스켈레톤 테스트 없음).
//   - Deploy       : DEPLOY 파라미터 게이트(기본 false) — 수동 검증 후 체크 시에만 배포.
//   - GitLab 트리거 : S15P11E205-62 — 현재는 Job UI Poll SCM 담당(triggers 주석 유지).

pipeline {
    agent any

    options {
        timestamps()
        buildDiscarder(logRotator(numToKeepStr: '20'))
        timeout(time: 20, unit: 'MINUTES')
        disableConcurrentBuilds()
    }

    parameters {
        booleanParam(name: 'DEPLOY', defaultValue: false,
            description: '수동 배포 게이트 — 체크한 빌드에서만 Deploy 실행(기본 스킵)')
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
                // 컴파일 + bootJar 생성. 통합테스트는 Testcontainers(Docker) 의존이라 -x test 로 분리.
                //   산출물: backend/build/libs/app.jar (bootJar; *-plain.jar 아님)
                dir('backend') {
                    sh 'chmod +x gradlew'
                    sh './gradlew clean build -x test'
                }
            }
        }

        stage('Test') {
            steps {
                // 스켈레톤에 테스트 없음 → no-op. 테스트 추가 시 아래 활성화(Testcontainers 필요).
                // dir('backend') { sh './gradlew test' }
                // junit 'backend/build/test-results/test/*.xml'
                echo 'Test — no skeleton tests yet. no-op.'
            }
        }

        stage('Deploy') {
            when { expression { return params.DEPLOY } }   // 기본 false → 스킵. 수동 검증 후에만 배포
            steps {
                // Approach A: Jenkins·앱 동일 EC2, SSH 불필요. snap docker → sudo.
                //   app 만 재빌드·교체, 인프라(mysql/redis)는 named volume 로 보존.
                sh 'sudo docker compose -f docker-compose.yml up -d --build app'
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

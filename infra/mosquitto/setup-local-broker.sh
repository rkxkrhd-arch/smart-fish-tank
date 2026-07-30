#!/usr/bin/env bash
# =============================================================================
# 로컬에서 EC2와 "동일한 ACL(권한)" mosquitto 브로커를 띄운다.
# 목적: "로컬(익명)에선 되는데 EC2(ACL)에선 조용히 죽는" 함정을 로컬에서 미리 잡기.
# 비밀번호는 로컬 전용 더미다. EC2 실제 비번과 무관(레포에 실비번 절대 금지).
# 사용: ./setup-local-broker.sh [로컬더미비번]   (기본 localdev)
# =============================================================================
set -euo pipefail
DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
LOCALPW="${1:-localdev}"

# ── 운영 서버 오작동 방지 ───────────────────────────────────────────────
# 이 스크립트는 개발자 로컬 PC 전용이다.
# EC2 에는 HW팀이 운영하는 smart-fish-mosquitto 가 1883 을 쓰고 있는데,
# 여기서 이걸 띄우면 더미 비번 브로커가 팀 브로커 자리를 차지해
# 라즈베리파이·젯슨의 인증이 전부 깨진다. ACL 이 같아 겉보기엔 정상이라 발견이 늦다.
# -a 로 검사: 누가 팀 브로커를 stop 한 뒤 실행하는 경우까지 잡아야 한다.
if docker ps -a --format '{{.Names}}' | grep -qx 'smart-fish-mosquitto'; then
  echo "❌ 중단: 이 호스트에 팀 운영 브로커(smart-fish-mosquitto)가 있다."
  echo "   이 스크립트는 개발자 로컬 PC 전용이다. 운영 서버에서 실행하지 말 것."
  exit 1
fi

docker rm -f mqtt-local >/dev/null 2>&1 || true

# EC2 브로커와 같은 메이저 버전으로 고정(latest 로 두면 3.x 점프 시 동작이 갈린다).
#
# 컨테이너 안 sh 는 root 로 돌아 acl·passwd 가 root 소유로 생성되는데,
# mosquitto 데몬은 기동 직후 mosquitto 유저로 권한을 떨군다.
# chmod 600 만 걸면 자기 파일을 자기가 못 읽어 종료되므로 chown 이 필요하다.
# password_file 을 먼저 검사하므로 passwd 만 chown 하면 acl 에러가 그다음에 터진다 → 둘 다.
#
# rm -f passwd: mosquitto_passwd -c 는 2.1.2 에서 O_EXCL 이라 기존 파일이 있으면 실패한다.
# docker restart 는 파일시스템을 보존한 채 이 명령을 재실행하므로 이게 없으면 재시작이 안 된다.
docker run -d --name mqtt-local -p 1883:1883 \
  -v "$DIR/acl:/mosquitto/config/acl.src:ro" \
  eclipse-mosquitto:2 sh -c "
    cp /mosquitto/config/acl.src /mosquitto/config/acl &&
    rm -f /mosquitto/config/passwd &&
    mosquitto_passwd -b -c /mosquitto/config/passwd backend_e205 '$LOCALPW' &&
    mosquitto_passwd -b    /mosquitto/config/passwd raspi_e205   '$LOCALPW' &&
    mosquitto_passwd -b    /mosquitto/config/passwd jetson_e205  '$LOCALPW' &&
    mosquitto_passwd -b    /mosquitto/config/passwd frontend_e205_ro '$LOCALPW' &&
    chown mosquitto:mosquitto /mosquitto/config/acl /mosquitto/config/passwd &&
    chmod 600 /mosquitto/config/acl /mosquitto/config/passwd &&
    printf 'listener 1883\nallow_anonymous false\npassword_file /mosquitto/config/passwd\nacl_file /mosquitto/config/acl\n' > /mosquitto/config/local.conf &&
    exec mosquitto -c /mosquitto/config/local.conf
  "

echo "✅ mqtt-local 기동 (localhost:1883, ACL 강제)"
echo "   계정: backend_e205 / raspi_e205 / jetson_e205 / frontend_e205_ro(읽기전용)"
echo "   비번(로컬 더미): $LOCALPW"
echo "   → IntelliJ Run Config 환경변수:"
echo "     MQTT_USERNAME=backend_e205;MQTT_PASSWORD=$LOCALPW;MQTT_CLIENT_ID=be-e205-dev-본인이름"
echo
echo "확인:  docker logs mqtt-local   (running 뜨면 OK)"
echo "정리:  docker rm -f mqtt-local"

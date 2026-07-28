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

docker rm -f mqtt-local >/dev/null 2>&1 || true

docker run -d --name mqtt-local -p 1883:1883 \
  -v "$DIR/acl:/mosquitto/config/acl.src:ro" \
  eclipse-mosquitto sh -c "
    cp /mosquitto/config/acl.src /mosquitto/config/acl && chmod 600 /mosquitto/config/acl &&
    mosquitto_passwd -b -c /mosquitto/config/passwd backend_e205 '$LOCALPW' &&
    mosquitto_passwd -b    /mosquitto/config/passwd raspi_e205   '$LOCALPW' &&
    mosquitto_passwd -b    /mosquitto/config/passwd jetson_e205  '$LOCALPW' &&
    chmod 600 /mosquitto/config/passwd &&
    printf 'listener 1883\nallow_anonymous false\npassword_file /mosquitto/config/passwd\nacl_file /mosquitto/config/acl\n' > /mosquitto/config/local.conf &&
    exec mosquitto -c /mosquitto/config/local.conf
  "

echo "✅ mqtt-local 기동 (localhost:1883, ACL 강제)"
echo "   계정: backend_e205 / raspi_e205 / jetson_e205"
echo "   비번(로컬 더미): $LOCALPW"
echo "   → 앱 로컬 .env: MQTT_USERNAME=backend_e205  MQTT_PASSWORD=$LOCALPW"
echo
echo "확인:  docker logs mqtt-local   (running 뜨면 OK)"
echo "정리:  docker rm -f mqtt-local"

import AsyncStorage from "@react-native-async-storage/async-storage";

// AsyncStorage는 문자열만 저장한다. 숫자 변환을 여기서 흡수한다.
// 키 문자열도 이 파일 밖으로 새어나가지 않게 가둔다.
const USER_ID_KEY = "user_id";
const MY_TANK_ID_KEY = "my_tank_id";
const SENSOR_TANK_ID_KEY = "sensor_tank_id";

/**
 * 서버가 스플래시에서 돌려주는 값.
 *
 * 어항 번호가 둘인 이유는 앱이 보는 어항이 두 개이기 때문이다.
 *   홈·그래프·알림        하드웨어가 달린 어항   sensorTankId
 *   내 어항 정보·합사      온보딩에서 만든 어항   myTankId
 *
 * 번호를 앱에 박아두면 재배포·DB 초기화로 바뀌었을 때 앱을 다시 빌드해야 한다.
 * 그래서 서버가 준 값을 저장해서 쓴다.
 */
export type UserSession = {
  userId: number;
  myTankId: number;
  sensorTankId: number;
};

/**
 * 저장된 user_id를 꺼낸다. 등록 전이거나 값이 깨졌으면 null.
 *
 * 스플래시에서 첫 번째로 부르는 함수라 예외를 던지지 않는다.
 * 읽기에 실패하면 "등록 안 됨"으로 보고 온보딩을 태우는 쪽이,
 * 앱이 죽는 것보다 낫다.
 */
export async function getUserId(): Promise<number | null> {
  return readNumber(USER_ID_KEY);
}

/** 내 어항 번호. 내 어항 정보·합사 화면이 쓴다. 센서 계열은 이 값을 쓰면 안 된다. */
export async function getMyTankId(): Promise<number | null> {
  return readNumber(MY_TANK_ID_KEY);
}

/** 센서 어항 번호. 홈·그래프·알림이 쓴다. 하드웨어가 달린 실제 어항이다. */
export async function getSensorTankId(): Promise<number | null> {
  return readNumber(SENSOR_TANK_ID_KEY);
}

/**
 * 서버가 준 세 값을 저장한다.
 *
 * 온보딩 직후뿐 아니라 존재 확인(GET /users/{id})에 성공했을 때도 부른다.
 * 그 사이 서버에서 어항 번호가 바뀌었을 수 있기 때문이다.
 */
export async function saveSession(session: UserSession): Promise<void> {
  await AsyncStorage.multiSet([
    [USER_ID_KEY, String(session.userId)],
    [MY_TANK_ID_KEY, String(session.myTankId)],
    [SENSOR_TANK_ID_KEY, String(session.sensorTankId)],
  ]);
}

/** 서버에 해당 user_id가 없을 때 지운다. 다음 실행에서 온보딩을 다시 탄다. */
export async function clearSession(): Promise<void> {
  await AsyncStorage.multiRemove([
    USER_ID_KEY,
    MY_TANK_ID_KEY,
    SENSOR_TANK_ID_KEY,
  ]);
}

async function readNumber(key: string): Promise<number | null> {
  try {
    const raw = await AsyncStorage.getItem(key);
    if (raw === null) return null;

    const parsed = Number(raw);
    if (!Number.isInteger(parsed) || parsed <= 0) {
      console.warn(`저장된 ${key} 값이 올바르지 않아 무시합니다: ${raw}`);
      return null;
    }

    return parsed;
  } catch (error) {
    console.warn(`${key}를 읽지 못했습니다.`, error);
    return null;
  }
}

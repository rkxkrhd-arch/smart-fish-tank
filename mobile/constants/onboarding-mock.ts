// 온보딩 입력 기본값.
//
// 어종 목록은 GET /api/v1/species로 받는다. speciesId가 서버 DB의
// AUTO_INCREMENT라 환경마다 달라(흰동가리가 EC2 39, 백엔드 로컬 36)
// 앱에 박아두면 DB를 다시 만들 때 조용히 어긋난다.

export const DEFAULT_SALINITY = "1.023";

export const DEFAULT_CAPACITY = "60";

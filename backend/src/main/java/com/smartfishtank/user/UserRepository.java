package com.smartfishtank.user;

import org.springframework.data.jpa.repository.JpaRepository;

/**
 * 사용자 조회 — 기본 CRUD 만 쓴다.
 *
 * <p>어항을 만들 때 owner_id 가 실제 존재하는 사용자인지 확인하는 용도다.
 * tank.owner_id 에 FK 가 걸려 있어 없는 사용자면 INSERT 가 실패하는데,
 * 그대로 두면 DB 예외가 500 으로 새어 나간다. existsById 로 먼저 걸러
 * 의미 있는 에러를 돌려주기 위함이다.
 *
 * <p>findByEmail 은 로그인(S15P11E205-192) 구현 시 추가한다.
 */
public interface UserRepository extends JpaRepository<User, Long> {
}

package com.smartfishtank.user;

import jakarta.persistence.Entity;
import jakarta.persistence.Enumerated;
import jakarta.persistence.EnumType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 사용자 계정 — user 테이블과 매핑.
 * 컬럼 정의: resources/db/migration/V1__init.sql 9~19행
 *
 * <p>email 에 UNIQUE 제약이 있다(uq_user_email). 중복 가입 판정은 그 제약에 기댄다.
 *
 * <p>V2 시드가 넣은 데모 계정(user_id=1, demo@e205.local)은 password_hash 가 'N/A' 라
 * 어떤 bcrypt 검증과도 일치하지 않는다 — 로그인용이 아니라 소유자 자리를 채우는 자리표시자다.
 */
@Entity
@Table(name = "user")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)   // JPA 전용. 외부에서 빈 객체 생성 차단
@AllArgsConstructor(access = AccessLevel.PRIVATE)    // @Builder 전용
@Builder
public class User {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)  // AUTO_INCREMENT 에 위임
    private Long userId;

    private String email;

    private String passwordHash;

    private String nickname;

    @Enumerated(EnumType.STRING)   // 없으면 기본값 ORDINAL 이라 숫자로 저장된다
    private UserStatus status;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}

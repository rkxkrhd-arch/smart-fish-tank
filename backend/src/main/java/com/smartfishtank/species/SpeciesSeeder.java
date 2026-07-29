package com.smartfishtank.species;

import lombok.RequiredArgsConstructor;
import org.springframework.boot.CommandLineRunner;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;

/**
 * 어종 도감 초기 데이터 심기.
 *
 * <p>앱 부팅 직후 실행된다. 이미 데이터가 있으면 아무것도 하지 않는다
 * (common_name 이 UNIQUE 라 중복 저장 시 부팅이 실패한다).
 */
@Component
@RequiredArgsConstructor
public class SpeciesSeeder implements CommandLineRunner {

    private final MarineSpeciesRepository repository;

    @Override
    public void run(String... args) {
        if (repository.count() > 0) {
            return;
        }

        // BE-NFR-010: 모든 타임스탬프는 UTC 기준. JVM 로컬 시간대(KST)를 쓰면 9시간 어긋난다.
        LocalDateTime now = LocalDateTime.now(ZoneOffset.UTC);

        repository.saveAll(List.of(
                MarineSpecies.builder()
                        .commonName("흰동가리")
                        .scientificName("Amphiprion ocellaris")
                        .minTankLiter(40)
                        .tempMin(new BigDecimal("24.0"))
                        .tempMax(new BigDecimal("27.0"))
                        .phMin(new BigDecimal("8.1"))
                        .phMax(new BigDecimal("8.4"))
                        .salinityMin(new BigDecimal("33.0"))
                        .salinityMax(new BigDecimal("35.0"))
                        .aggression(Aggression.PEACEFUL)
                        .diet(Diet.OMNIVORE)
                        .reefSafe(true)
                        .careLevel(CareLevel.EASY)
                        .careNote("입문자용. 말미잘과 공생한다.")
                        .createdAt(now)
                        .build(),

                MarineSpecies.builder()
                        .commonName("블루탱")
                        .scientificName("Paracanthurus hepatus")
                        .minTankLiter(300)
                        .tempMin(new BigDecimal("24.0"))
                        .tempMax(new BigDecimal("27.0"))
                        .phMin(new BigDecimal("8.1"))
                        .phMax(new BigDecimal("8.4"))
                        .salinityMin(new BigDecimal("33.0"))
                        .salinityMax(new BigDecimal("35.0"))
                        .aggression(Aggression.SEMI_AGGRESSIVE)
                        .diet(Diet.HERBIVORE)
                        .reefSafe(true)
                        .careLevel(CareLevel.MEDIUM)
                        .careNote("넓은 유영 공간이 필요하다. 백점병에 취약.")
                        .createdAt(now)
                        .build(),

                MarineSpecies.builder()
                        .commonName("쏠배감펭")
                        .scientificName("Pterois volitans")
                        .minTankLiter(200)
                        .tempMin(new BigDecimal("24.0"))
                        .tempMax(new BigDecimal("27.0"))
                        .phMin(new BigDecimal("8.1"))
                        .phMax(new BigDecimal("8.4"))
                        .salinityMin(new BigDecimal("33.0"))
                        .salinityMax(new BigDecimal("35.0"))
                        .aggression(Aggression.AGGRESSIVE)
                        .diet(Diet.CARNIVORE)
                        .reefSafe(false)
                        .careLevel(CareLevel.HARD)
                        .careNote("독가시 주의. 소형어와 합사 불가.")
                        .createdAt(now)
                        .build()
        ));
    }
}

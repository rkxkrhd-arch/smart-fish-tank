package com.smartfishtank.sensor.entity;
/*
*
  id           BIGINT AUTO_INCREMENT
  tank_id      BIGINT        NOT NULL
  sensor_type  ENUM(...)     NOT NULL     -- 6값: TEMPERATURE PH AMMONIA WATER_LEVEL SALINITY FRESHWATER_LEVEL
  `value`      DECIMAL(10,4) NOT NULL
  unit         VARCHAR(10)   NOT NULL
  status       VARCHAR(20)   NOT NULL
  measured_at  DATETIME(3)   NOT NULL
  received_at  DATETIME(3)   NOT NULL
*
*
*
*
*
* */


import jakarta.persistence.*;
import lombok.AccessLevel;
import lombok.AllArgsConstructor;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.math.BigDecimal;
import java.time.LocalDateTime;

import static lombok.AccessLevel.*;

@Entity
@Table(name = "sensor_reading")
@Getter
@NoArgsConstructor(access = PROTECTED)
@AllArgsConstructor
public class SensorReading {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "tank_id")
    private Long tankId;

    @Column(name = "sensor_type")
    @Enumerated(EnumType.STRING)
    private SensorType sensorType;

    @Column(name = "`value`")
    private BigDecimal value;
    
    private String unit;
    private String status;

    private LocalDateTime measuredAt;
    private LocalDateTime receivedAt;


}

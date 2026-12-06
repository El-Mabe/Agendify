package com.ocnilentes.mediagenda.modules.appointment.outbound.persistence;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleBlock;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.PrePersist;
import jakarta.persistence.Table;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(name = "schedule_blocks")
public class ScheduleBlockJpaEntity {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "block_date", nullable = false)
    private LocalDate date;

    @Column(name = "start_time")
    private LocalTime startTime;

    @Column(name = "end_time")
    private LocalTime endTime;

    @Enumerated(EnumType.STRING)
    @Column(name = "consultorio", length = 8)
    private Consultorio consultorio;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "created_by", length = 64)
    private String createdBy;

    protected ScheduleBlockJpaEntity() {
    }

    static ScheduleBlockJpaEntity from(ScheduleBlock block) {
        ScheduleBlockJpaEntity entity = new ScheduleBlockJpaEntity();
        entity.id = block.id();
        entity.date = block.date();
        entity.startTime = block.startTime();
        entity.endTime = block.endTime();
        entity.consultorio = block.consultorio();
        entity.reason = block.reason();
        entity.createdAt = block.createdAt();
        entity.createdBy = block.createdBy();
        return entity;
    }

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }

    ScheduleBlock toDomain() {
        return new ScheduleBlock(id, date, startTime, endTime, consultorio, reason, createdAt, createdBy);
    }
}

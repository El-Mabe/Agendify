package com.ocnilentes.mediagenda.modules.appointment.outbound.persistence;

import com.ocnilentes.mediagenda.modules.appointment.domain.model.Consultorio;
import com.ocnilentes.mediagenda.modules.appointment.domain.model.ScheduleException;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;

@Entity
@Table(
        name = "schedule_exceptions",
        uniqueConstraints = @UniqueConstraint(
                name = "uq_schedule_exceptions_office_date",
                columnNames = {"exception_date", "consultorio"}
        )
)
public class ScheduleExceptionJpaEntity {

    @Id
    @Column(name = "id", length = 64, nullable = false)
    private String id;

    @Column(name = "exception_date", nullable = false)
    private LocalDate date;

    @Enumerated(EnumType.STRING)
    @Column(name = "consultorio", length = 8, nullable = false)
    private Consultorio consultorio;

    @Column(name = "start_time", nullable = false)
    private LocalTime startTime;

    @Column(name = "end_time", nullable = false)
    private LocalTime endTime;

    @Column(name = "lunch_start")
    private LocalTime lunchStart;

    @Column(name = "lunch_end")
    private LocalTime lunchEnd;

    @Column(name = "reason", length = 200)
    private String reason;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    @Column(name = "updated_by", length = 64)
    private String updatedBy;

    protected ScheduleExceptionJpaEntity() {
    }

    static ScheduleExceptionJpaEntity from(ScheduleException exception) {
        ScheduleExceptionJpaEntity entity = new ScheduleExceptionJpaEntity();
        entity.id = exception.id();
        entity.date = exception.date();
        entity.consultorio = exception.consultorio();
        entity.startTime = exception.startTime();
        entity.endTime = exception.endTime();
        entity.lunchStart = exception.lunchStart();
        entity.lunchEnd = exception.lunchEnd();
        entity.reason = exception.reason();
        entity.updatedAt = exception.updatedAt();
        entity.updatedBy = exception.updatedBy();
        return entity;
    }

    ScheduleException toDomain() {
        return new ScheduleException(
                id, date, consultorio, startTime, endTime, lunchStart, lunchEnd, reason, updatedAt, updatedBy
        );
    }
}

package com.ocnilentes.mediagenda.modules.patient.outbound.persistence;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

interface SpringDataPatientRepository extends JpaRepository<PatientJpaEntity, String> {

    Optional<PatientJpaEntity> findByCedula(String cedula);

    // Atómico: con dos peticiones simultáneas la segunda no inserta ni falla (no marca la transacción rollback-only).
    @Modifying
    @Query(value = """
            INSERT INTO patients (cedula, full_name, last_phone, follow_up_status, created_at, updated_at)
            VALUES (:cedula, :fullName, :lastPhone, :followUpStatus, :now, :now)
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("cedula") String cedula,
            @Param("fullName") String fullName,
            @Param("lastPhone") String lastPhone,
            @Param("followUpStatus") String followUpStatus,
            @Param("now") Instant now
    );
}

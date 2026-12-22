package com.ocnilentes.mediagenda.modules.patient.outbound.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.ocnilentes.mediagenda.bootstrap.MediAgendaApplication;
import com.ocnilentes.mediagenda.modules.patient.domain.model.FollowUpStatus;
import com.ocnilentes.mediagenda.modules.patient.domain.model.Patient;
import java.time.LocalDate;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(classes = MediAgendaApplication.class)
class JpaPatientRepositoryTest {

    private static final String CEDULA = "1020000001";

    @Autowired
    private JpaPatientRepository repository;

    @Autowired
    private SpringDataPatientRepository springData;

    @Autowired
    private PlatformTransactionManager transactionManager;

    @BeforeEach
    void cleanPatient() {
        springData.findByCedula(CEDULA).ifPresent(springData::delete);
    }

    @Test
    void insertsNewPatient() {
        assertTrue(repository.insertIfAbsent(Patient.basic(CEDULA, "Ana Pérez", "573001112233")));

        assertEquals(
                Patient.basic(CEDULA, "Ana Pérez", "573001112233"),
                repository.findByCedula(CEDULA).orElseThrow()
        );
    }

    @Test
    void neverChangesAnExistingPatient() {
        Patient existing = new Patient(CEDULA, "Ana Perez", "573001112233",
                LocalDate.of(2026, 1, 10), LocalDate.of(2026, 12, 10), FollowUpStatus.ACTIVE);
        repository.save(existing);

        assertFalse(repository.insertIfAbsent(Patient.basic(CEDULA, "Otra Persona", "573009998877")));

        assertEquals(existing, repository.findByCedula(CEDULA).orElseThrow());
    }

    @Test
    void concurrentInsertWaitsAndKeepsTheOuterTransactionUsable() throws Exception {
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);
        CountDownLatch firstInserted = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);

        CompletableFuture<Boolean> first = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            boolean inserted = repository.insertIfAbsent(Patient.basic(CEDULA, "Primera", "573001112233"));
            firstInserted.countDown();
            await(secondStarted);
            pause();
            return inserted;
        }));
        CompletableFuture<Boolean> second = CompletableFuture.supplyAsync(() -> transaction.execute(status -> {
            await(firstInserted);
            secondStarted.countDown();
            boolean inserted = repository.insertIfAbsent(Patient.basic(CEDULA, "Segunda", "573009998877"));
            assertFalse(status.isRollbackOnly());
            // La misma transacción sigue sirviendo (en el panel: eventos y sincronización de la cita).
            assertNotNull(repository.findByCedula(CEDULA).orElseThrow());
            return inserted;
        }));

        assertTrue(first.get(10, TimeUnit.SECONDS));
        assertFalse(second.get(10, TimeUnit.SECONDS));
        assertEquals("Primera", repository.findByCedula(CEDULA).orElseThrow().fullName());
    }

    private static void await(CountDownLatch latch) {
        try {
            assertTrue(latch.await(5, TimeUnit.SECONDS));
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(exception);
        }
    }

    // Da tiempo a que la segunda inserción llegue a la base mientras la primera sigue sin confirmar.
    private static void pause() {
        try {
            Thread.sleep(200);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}

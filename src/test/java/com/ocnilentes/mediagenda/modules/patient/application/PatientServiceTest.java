package com.ocnilentes.mediagenda.modules.patient.application;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ocnilentes.mediagenda.modules.patient.domain.exception.PatientException;
import com.ocnilentes.mediagenda.modules.patient.domain.model.Patient;
import com.ocnilentes.mediagenda.modules.patient.domain.port.PatientRepository;
import org.junit.jupiter.api.Test;

class PatientServiceTest {

    private final PatientRepository repository = mock(PatientRepository.class);
    private final PatientService service = new PatientService(repository, 11);

    @Test
    void registerIfAbsentInsertsNormalizedDataAndNeverSaves() {
        service.registerIfAbsent(" 1012-345678 ", " Ana Perez ", " 573001112233 ");

        verify(repository).insertIfAbsent(Patient.basic("1012345678", "Ana Perez", "573001112233"));
        verify(repository, never()).save(any());
    }

    @Test
    void registerIfAbsentRejectsInvalidData() {
        assertThrows(PatientException.class, () -> service.registerIfAbsent("123", "Ana", "573001112233"));
        assertThrows(PatientException.class, () -> service.registerIfAbsent("1012345678", " ", "573001112233"));
        assertThrows(PatientException.class, () -> service.registerIfAbsent("1012345678", "Ana", null));

        verifyNoInteractions(repository);
    }
}

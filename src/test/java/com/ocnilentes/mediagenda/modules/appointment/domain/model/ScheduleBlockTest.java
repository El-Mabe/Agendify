package com.ocnilentes.mediagenda.modules.appointment.domain.model;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;

class ScheduleBlockTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 2);

    private static ScheduleBlock block(LocalTime start, LocalTime end, Consultorio consultorio) {
        return new ScheduleBlock("id", DAY, start, end, consultorio, null, Instant.now());
    }

    @Test
    void fullDayForBothBlocksEverySlotThatDay() {
        ScheduleBlock block = block(null, null, null);
        assertTrue(block.blocks(Consultorio.A, DAY, LocalTime.of(8, 0)));
        assertTrue(block.blocks(Consultorio.B, DAY, LocalTime.of(17, 40)));
        assertFalse(block.blocks(Consultorio.A, DAY.plusDays(1), LocalTime.of(8, 0)));
    }

    @Test
    void consultorioSpecificBlockIgnoresTheOther() {
        ScheduleBlock block = block(null, null, Consultorio.B);
        assertTrue(block.blocks(Consultorio.B, DAY, LocalTime.of(9, 0)));
        assertFalse(block.blocks(Consultorio.A, DAY, LocalTime.of(9, 0)));
    }

    @Test
    void timeRangeIsStartInclusiveEndExclusive() {
        ScheduleBlock block = block(LocalTime.of(10, 0), LocalTime.of(11, 0), null);
        assertFalse(block.blocks(Consultorio.A, DAY, LocalTime.of(9, 40)));
        assertTrue(block.blocks(Consultorio.A, DAY, LocalTime.of(10, 0)));
        assertTrue(block.blocks(Consultorio.A, DAY, LocalTime.of(10, 40)));
        assertFalse(block.blocks(Consultorio.A, DAY, LocalTime.of(11, 0)));
    }

    @Test
    void rejectsHalfOpenOrInvertedRanges() {
        assertThrows(IllegalArgumentException.class, () -> block(LocalTime.of(10, 0), null, null));
        assertThrows(IllegalArgumentException.class, () -> block(LocalTime.of(10, 0), LocalTime.of(10, 0), null));
    }
}

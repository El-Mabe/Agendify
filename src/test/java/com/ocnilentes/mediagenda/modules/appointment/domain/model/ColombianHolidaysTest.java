package com.ocnilentes.mediagenda.modules.appointment.domain.model;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ColombianHolidaysTest {

    @Test
    void computesAll2026Holidays() {
        Set<LocalDate> expected = Set.of(
                LocalDate.of(2026, 1, 1),
                LocalDate.of(2026, 1, 12),
                LocalDate.of(2026, 3, 23),
                LocalDate.of(2026, 4, 2),
                LocalDate.of(2026, 4, 3),
                LocalDate.of(2026, 5, 1),
                LocalDate.of(2026, 5, 18),
                LocalDate.of(2026, 6, 8),
                LocalDate.of(2026, 6, 15),
                LocalDate.of(2026, 6, 29),
                LocalDate.of(2026, 7, 20),
                LocalDate.of(2026, 8, 7),
                LocalDate.of(2026, 8, 17),
                LocalDate.of(2026, 10, 12),
                LocalDate.of(2026, 11, 2),
                LocalDate.of(2026, 11, 16),
                LocalDate.of(2026, 12, 8),
                LocalDate.of(2026, 12, 25)
        );
        assertEquals(expected, ColombianHolidays.forYear(2026));
    }

    @Test
    void computesAll2027Holidays() {
        Set<LocalDate> expected = Set.of(
                LocalDate.of(2027, 1, 1),
                LocalDate.of(2027, 1, 11),
                LocalDate.of(2027, 3, 22),
                LocalDate.of(2027, 3, 25),
                LocalDate.of(2027, 3, 26),
                LocalDate.of(2027, 5, 1),
                LocalDate.of(2027, 5, 10),
                LocalDate.of(2027, 5, 31),
                LocalDate.of(2027, 6, 7),
                LocalDate.of(2027, 7, 5),
                LocalDate.of(2027, 7, 20),
                LocalDate.of(2027, 8, 7),
                LocalDate.of(2027, 8, 16),
                LocalDate.of(2027, 10, 18),
                LocalDate.of(2027, 11, 1),
                LocalDate.of(2027, 11, 15),
                LocalDate.of(2027, 12, 8),
                LocalDate.of(2027, 12, 25)
        );
        assertEquals(expected, ColombianHolidays.forYear(2027));
    }

    @Test
    void computesEasterSunday() {
        assertEquals(LocalDate.of(2024, 3, 31), ColombianHolidays.easterSunday(2024));
        assertEquals(LocalDate.of(2025, 4, 20), ColombianHolidays.easterSunday(2025));
        assertEquals(LocalDate.of(2026, 4, 5), ColombianHolidays.easterSunday(2026));
        assertEquals(LocalDate.of(2027, 3, 28), ColombianHolidays.easterSunday(2027));
        assertEquals(LocalDate.of(2028, 4, 16), ColombianHolidays.easterSunday(2028));
    }

    @Test
    void isHolidayChecksSingleDates() {
        assertTrue(ColombianHolidays.isHoliday(LocalDate.of(2026, 12, 8)));
        assertFalse(ColombianHolidays.isHoliday(LocalDate.of(2026, 12, 9)));
        assertFalse(ColombianHolidays.isHoliday(null));
    }

    @Test
    void aroundCoversPreviousAndNextTwoYears() {
        Set<LocalDate> holidays = ColombianHolidays.around(LocalDate.of(2026, 12, 5));
        assertTrue(holidays.containsAll(ColombianHolidays.forYear(2025)));
        assertTrue(holidays.containsAll(ColombianHolidays.forYear(2028)));
    }
}

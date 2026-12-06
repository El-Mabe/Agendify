package com.ocnilentes.mediagenda.modules.appointment.domain.model;

import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.MonthDay;
import java.time.temporal.TemporalAdjusters;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * National holidays of Colombia computed from the rules of Ley 51 de 1983 (Ley Emiliani).
 * No external source is needed: every date is derived from the year and Easter Sunday.
 */
public final class ColombianHolidays {

    /** Fixed dates that are never moved. */
    private static final List<MonthDay> FIXED = List.of(
            MonthDay.of(1, 1),   // Año Nuevo
            MonthDay.of(5, 1),   // Día del Trabajo
            MonthDay.of(7, 20),  // Independencia
            MonthDay.of(8, 7),   // Batalla de Boyacá
            MonthDay.of(12, 8),  // Inmaculada Concepción
            MonthDay.of(12, 25)  // Navidad
    );

    /** Fixed dates moved to the next Monday when they do not fall on a Monday. */
    private static final List<MonthDay> MOVED_TO_MONDAY = List.of(
            MonthDay.of(1, 6),   // Reyes Magos
            MonthDay.of(3, 19),  // San José
            MonthDay.of(6, 29),  // San Pedro y San Pablo
            MonthDay.of(8, 15),  // Asunción de la Virgen
            MonthDay.of(10, 12), // Día de la Raza
            MonthDay.of(11, 1),  // Todos los Santos
            MonthDay.of(11, 11)  // Independencia de Cartagena
    );

    private static final Map<Integer, Set<LocalDate>> CACHE = new ConcurrentHashMap<>();

    private ColombianHolidays() {
    }

    public static boolean isHoliday(LocalDate date) {
        return date != null && forYear(date.getYear()).contains(date);
    }

    public static Set<LocalDate> forYear(int year) {
        return CACHE.computeIfAbsent(year, ColombianHolidays::compute);
    }

    /**
     * Holidays from the year before {@code reference} to two years after it. Wide enough for
     * any booking window while keeping the set finite.
     */
    public static Set<LocalDate> around(LocalDate reference) {
        Set<LocalDate> result = new TreeSet<>();
        for (int year = reference.getYear() - 1; year <= reference.getYear() + 2; year++) {
            result.addAll(forYear(year));
        }
        return Set.copyOf(result);
    }

    static LocalDate easterSunday(int year) {
        // Anonymous Gregorian algorithm (Meeus/Jones/Butcher).
        int a = year % 19;
        int b = year / 100;
        int c = year % 100;
        int d = b / 4;
        int e = b % 4;
        int f = (b + 8) / 25;
        int g = (b - f + 1) / 3;
        int h = (19 * a + b - d - g + 15) % 30;
        int i = c / 4;
        int k = c % 4;
        int l = (32 + 2 * e + 2 * i - h - k) % 7;
        int m = (a + 11 * h + 22 * l) / 451;
        int month = (h + l - 7 * m + 114) / 31;
        int day = ((h + l - 7 * m + 114) % 31) + 1;
        return LocalDate.of(year, month, day);
    }

    private static Set<LocalDate> compute(int year) {
        Set<LocalDate> holidays = new TreeSet<>();
        FIXED.forEach(monthDay -> holidays.add(monthDay.atYear(year)));
        MOVED_TO_MONDAY.forEach(monthDay -> holidays.add(nextMonday(monthDay.atYear(year))));

        LocalDate easter = easterSunday(year);
        holidays.add(easter.minusDays(3));               // Jueves Santo
        holidays.add(easter.minusDays(2));               // Viernes Santo
        holidays.add(nextMonday(easter.plusDays(39)));   // Ascensión del Señor
        holidays.add(nextMonday(easter.plusDays(60)));   // Corpus Christi
        holidays.add(nextMonday(easter.plusDays(68)));   // Sagrado Corazón
        return Set.copyOf(holidays);
    }

    private static LocalDate nextMonday(LocalDate date) {
        return date.with(TemporalAdjusters.nextOrSame(DayOfWeek.MONDAY));
    }
}

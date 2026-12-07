package com.ocnilentes.mediagenda.modules.report.application;

import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;

/**
 * A pay week: Saturday to Friday, in clinic time. Salespeople are paid on Saturday for the week that
 * closed the day before.
 */
public record PayWeek(LocalDate start, LocalDate end) {

    public static final DayOfWeek FIRST_DAY = DayOfWeek.SATURDAY;

    /** The pay week that contains the given day. */
    public static PayWeek containing(LocalDate day) {
        LocalDate start = day.with(TemporalAdjusters.previousOrSame(FIRST_DAY));
        return new PayWeek(start, start.plusDays(6));
    }

    /** First instant of the week (Saturday 00:00), inclusive. */
    public Instant startInstant(ZoneId zone) {
        return start.atStartOfDay(zone).toInstant();
    }

    /** First instant after the week (next Saturday 00:00), exclusive. */
    public Instant endInstant(ZoneId zone) {
        return end.plusDays(1).atStartOfDay(zone).toInstant();
    }
}

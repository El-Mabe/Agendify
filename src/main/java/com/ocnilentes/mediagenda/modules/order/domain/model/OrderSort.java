package com.ocnilentes.mediagenda.modules.order.domain.model;

/**
 * Order of a search across all dates, by arrival date. Ties: most recently created first.
 */
public enum OrderSort {
    ARRIVAL_DESC,
    ARRIVAL_ASC
}

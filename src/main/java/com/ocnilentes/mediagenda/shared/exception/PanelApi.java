package com.ocnilentes.mediagenda.shared.exception;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks web panel controllers so {@link PanelApiExceptionHandler} applies to them
 * without changing the error format of the existing endpoints.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface PanelApi {
}

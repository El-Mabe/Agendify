package com.ocnilentes.mediagenda.shared.exception;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marca los controladores del panel web: sus errores usan 422/409 y mensajes en español
 * (ver {@link PanelApiExceptionHandler}), sin cambiar el comportamiento de los endpoints existentes.
 */
@Target(ElementType.TYPE)
@Retention(RetentionPolicy.RUNTIME)
public @interface PanelApi {
}

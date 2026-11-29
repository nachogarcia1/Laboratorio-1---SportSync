package com.sportsync.backend.exception;

import java.util.List;
import java.util.Map;

/**
 * Alguna de las canchas pedidas para un evento no está libre en ese horario. El evento es "todo o nada":
 * no se crea ninguna reserva. Se mapea a HTTP 409 (Conflict) e informa cuáles canchas están ocupadas.
 */
public class EventoNoDisponibleException extends TurnoNoDisponibleException {

    private final List<Map<String, Object>> canchasOcupadas;

    public EventoNoDisponibleException(String mensaje, List<Map<String, Object>> canchasOcupadas) {
        super(mensaje);
        this.canchasOcupadas = canchasOcupadas;
    }

    /** Cada elemento: { id, nombre }. */
    public List<Map<String, Object>> getCanchasOcupadas() {
        return canchasOcupadas;
    }
}

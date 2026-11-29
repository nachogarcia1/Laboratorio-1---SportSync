package com.sportsync.backend.dto;

import com.sportsync.backend.model.admin.MetodoPago;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

/** Pedido de un socio para reservar varias canchas de una sede en el mismo día y horario (un evento). */
public class CrearEventoRequest {

    private Long usuarioId;          // se compara con el JWT: no se confía en él
    private Long sedeId;
    private LocalDate fecha;
    private LocalTime horaInicio;
    private LocalTime horaFin;
    private boolean iluminacion;
    private List<Long> canchaIds;
    private MetodoPago metodo;

    public Long getUsuarioId()           { return usuarioId; }
    public Long getSedeId()              { return sedeId; }
    public LocalDate getFecha()          { return fecha; }
    public LocalTime getHoraInicio()     { return horaInicio; }
    public LocalTime getHoraFin()        { return horaFin; }
    public boolean isIluminacion()       { return iluminacion; }
    public List<Long> getCanchaIds()     { return canchaIds; }
    public MetodoPago getMetodo()        { return metodo; }

    public void setUsuarioId(Long usuarioId)         { this.usuarioId = usuarioId; }
    public void setSedeId(Long sedeId)               { this.sedeId = sedeId; }
    public void setFecha(LocalDate fecha)            { this.fecha = fecha; }
    public void setHoraInicio(LocalTime horaInicio)  { this.horaInicio = horaInicio; }
    public void setHoraFin(LocalTime horaFin)        { this.horaFin = horaFin; }
    public void setIluminacion(boolean iluminacion)  { this.iluminacion = iluminacion; }
    public void setCanchaIds(List<Long> canchaIds)   { this.canchaIds = canchaIds; }
    public void setMetodo(MetodoPago metodo)         { this.metodo = metodo; }
}

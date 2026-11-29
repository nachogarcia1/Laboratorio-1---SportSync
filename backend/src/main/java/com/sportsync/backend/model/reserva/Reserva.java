package com.sportsync.backend.model.reserva;

import com.sportsync.backend.model.admin.EstadoReserva;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.entidades.Usuario;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

@Entity
@Table(name = "reserva")
public class Reserva {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "usuario_id", nullable = false)
    private Usuario usuario;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "cancha_id", nullable = false)
    private Cancha cancha;

    @Column(nullable = false)
    private LocalDate fecha;

    @Column(nullable = false)
    private LocalTime horaInicio;

    @Column(nullable = false)
    private LocalTime horaFin;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoReserva estado = EstadoReserva.ACTIVA;

    @Column(nullable = false)
    private double precioTotal;

    @Column(nullable = false)
    private boolean iluminacion = false;

    @Column(nullable = false)
    private double precioBase;

    @Column(nullable = false)
    private double descuentoAplicado = 0.0;

    @OneToMany(mappedBy = "reserva", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<ReservaEquipamiento> equipamiento;

    /** Identifica el evento de socios al que pertenece (todas las reservas del evento lo comparten). NULL = reserva común. */
    @Column(name = "grupo_evento", length = 36)
    private String grupoEvento;

    public Reserva() {}

    public Long getId()                              { return id; }
    public Usuario getUsuario()                      { return usuario; }
    public Cancha getCancha()                        { return cancha; }
    public LocalDate getFecha()                      { return fecha; }
    public LocalTime getHoraInicio()                 { return horaInicio; }
    public LocalTime getHoraFin()                    { return horaFin; }
    public EstadoReserva getEstado()                 { return estado; }
    public double getPrecioTotal()                   { return precioTotal; }
    public boolean isIluminacion()                   { return iluminacion; }
    public List<ReservaEquipamiento> getEquipamiento() { return equipamiento; }
    public String getGrupoEvento()                   { return grupoEvento; }
    public double getPrecioBase()                            { return precioBase; }
    public double getDescuentoAplicado()                     { return descuentoAplicado; }

    public void setGrupoEvento(String grupoEvento)   { this.grupoEvento = grupoEvento; }
    public void setUsuario(Usuario usuario)          { this.usuario = usuario; }
    public void setCancha(Cancha cancha)             { this.cancha = cancha; }
    public void setFecha(LocalDate fecha)            { this.fecha = fecha; }
    public void setHoraInicio(LocalTime horaInicio)  { this.horaInicio = horaInicio; }
    public void setHoraFin(LocalTime horaFin)        { this.horaFin = horaFin; }
    public void setEstado(EstadoReserva estado)      { this.estado = estado; }
    public void setPrecioTotal(double precioTotal)   { this.precioTotal = precioTotal; }
    public void setIluminacion(boolean iluminacion)  { this.iluminacion = iluminacion; }
    public void setPrecioBase(double precioBase)             { this.precioBase = precioBase; }
    public void setDescuentoAplicado(double d)               { this.descuentoAplicado = d; }

}
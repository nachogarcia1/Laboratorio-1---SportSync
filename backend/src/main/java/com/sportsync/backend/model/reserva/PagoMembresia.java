package com.sportsync.backend.model.reserva;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.sportsync.backend.model.admin.EstadoPago;
import com.sportsync.backend.model.admin.MetodoPago;
import com.sportsync.backend.model.entidades.Usuario;
import jakarta.persistence.*;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

import java.time.LocalDateTime;

/**
 * Pago de la cuota de socio con Mercado Pago (T-36). Es el equivalente de {@link Pago} para una membresía:
 * se crea PENDIENTE al iniciar el checkout y la membresía se activa solo cuando pasa a APROBADO.
 */
@Entity
@Table(name = "pago_membresia")
public class PagoMembresia {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    @JoinColumn(name = "usuario_id", nullable = false)
    @JsonIgnore
    private Usuario usuario;

    @Column(nullable = false)
    private double monto;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MetodoPago metodo = MetodoPago.MERCADO_PAGO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private EstadoPago estado = EstadoPago.PENDIENTE;

    @Column
    private String preferenciaId;

    @Column
    private String proveedorId;

    @Column(nullable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    public PagoMembresia() {}

    @PreUpdate
    public void onUpdate() { this.updatedAt = LocalDateTime.now(); }

    public Long getId()               { return id; }
    @JsonIgnore
    public Usuario getUsuario()       { return usuario; }
    @JsonProperty("usuarioId")
    public Long getUsuarioId()        { return usuario != null ? usuario.getId() : null; }
    public double getMonto()          { return monto; }
    public MetodoPago getMetodo()     { return metodo; }
    public EstadoPago getEstado()     { return estado; }
    public String getPreferenciaId()  { return preferenciaId; }
    public String getProveedorId()    { return proveedorId; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }

    public void setUsuario(Usuario usuario)            { this.usuario = usuario; }
    public void setMonto(double monto)                 { this.monto = monto; }
    public void setMetodo(MetodoPago metodo)           { this.metodo = metodo; }
    public void setEstado(EstadoPago estado)           { this.estado = estado; }
    public void setPreferenciaId(String preferenciaId) { this.preferenciaId = preferenciaId; }
    public void setProveedorId(String proveedorId)     { this.proveedorId = proveedorId; }
}

package com.sportsync.backend.reserva;

import com.sportsync.backend.config.JwtUtil;
import com.sportsync.backend.model.admin.EstadoReserva;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.model.sede.Sede;
import com.sportsync.backend.repository.CanchaRepository;
import com.sportsync.backend.repository.ReservaRepository;
import com.sportsync.backend.repository.SedeRepository;
import com.sportsync.backend.repository.UsuarioRepository;
import com.sportsync.backend.testsupport.BaseDeDatosTemporal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * T-29: el límite de reservas (2 para no socios) cuenta solo las ACTIVAS cuyo turno todavía no terminó.
 * Las canceladas, las pendientes de pago y las pasadas no ocupan cupo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class LimiteReservasVigentesTest {

    private static final BaseDeDatosTemporal BD = BaseDeDatosTemporal.crear("t29lim");
    private static final ZoneId BUENOS_AIRES = ZoneId.of("America/Argentina/Buenos_Aires");

    @DynamicPropertySource
    static void baseTemporal(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", BD::url);
        r.add("spring.datasource.username", BD::usuario);
        r.add("spring.datasource.password", BD::clave);
    }

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired SedeRepository sedeRepo;
    @Autowired CanchaRepository canchaRepo;
    @Autowired UsuarioRepository usuarioRepo;
    @Autowired ReservaRepository reservaRepo;

    private Cancha cancha;
    private int contadorUsuarios = 0;

    @BeforeAll
    void sembrar() throws Exception {
        BD.ejecutarArchivo(BaseDeDatosTemporal.migracion("2026-11-28_10_reserva_sin_solapamiento.sql"));
        Sede sede = new Sede();
        sede.setNombre("Sede de prueba");
        sede.setDireccion("Calle 123");
        sede.setHoraApertura("08:00");
        sede.setHoraCierre("23:00");
        sede = sedeRepo.save(sede);

        Cancha c = new Cancha();
        c.setNombre("Cancha 1");
        c.setTipo(5);
        c.setPrecioBase(10000);
        c.setSede(sede);
        cancha = canchaRepo.save(c);
    }

    private Usuario nuevoUsuario(Rol rol) {
        int n = ++contadorUsuarios;
        Usuario u = new Usuario();
        u.setNombre("Usuario " + n);
        u.setEmail("lim" + n + "@prueba.com");
        u.setPassword("no-importa");
        u.setDni("4000000" + n);
        u.setTelefono("1100000" + n);
        u.setRol(rol);
        u.setVerificado(true);
        return usuarioRepo.save(u);
    }

    private static LocalDate dia(int desdeHoy) {
        return LocalDate.now(BUENOS_AIRES).plusDays(desdeHoy);
    }

    /** Inserta una reserva directo en la base (saltea las validaciones del servicio). */
    private void sembrarReserva(Usuario u, LocalDate fecha, int hora, EstadoReserva estado) {
        Reserva r = new Reserva();
        r.setUsuario(u);
        r.setCancha(cancha);
        r.setFecha(fecha);
        r.setHoraInicio(LocalTime.of(hora, 0));
        r.setHoraFin(LocalTime.of(hora + 1, 0));
        r.setEstado(estado);
        r.setPrecioBase(10000);
        r.setPrecioTotal(10000);
        reservaRepo.save(r);
    }

    private MvcResult iniciarPago(Usuario u, LocalDate fecha, int hora) throws Exception {
        String body = "{\"reserva\":{\"usuarioId\":" + u.getId() + ",\"canchaId\":" + cancha.getId()
                + ",\"fecha\":\"" + fecha + "\",\"horaInicio\":\"" + String.format("%02d:00:00", hora)
                + "\",\"horaFin\":\"" + String.format("%02d:00:00", hora + 1) + "\",\"iluminacion\":false},"
                + "\"metodo\":\"TARJETA_CREDITO\"}";
        return mvc.perform(post("/pagos/iniciar")
                .header("Authorization", "Bearer " + jwtUtil.generarToken(u.getEmail(), u.getRol().name()))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    @Test
    void las_reservas_pasadas_y_las_canceladas_no_ocupan_cupo() throws Exception {
        Usuario u = nuevoUsuario(Rol.NO_SOCIO);
        // 3 turnos que ya pasaron (siguen ACTIVA en la base) y 3 canceladas a futuro
        sembrarReserva(u, dia(-1), 10, EstadoReserva.ACTIVA);
        sembrarReserva(u, dia(-1), 12, EstadoReserva.ACTIVA);
        sembrarReserva(u, dia(-2), 14, EstadoReserva.ACTIVA);
        sembrarReserva(u, dia(1), 10, EstadoReserva.CANCELADA);
        sembrarReserva(u, dia(1), 12, EstadoReserva.CANCELADA);
        sembrarReserva(u, dia(1), 14, EstadoReserva.CANCELADA);

        assertEquals(200, iniciarPago(u, dia(2), 10).getResponse().getStatus(), "la 1.ª vigente debe poder crearse");
        assertEquals(200, iniciarPago(u, dia(2), 12).getResponse().getStatus(), "la 2.ª vigente debe poder crearse");
    }

    @Test
    void con_dos_vigentes_la_tercera_se_rechaza_con_un_mensaje_claro() throws Exception {
        Usuario u = nuevoUsuario(Rol.NO_SOCIO);
        sembrarReserva(u, dia(3), 10, EstadoReserva.ACTIVA);
        sembrarReserva(u, dia(3), 12, EstadoReserva.ACTIVA);

        MvcResult tercera = iniciarPago(u, dia(3), 14);
        assertEquals(400, tercera.getResponse().getStatus(), tercera.getResponse().getContentAsString());
        String msg = tercera.getResponse().getContentAsString();
        assertTrue(msg.contains("límite de 2 reservas vigentes"), msg);
        assertTrue(msg.contains("tenés 2"), msg);
    }

    @Test
    void una_reserva_pendiente_de_pago_no_cuenta_como_activa() throws Exception {
        Usuario u = nuevoUsuario(Rol.NO_SOCIO);
        sembrarReserva(u, dia(6), 10, EstadoReserva.PENDIENTE_PAGO);
        sembrarReserva(u, dia(6), 12, EstadoReserva.PENDIENTE_PAGO);
        sembrarReserva(u, dia(6), 14, EstadoReserva.ACTIVA);
        assertEquals(200, iniciarPago(u, dia(6), 16).getResponse().getStatus());   // 1 activa < 2
    }

    @Test
    void al_cancelar_una_vigente_se_libera_el_cupo() throws Exception {
        Usuario u = nuevoUsuario(Rol.NO_SOCIO);
        sembrarReserva(u, dia(4), 10, EstadoReserva.ACTIVA);
        sembrarReserva(u, dia(4), 12, EstadoReserva.ACTIVA);
        assertEquals(400, iniciarPago(u, dia(4), 14).getResponse().getStatus());

        Reserva primera = reservaRepo.findByUsuarioId(u.getId()).stream()
                .filter(r -> r.getHoraInicio().equals(LocalTime.of(10, 0))).findFirst().orElseThrow();
        primera.setEstado(EstadoReserva.CANCELADA);
        reservaRepo.save(primera);

        assertEquals(200, iniciarPago(u, dia(4), 14).getResponse().getStatus());
    }

    @Test
    void un_socio_puede_tener_hasta_cinco_vigentes() throws Exception {
        Usuario s = nuevoUsuario(Rol.SOCIO);
        for (int h = 9; h < 14; h++) sembrarReserva(s, dia(5), h, EstadoReserva.ACTIVA);   // 5 vigentes
        assertEquals(400, iniciarPago(s, dia(5), 15).getResponse().getStatus());

        sembrarReserva(s, dia(-3), 10, EstadoReserva.ACTIVA);   // una pasada más no cambia nada
        Reserva una = reservaRepo.findByUsuarioId(s.getId()).stream()
                .filter(r -> r.getFecha().equals(dia(5)) && r.getHoraInicio().equals(LocalTime.of(9, 0))).findFirst().orElseThrow();
        una.setEstado(EstadoReserva.CANCELADA);
        reservaRepo.save(una);
        assertEquals(200, iniciarPago(s, dia(5), 15).getResponse().getStatus());
    }
}

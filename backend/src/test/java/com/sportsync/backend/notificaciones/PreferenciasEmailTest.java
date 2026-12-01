package com.sportsync.backend.notificaciones;

import com.sportsync.backend.config.JwtUtil;
import com.sportsync.backend.model.admin.EstadoReserva;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.DescuentoHorario;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.model.sede.Sede;
import com.sportsync.backend.repository.CanchaRepository;
import com.sportsync.backend.repository.DescuentoHorarioRepository;
import com.sportsync.backend.repository.ReservaRepository;
import com.sportsync.backend.repository.SedeRepository;
import com.sportsync.backend.repository.UsuarioRepository;
import com.sportsync.backend.service.EmailService;
import com.sportsync.backend.service.PromocionesScheduler;
import com.sportsync.backend.service.RecordatorioScheduler;
import com.sportsync.backend.testsupport.BaseDeDatosTemporal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * T-30: si el usuario desactiva las promociones (o los recordatorios) desde el perfil, el cambio persiste y los
 * jobs de email no le escriben. Se prueba de punta a punta: PUT por HTTP, lectura y ejecución real de los jobs.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PreferenciasEmailTest {

    private static final BaseDeDatosTemporal BD = BaseDeDatosTemporal.crear("t30pref");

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
    @Autowired DescuentoHorarioRepository descuentoRepo;
    @Autowired PromocionesScheduler promociones;
    @Autowired RecordatorioScheduler recordatorios;
    @MockitoSpyBean EmailService email;

    private Usuario quiere;    // acepta todo
    private Usuario noQuiere;  // lo desactiva desde el perfil por HTTP

    @BeforeAll
    void sembrar() {
        Sede sede = new Sede();
        sede.setNombre("Sede de prueba");
        sede.setDireccion("Calle 123");
        sede.setHoraApertura("08:00");
        sede.setHoraCierre("23:00");
        sede = sedeRepo.save(sede);

        Cancha cancha = new Cancha();
        cancha.setNombre("Cancha 1");
        cancha.setTipo(5);
        cancha.setPrecioBase(10000);
        cancha.setSede(sede);
        cancha = canchaRepo.save(cancha);

        DescuentoHorario dh = new DescuentoHorario();
        dh.setCancha(cancha);
        dh.setHora(LocalTime.of(20, 0));
        dh.setDescuentoActual(0.2);
        dh.setUpdatedAt(LocalDateTime.now());
        descuentoRepo.save(dh);

        quiere = usuario("quiere@prueba.com", "50000001");
        noQuiere = usuario("noquiere@prueba.com", "50000002");

        // los dos ya reservaron en la sede (por eso les corresponden las promociones) y tienen turno mañana
        for (Usuario u : new Usuario[]{quiere, noQuiere}) {
            // "Mañana" es el de Argentina, igual que en el job de recordatorios (no el de la zona de la JVM).
            LocalDate hoy = LocalDate.now(java.time.ZoneId.of("America/Argentina/Buenos_Aires"));
            Reserva historica = reserva(u, cancha, hoy.minusDays(5), 10);
            Reserva manana = reserva(u, cancha, hoy.plusDays(1), u == quiere ? 18 : 19);
            reservaRepo.save(historica);
            reservaRepo.save(manana);
        }
    }

    private Usuario usuario(String mail, String dni) {
        Usuario u = new Usuario();
        u.setNombre(mail);
        u.setEmail(mail);
        u.setPassword("no-importa");
        u.setDni(dni);
        u.setTelefono("11" + dni);
        u.setRol(Rol.NO_SOCIO);
        u.setVerificado(true);
        return usuarioRepo.save(u);
    }

    private Reserva reserva(Usuario u, Cancha c, LocalDate fecha, int hora) {
        Reserva r = new Reserva();
        r.setUsuario(u);
        r.setCancha(c);
        r.setFecha(fecha);
        r.setHoraInicio(LocalTime.of(hora, 0));
        r.setHoraFin(LocalTime.of(hora + 1, 0));
        r.setEstado(EstadoReserva.ACTIVA);
        r.setPrecioBase(10000);
        r.setPrecioTotal(10000);
        return r;
    }

    @BeforeEach
    void limpiarEspia() {
        Mockito.clearInvocations(email);
    }

    private String token(Usuario u) {
        return "Bearer " + jwtUtil.generarToken(u.getEmail(), u.getRol().name());
    }

    private void guardarPreferencias(Usuario u, boolean recordatorios, boolean promos) throws Exception {
        mvc.perform(put("/usuarios/" + u.getId() + "/preferencias")
                        .header("Authorization", token(u))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"recibirRecordatorios\":" + recordatorios + ",\"recibirPromociones\":" + promos + "}"))
                .andExpect(status().isOk());
    }

    @Test
    void por_defecto_el_usuario_recibe_promociones_y_recordatorios() {
        promociones.enviarPromociones();
        recordatorios.enviarRecordatorios();
        verify(email).enviarPromocionesResumen(eq("quiere@prueba.com"), any(), any());
        verify(email).enviarRecordatorio(eq("quiere@prueba.com"), any(), any(), any(), any(), any(), any());
    }

    @Test
    void al_desactivar_las_promociones_la_preferencia_se_guarda_y_se_lee_igual() throws Exception {
        guardarPreferencias(noQuiere, true, false);
        mvc.perform(get("/usuarios/" + noQuiere.getId()).header("Authorization", token(noQuiere)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.recibirPromociones").value(false))
                .andExpect(jsonPath("$.recibirRecordatorios").value(true));
        assertFalse(usuarioRepo.findById(noQuiere.getId()).orElseThrow().isRecibirPromociones());
    }

    @Test
    void con_las_promociones_desactivadas_no_se_manda_el_email_de_promociones() throws Exception {
        guardarPreferencias(noQuiere, true, false);
        promociones.enviarPromociones();
        verify(email, never()).enviarPromocionesResumen(eq("noquiere@prueba.com"), any(), any());
        verify(email).enviarPromocionesResumen(eq("quiere@prueba.com"), any(), any());
    }

    @Test
    void con_los_recordatorios_desactivados_no_se_manda_el_recordatorio_pero_si_las_promociones() throws Exception {
        guardarPreferencias(noQuiere, false, true);
        recordatorios.enviarRecordatorios();
        promociones.enviarPromociones();
        verify(email, never()).enviarRecordatorio(eq("noquiere@prueba.com"), any(), any(), any(), any(), any(), any());
        verify(email).enviarPromocionesResumen(eq("noquiere@prueba.com"), any(), any());
        guardarPreferencias(noQuiere, true, true);
    }
}

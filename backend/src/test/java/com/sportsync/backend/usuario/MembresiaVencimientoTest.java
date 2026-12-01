package com.sportsync.backend.usuario;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sportsync.backend.config.JwtUtil;
import com.sportsync.backend.model.admin.EstadoMembresia;
import com.sportsync.backend.model.admin.Membresia;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.model.sede.Sede;
import com.sportsync.backend.repository.CanchaRepository;
import com.sportsync.backend.repository.MembresiaRepository;
import com.sportsync.backend.repository.ReservaRepository;
import com.sportsync.backend.repository.SedeRepository;
import com.sportsync.backend.repository.UsuarioRepository;
import com.sportsync.backend.service.MembresiaService;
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

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** T-32: una membresía vencida deja de dar beneficios, se muestra como vencida y se puede renovar. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class MembresiaVencimientoTest {

    private static final BaseDeDatosTemporal BD = BaseDeDatosTemporal.crear("t32mem");
    private static final ObjectMapper JSON = new ObjectMapper();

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
    @Autowired MembresiaRepository membresiaRepo;
    @Autowired ReservaRepository reservaRepo;
    @Autowired MembresiaService membresias;

    private Cancha cancha;
    private Usuario admin;
    private int contador = 0;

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
        admin = usuario(Rol.ADMIN);
    }

    private Usuario usuario(Rol rol) {
        int n = ++contador;
        Usuario u = new Usuario();
        u.setNombre(rol + " " + n);
        u.setEmail("mem" + n + "@prueba.com");
        u.setPassword("no-importa");
        u.setDni("9000000" + n);
        u.setTelefono("1190000" + n);
        u.setRol(rol);
        u.setVerificado(true);
        return usuarioRepo.save(u);
    }

    /** Un socio cuya membresía vence dentro de {@code dias} días (negativo = ya venció). */
    private Usuario socioQueVenceEn(int dias) {
        Usuario u = usuario(Rol.SOCIO);
        Membresia m = new Membresia();
        m.setUsuario(u);
        m.setFechaInicio(membresias.hoy().minusYears(1).plusDays(dias));
        m.setFechaVencimiento(membresias.hoy().plusDays(dias));
        m.setEstado(EstadoMembresia.ACTIVA);
        membresiaRepo.save(m);
        return u;
    }

    private String token(Usuario u) {
        return "Bearer " + jwtUtil.generarToken(u.getEmail(), u.getRol().name());
    }

    private Rol rolEnBase(Usuario u) {
        return usuarioRepo.findById(u.getId()).orElseThrow().getRol();
    }

    private JsonNode estado(Usuario consulta, Usuario de) throws Exception {
        MvcResult r = mvc.perform(get("/usuarios/" + de.getId() + "/membresia").header("Authorization", token(consulta))).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return JSON.readTree(r.getResponse().getContentAsString());
    }

    // ── El job ────────────────────────────────────────────────────────────────

    @Test
    void el_job_pasa_a_no_socio_solo_a_quienes_tienen_la_membresia_vencida() {
        Usuario vencida = socioQueVenceEn(-1);
        Usuario venceHoy = socioQueVenceEn(0);
        Usuario vigente = socioQueVenceEn(10);

        assertTrue(membresias.vencerVencidas() >= 1);

        assertEquals(Rol.NO_SOCIO, rolEnBase(vencida));
        assertEquals(Rol.SOCIO, rolEnBase(venceHoy), "vence 'hasta' ese día: hoy todavía es socio");
        assertEquals(Rol.SOCIO, rolEnBase(vigente));
    }

    // ── Estado que ve el usuario ──────────────────────────────────────────────

    @Test
    void el_estado_distingue_vigente_vencida_y_sin_membresia() throws Exception {
        Usuario vigente = socioQueVenceEn(10);
        JsonNode v = estado(vigente, vigente);
        assertEquals("VIGENTE", v.get("estado").asText());
        assertEquals(10, v.get("diasRestantes").asInt());
        assertEquals(membresias.hoy().plusDays(10).toString(), v.get("fechaVencimiento").asText());
        assertEquals("SOCIO", v.get("rol").asText());

        Usuario vencida = socioQueVenceEn(-3);
        JsonNode x = estado(vencida, vencida);
        assertEquals("VENCIDA", x.get("estado").asText());
        assertEquals(membresias.hoy().minusDays(3).toString(), x.get("fechaVencimiento").asText());
        assertEquals("NO_SOCIO", x.get("rol").asText(), "al consultarlo ya se aplica el vencimiento");
        assertEquals(Rol.NO_SOCIO, rolEnBase(vencida));

        Usuario nunca = usuario(Rol.NO_SOCIO);
        assertEquals("SIN_MEMBRESIA", estado(nunca, nunca).get("estado").asText());
    }

    @Test
    void nadie_puede_ver_la_membresia_de_otro_usuario_salvo_un_admin() throws Exception {
        Usuario dueño = socioQueVenceEn(5);
        Usuario otro = usuario(Rol.NO_SOCIO);
        assertEquals(403, mvc.perform(get("/usuarios/" + dueño.getId() + "/membresia").header("Authorization", token(otro)))
                .andReturn().getResponse().getStatus());
        assertEquals("VIGENTE", estado(admin, dueño).get("estado").asText());
    }

    // ── Los beneficios dejan de aplicarse ─────────────────────────────────────

    @Test
    void una_reserva_de_un_socio_vencido_ya_no_lleva_el_descuento() throws Exception {
        Usuario vencido = socioQueVenceEn(-2);   // el job todavía no corrió: en la base sigue siendo SOCIO
        assertEquals(Rol.SOCIO, rolEnBase(vencido));

        String body = "{\"reserva\":{\"usuarioId\":" + vencido.getId() + ",\"canchaId\":" + cancha.getId()
                + ",\"fecha\":\"" + membresias.hoy().plusDays(2) + "\",\"horaInicio\":\"10:00:00\",\"horaFin\":\"11:00:00\","
                + "\"iluminacion\":false},\"metodo\":\"TARJETA_CREDITO\"}";
        MvcResult r = mvc.perform(post("/pagos/iniciar").header("Authorization", token(vencido))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());

        Reserva reserva = reservaRepo.findByUsuarioId(vencido.getId()).get(0);
        assertEquals(10000.0, reserva.getPrecioTotal(), 0.01, "precio completo, sin el 10 % de socio");
        assertEquals(Rol.NO_SOCIO, rolEnBase(vencido));
    }

    @Test
    void un_socio_vigente_sigue_recibiendo_el_descuento() throws Exception {
        Usuario vigente = socioQueVenceEn(30);
        String body = "{\"reserva\":{\"usuarioId\":" + vigente.getId() + ",\"canchaId\":" + cancha.getId()
                + ",\"fecha\":\"" + membresias.hoy().plusDays(3) + "\",\"horaInicio\":\"10:00:00\",\"horaFin\":\"11:00:00\","
                + "\"iluminacion\":false},\"metodo\":\"TARJETA_CREDITO\"}";
        assertEquals(200, mvc.perform(post("/pagos/iniciar").header("Authorization", token(vigente))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus());
        assertEquals(9000.0, reservaRepo.findByUsuarioId(vigente.getId()).get(0).getPrecioTotal(), 0.01);
    }

    // ── Renovar ───────────────────────────────────────────────────────────────

    @Test
    void un_socio_vencido_puede_renovar_la_membresia() throws Exception {
        Usuario vencido = socioQueVenceEn(-5);
        String tarjeta = "{\"titular\":\"Test\",\"numero\":\"4111111111111111\",\"cvv\":\"123\","
                + "\"vencimiento\":\"12/45\",\"tipo\":\"TARJETA_CREDITO\"}";
        MvcResult r = mvc.perform(put("/usuarios/" + vencido.getId() + "/acreditar").header("Authorization", token(vencido))
                .contentType(MediaType.APPLICATION_JSON).content(tarjeta)).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());

        JsonNode nuevo = estado(vencido, vencido);
        assertEquals("VIGENTE", nuevo.get("estado").asText());
        assertEquals("SOCIO", nuevo.get("rol").asText());
        assertEquals(membresias.hoy().plusYears(1).toString(), nuevo.get("fechaVencimiento").asText());
    }

    // ── Panel del admin ───────────────────────────────────────────────────────

    @Test
    void el_admin_ve_el_estado_de_la_membresia_de_cada_usuario() throws Exception {
        Usuario vigente = socioQueVenceEn(20);
        Usuario vencida = socioQueVenceEn(-1);

        MvcResult r = mvc.perform(get("/usuarios/membresias").header("Authorization", token(admin))).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode mapa = JSON.readTree(r.getResponse().getContentAsString());
        assertEquals("VIGENTE", mapa.get(String.valueOf(vigente.getId())).get("estado").asText());
        assertEquals("VENCIDA", mapa.get(String.valueOf(vencida.getId())).get("estado").asText());

        assertEquals(403, mvc.perform(get("/usuarios/membresias").header("Authorization", token(vigente)))
                .andReturn().getResponse().getStatus());
    }
}

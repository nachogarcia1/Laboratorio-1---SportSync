package com.sportsync.backend.reserva;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sportsync.backend.config.JwtUtil;
import com.sportsync.backend.model.admin.EstadoPago;
import com.sportsync.backend.model.admin.EstadoReserva;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.model.sede.Sede;
import com.sportsync.backend.repository.CanchaRepository;
import com.sportsync.backend.repository.PagoRepository;
import com.sportsync.backend.repository.ReservaRepository;
import com.sportsync.backend.repository.SedeRepository;
import com.sportsync.backend.repository.UsuarioRepository;
import com.sportsync.backend.service.ExpiracionReservasService;
import com.sportsync.backend.testsupport.BaseDeDatosTemporal;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/**
 * T-35: un socio reserva varias canchas de una sede para el mismo día y horario (evento). Todo o nada, un solo
 * pago por el total, no cuenta contra el límite de reservas y cancelar una cancha cancela el evento completo.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReservaEventoTest {

    private static final BaseDeDatosTemporal BD = BaseDeDatosTemporal.crear("t35evt");
    private static final ZoneId BUENOS_AIRES = ZoneId.of("America/Argentina/Buenos_Aires");
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int CANCHAS = 6;

    @DynamicPropertySource
    static void baseTemporal(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", BD::url);
        r.add("spring.datasource.username", BD::usuario);
        r.add("spring.datasource.password", BD::clave);
    }

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired JdbcTemplate jdbc;
    @Autowired SedeRepository sedeRepo;
    @Autowired CanchaRepository canchaRepo;
    @Autowired UsuarioRepository usuarioRepo;
    @Autowired ReservaRepository reservaRepo;
    @Autowired PagoRepository pagoRepo;
    @Autowired ExpiracionReservasService expiracion;

    private Long sedeId;
    private Long otraSedeCanchaId;
    private final List<Long> canchaIds = new ArrayList<>();
    private int contador = 0;

    @BeforeAll
    void sembrar() throws Exception {
        BD.ejecutarArchivo(BaseDeDatosTemporal.migracion("2026-11-28_10_reserva_sin_solapamiento.sql"));

        Sede sede = nuevaSede("Sede del evento");
        sedeId = sede.getId();
        for (int i = 1; i <= CANCHAS; i++) canchaIds.add(nuevaCancha(sede, "Cancha " + i).getId());
        otraSedeCanchaId = nuevaCancha(nuevaSede("Otra sede"), "Cancha ajena").getId();
    }

    private Sede nuevaSede(String nombre) {
        Sede s = new Sede();
        s.setNombre(nombre);
        s.setDireccion("Calle 123");
        s.setHoraApertura("08:00");
        s.setHoraCierre("23:00");
        return sedeRepo.save(s);
    }

    private Cancha nuevaCancha(Sede sede, String nombre) {
        Cancha c = new Cancha();
        c.setNombre(nombre);
        c.setTipo(5);
        c.setPrecioBase(10000);
        c.setSede(sede);
        return canchaRepo.save(c);
    }

    private Usuario usuario(Rol rol) {
        int n = ++contador;
        Usuario u = new Usuario();
        u.setNombre(rol + " " + n);
        u.setEmail("evt" + n + "@prueba.com");
        u.setPassword("no-importa");
        u.setDni("8000000" + n);
        u.setTelefono("1180000" + n);
        u.setRol(rol);
        u.setVerificado(true);
        return usuarioRepo.save(u);
    }

    private static LocalDate dia(int desdeHoy) {
        return LocalDate.now(BUENOS_AIRES).plusDays(desdeHoy);
    }

    private String token(Usuario u) {
        return "Bearer " + jwtUtil.generarToken(u.getEmail(), u.getRol().name());
    }

    private MvcResult crearEvento(Usuario u, List<Long> canchas, LocalDate fecha, int hora, String metodo) throws Exception {
        String body = "{\"usuarioId\":" + u.getId() + ",\"sedeId\":" + sedeId
                + ",\"fecha\":\"" + fecha + "\",\"horaInicio\":\"" + String.format("%02d:00:00", hora)
                + "\",\"horaFin\":\"" + String.format("%02d:00:00", hora + 1) + "\""
                + ",\"canchaIds\":" + canchas + ",\"metodo\":\"" + metodo + "\"}";
        return mvc.perform(post("/pagos/evento/iniciar").header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private MvcResult pagarConTarjeta(Usuario u, long reservaId) throws Exception {
        String body = "{\"titular\":\"Test\",\"numero\":\"4111111111111111\",\"cvv\":\"123\","
                + "\"vencimiento\":\"12/45\",\"tipo\":\"TARJETA_CREDITO\"}";
        return mvc.perform(post("/pagos/tarjeta?reservaId=" + reservaId).header("Authorization", token(u))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private List<Reserva> delDia(LocalDate fecha, int hora) {
        return reservaRepo.findAll().stream()
                .filter(r -> r.getFecha().equals(fecha) && r.getHoraInicio().equals(LocalTime.of(hora, 0)))
                .filter(r -> r.getGrupoEvento() != null)
                .toList();
    }

    private JsonNode json(MvcResult r) throws Exception {
        return JSON.readTree(r.getResponse().getContentAsString());
    }

    // ── Crear el evento ───────────────────────────────────────────────────────

    @Test
    void un_socio_reserva_varias_canchas_y_quedan_pendientes_del_mismo_grupo_con_un_pago_cada_una() throws Exception {
        Usuario socio = usuario(Rol.SOCIO);
        MvcResult r = crearEvento(socio, canchaIds.subList(0, 3), dia(2), 18, "TARJETA_CREDITO");
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());

        JsonNode res = json(r);
        assertEquals(3, res.get("reservaIds").size());
        assertTrue(res.get("initPoint").asText().contains("/pago/tarjeta?reserva=" + res.get("reservaId").asLong()));
        // 3 canchas de $10.000 con el 10 % de socio
        assertEquals(27000.0, res.get("total").asDouble(), 0.01);

        List<Reserva> reservas = delDia(dia(2), 18);
        assertEquals(3, reservas.size());
        assertEquals(1, reservas.stream().map(Reserva::getGrupoEvento).distinct().count(), "comparten el grupo");
        assertTrue(reservas.stream().allMatch(x -> x.getEstado() == EstadoReserva.PENDIENTE_PAGO));
        assertTrue(reservas.stream().allMatch(x -> pagoRepo.findByReservaId(x.getId()).isPresent()));
    }

    @Test
    void un_no_socio_no_puede_reservar_un_evento() throws Exception {
        Usuario comun = usuario(Rol.NO_SOCIO);
        assertEquals(403, crearEvento(comun, canchaIds.subList(0, 2), dia(3), 18, "TARJETA_CREDITO").getResponse().getStatus());
        assertEquals(0, delDia(dia(3), 18).size());
    }

    @Test
    void un_socio_no_puede_armar_un_evento_a_nombre_de_otro_usuario() throws Exception {
        Usuario atacante = usuario(Rol.SOCIO);
        Usuario victima = usuario(Rol.SOCIO);
        String body = "{\"usuarioId\":" + victima.getId() + ",\"sedeId\":" + sedeId + ",\"fecha\":\"" + dia(3)
                + "\",\"horaInicio\":\"20:00:00\",\"horaFin\":\"21:00:00\",\"canchaIds\":[" + canchaIds.get(0)
                + "],\"metodo\":\"TARJETA_CREDITO\"}";
        int status = mvc.perform(post("/pagos/evento/iniciar").header("Authorization", token(atacante))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn().getResponse().getStatus();
        assertEquals(403, status);
    }

    @Test
    void es_todo_o_nada_si_una_cancha_esta_ocupada_no_se_crea_ninguna_y_se_informa_cual() throws Exception {
        Usuario otro = usuario(Rol.SOCIO);
        assertEquals(200, crearEvento(otro, List.of(canchaIds.get(1)), dia(4), 19, "TARJETA_CREDITO").getResponse().getStatus());

        Usuario socio = usuario(Rol.SOCIO);
        MvcResult r = crearEvento(socio, canchaIds.subList(0, 3), dia(4), 19, "TARJETA_CREDITO");
        assertEquals(409, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        JsonNode ocupadas = json(r).get("canchasOcupadas");
        assertEquals(1, ocupadas.size());
        assertEquals(canchaIds.get(1), ocupadas.get(0).get("id").asLong());
        assertEquals("Cancha 2", ocupadas.get(0).get("nombre").asText());

        // la única reserva de ese horario sigue siendo la del otro socio
        assertEquals(1, delDia(dia(4), 19).size());
    }

    @Test
    void pedidos_simultaneos_por_las_mismas_canchas_dejan_un_solo_evento_completo() throws Exception {
        int competidores = 4;
        List<Usuario> socios = new ArrayList<>();
        for (int i = 0; i < competidores; i++) socios.add(usuario(Rol.SOCIO));

        ExecutorService pool = Executors.newFixedThreadPool(competidores);
        CountDownLatch largada = new CountDownLatch(1);
        List<Future<Integer>> resultados = new ArrayList<>();
        try {
            for (Usuario s : socios) {
                resultados.add(pool.submit(() -> {
                    largada.await();
                    return crearEvento(s, canchaIds.subList(0, 4), dia(5), 20, "TARJETA_CREDITO").getResponse().getStatus();
                }));
            }
            largada.countDown();
            int ok = 0, conflicto = 0;
            List<Integer> otros = new ArrayList<>();
            for (Future<Integer> f : resultados) {
                int st = f.get(60, TimeUnit.SECONDS);
                if (st == 200) ok++; else if (st == 409) conflicto++; else otros.add(st);
            }
            assertEquals(1, ok, "un solo evento debe ganar");
            assertEquals(competidores - 1, conflicto);
            assertTrue(otros.isEmpty(), "ningún pedido debe terminar en 500 u otro código: " + otros);
        } finally {
            pool.shutdownNow();
        }
        assertEquals(4, delDia(dia(5), 20).size(), "quedan las 4 canchas del evento ganador, sin reservas sueltas");
    }

    @Test
    void se_rechazan_canchas_de_otra_sede_y_la_lista_vacia() throws Exception {
        Usuario socio = usuario(Rol.SOCIO);
        assertEquals(400, crearEvento(socio, List.of(canchaIds.get(0), otraSedeCanchaId), dia(6), 18, "TARJETA_CREDITO").getResponse().getStatus());
        assertEquals(400, crearEvento(socio, List.of(), dia(6), 18, "TARJETA_CREDITO").getResponse().getStatus());
        assertEquals(0, delDia(dia(6), 18).size());
    }

    // ── Pago único ────────────────────────────────────────────────────────────

    @Test
    void un_solo_pago_con_tarjeta_confirma_todas_las_canchas_del_evento() throws Exception {
        Usuario socio = usuario(Rol.SOCIO);
        long principal = json(crearEvento(socio, canchaIds.subList(0, 3), dia(7), 18, "TARJETA_CREDITO")).get("reservaId").asLong();

        MvcResult pago = pagarConTarjeta(socio, principal);
        assertEquals(200, pago.getResponse().getStatus(), pago.getResponse().getContentAsString());

        List<Reserva> reservas = delDia(dia(7), 18);
        assertEquals(3, reservas.size());
        assertTrue(reservas.stream().allMatch(x -> x.getEstado() == EstadoReserva.ACTIVA), "todas ACTIVA");
        assertTrue(reservas.stream().allMatch(x -> pagoRepo.findByReservaId(x.getId()).orElseThrow().getEstado() == EstadoPago.APROBADO));

        // un segundo cobro del mismo evento se rechaza
        assertEquals(400, pagarConTarjeta(socio, principal).getResponse().getStatus());
    }

    // ── Límite de reservas ────────────────────────────────────────────────────

    @Test
    void las_reservas_de_un_evento_no_cuentan_contra_el_limite() throws Exception {
        Usuario socio = usuario(Rol.SOCIO);
        long principal = json(crearEvento(socio, canchaIds, dia(8), 18, "TARJETA_CREDITO")).get("reservaId").asLong();
        assertEquals(200, pagarConTarjeta(socio, principal).getResponse().getStatus());
        assertEquals(CANCHAS, delDia(dia(8), 18).stream().filter(r -> r.getEstado() == EstadoReserva.ACTIVA).count());

        // 6 reservas activas (más que el tope de 5 de un socio) y aun así puede hacer una reserva común
        String body = "{\"reserva\":{\"usuarioId\":" + socio.getId() + ",\"canchaId\":" + canchaIds.get(0)
                + ",\"fecha\":\"" + dia(9) + "\",\"horaInicio\":\"10:00:00\",\"horaFin\":\"11:00:00\","
                + "\"iluminacion\":false},\"metodo\":\"TARJETA_CREDITO\"}";
        MvcResult comun = mvc.perform(post("/pagos/iniciar").header("Authorization", token(socio))
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
        assertEquals(200, comun.getResponse().getStatus(), comun.getResponse().getContentAsString());
    }

    // ── Cancelar y vencer ─────────────────────────────────────────────────────

    @Test
    void cancelar_una_reserva_del_evento_cancela_el_evento_completo() throws Exception {
        Usuario socio = usuario(Rol.SOCIO);
        long principal = json(crearEvento(socio, canchaIds.subList(0, 3), dia(10), 18, "TARJETA_CREDITO")).get("reservaId").asLong();
        assertEquals(200, pagarConTarjeta(socio, principal).getResponse().getStatus());

        Reserva una = delDia(dia(10), 18).get(1);
        MvcResult r = mvc.perform(put("/reservas/" + una.getId() + "/cancelar").header("Authorization", token(socio))
                .contentType(MediaType.APPLICATION_JSON).content("{}")).andReturn();
        assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());

        assertTrue(delDia(dia(10), 18).stream().allMatch(x -> x.getEstado() == EstadoReserva.CANCELADA),
                "todas las canchas del evento quedan canceladas");

        // y las canchas se pueden volver a reservar
        assertEquals(200, crearEvento(usuario(Rol.SOCIO), canchaIds.subList(0, 3), dia(10), 18, "TARJETA_CREDITO").getResponse().getStatus());
    }

    @Test
    void un_evento_sin_pagar_vence_completo_y_libera_todas_las_canchas() throws Exception {
        Usuario socio = usuario(Rol.SOCIO);
        assertEquals(200, crearEvento(socio, canchaIds.subList(0, 3), dia(11), 18, "TARJETA_CREDITO").getResponse().getStatus());

        for (Reserva r : delDia(dia(11), 18)) {
            jdbc.update("UPDATE pago SET created_at = now() - interval '20 minutes' WHERE reserva_id = ?", r.getId());
        }
        expiracion.expirarVencidas();

        assertTrue(delDia(dia(11), 18).stream().allMatch(x -> x.getEstado() == EstadoReserva.CANCELADA));
        assertEquals(200, crearEvento(usuario(Rol.SOCIO), canchaIds.subList(0, 3), dia(11), 18, "TARJETA_CREDITO").getResponse().getStatus());
    }

    // ── Disponibilidad ────────────────────────────────────────────────────────

    @Test
    void la_disponibilidad_marca_las_canchas_ocupadas_y_es_solo_para_socios() throws Exception {
        Usuario socio = usuario(Rol.SOCIO);
        assertEquals(200, crearEvento(socio, List.of(canchaIds.get(2)), dia(12), 18, "TARJETA_CREDITO").getResponse().getStatus());

        String url = "/reservas/evento/disponibilidad?sedeId=" + sedeId + "&fecha=" + dia(12)
                + "&horaInicio=18:00:00&horaFin=19:00:00";
        MvcResult ok = mvc.perform(get(url).header("Authorization", token(socio))).andReturn();
        assertEquals(200, ok.getResponse().getStatus(), ok.getResponse().getContentAsString());
        JsonNode filas = json(ok);
        assertEquals(CANCHAS, filas.size());
        for (JsonNode f : filas) {
            boolean esLaOcupada = f.get("canchaId").asLong() == canchaIds.get(2);
            assertEquals(!esLaOcupada, f.get("libre").asBoolean(), f.toString());
            assertEquals(9000.0, f.get("precio").asDouble(), 0.01);
        }

        Usuario comun = usuario(Rol.NO_SOCIO);
        assertEquals(403, mvc.perform(get(url).header("Authorization", token(comun))).andReturn().getResponse().getStatus());
    }
}

package com.sportsync.backend.reserva;

import com.sportsync.backend.config.JwtUtil;
import com.sportsync.backend.model.admin.EstadoReserva;
import com.sportsync.backend.model.cancha.Cancha;
import com.sportsync.backend.model.cancha.ItemEquipamiento;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.reserva.Reserva;
import com.sportsync.backend.model.reserva.ReservaEquipamiento;
import com.sportsync.backend.model.sede.Sede;
import com.sportsync.backend.repository.CanchaRepository;
import com.sportsync.backend.repository.ItemEquipamientoRepository;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/** T-31: "Mis reservas" recibe los extras (equipamiento) de cada reserva, con su nombre, cantidad y precio. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ReservaExtrasApiTest {

    private static final BaseDeDatosTemporal BD = BaseDeDatosTemporal.crear("t31ext");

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
    @Autowired ItemEquipamientoRepository itemRepo;
    @Autowired UsuarioRepository usuarioRepo;
    @Autowired ReservaRepository reservaRepo;
    @Autowired com.sportsync.backend.repository.ReservaEquipamientoRepository extraRepo;

    private Usuario usuario;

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

        ItemEquipamiento pelota = new ItemEquipamiento();
        pelota.setNombre("Pelota");
        pelota.setPrecioPorUnidad(500);
        pelota.setStock(10);
        pelota.setSede(sede);
        pelota = itemRepo.save(pelota);

        ItemEquipamiento pecheras = new ItemEquipamiento();
        pecheras.setNombre("Pecheras");
        pecheras.setPrecioPorUnidad(300);
        pecheras.setStock(10);
        pecheras.setSede(sede);
        pecheras = itemRepo.save(pecheras);

        usuario = new Usuario();
        usuario.setNombre("Con extras");
        usuario.setEmail("extras@prueba.com");
        usuario.setPassword("no-importa");
        usuario.setDni("60000001");
        usuario.setTelefono("1160000001");
        usuario.setRol(Rol.NO_SOCIO);
        usuario.setVerificado(true);
        usuario = usuarioRepo.save(usuario);

        Reserva conExtras = reservaRepo.save(nueva(cancha, 10));
        extraRepo.save(extra(conExtras, pelota, 2, 500));
        extraRepo.save(extra(conExtras, pecheras, 1, 300));
        reservaRepo.save(nueva(cancha, 12));   // sin extras
    }

    private Reserva nueva(Cancha cancha, int hora) {
        Reserva r = new Reserva();
        r.setUsuario(usuario);
        r.setCancha(cancha);
        r.setFecha(LocalDate.now().plusDays(3));
        r.setHoraInicio(LocalTime.of(hora, 0));
        r.setHoraFin(LocalTime.of(hora + 1, 0));
        r.setEstado(EstadoReserva.ACTIVA);
        r.setPrecioBase(10000);
        r.setPrecioTotal(10000);
        return r;
    }

    private ReservaEquipamiento extra(Reserva r, ItemEquipamiento item, int cantidad, double precio) {
        ReservaEquipamiento e = new ReservaEquipamiento();
        e.setReserva(r);
        e.setItem(item);
        e.setCantidad(cantidad);
        e.setPrecioUnitario(precio);
        return e;
    }

    @Test
    void las_reservas_del_usuario_incluyen_sus_extras() throws Exception {
        MvcResult res = mvc.perform(get("/reservas/usuario/" + usuario.getId())
                .header("Authorization", "Bearer " + jwtUtil.generarToken(usuario.getEmail(), "NO_SOCIO"))).andReturn();
        String json = res.getResponse().getContentAsString();
        assertEquals(200, res.getResponse().getStatus());
        assertTrue(json.length() < 20_000, "la respuesta no debe tener referencias circulares (" + json.length() + " bytes)");

        com.fasterxml.jackson.databind.JsonNode reservas = new com.fasterxml.jackson.databind.ObjectMapper().readTree(json);
        assertEquals(2, reservas.size());
        com.fasterxml.jackson.databind.JsonNode con = null, sin = null;
        for (com.fasterxml.jackson.databind.JsonNode r : reservas) {
            if (r.get("equipamiento").size() > 0) con = r; else sin = r;
        }
        assertNotNull(con, "la reserva con extras debe traerlos");
        assertNotNull(sin);
        assertEquals(0, sin.get("equipamiento").size());

        assertEquals(2, con.get("equipamiento").size());
        for (com.fasterxml.jackson.databind.JsonNode e : con.get("equipamiento")) {
            assertFalse(e.has("reserva"), "cada extra no debe volver a incluir la reserva");
            String nombre = e.get("item").get("nombre").asText();
            if (nombre.equals("Pelota")) {
                assertEquals(2, e.get("cantidad").asInt());
                assertEquals(500.0, e.get("precioUnitario").asDouble());
            } else {
                assertEquals("Pecheras", nombre);
                assertEquals(1, e.get("cantidad").asInt());
                assertEquals(300.0, e.get("precioUnitario").asDouble());
            }
        }
    }
}

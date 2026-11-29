package com.sportsync.backend.cancha;

import com.sportsync.backend.config.JwtUtil;
import com.sportsync.backend.model.entidades.Rol;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.model.sede.Sede;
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

import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

/** T-33: una cancha no puede tener el cierre antes (o a la misma hora) que la apertura, al crearla ni al editarla. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HorarioCanchaTest {

    private static final BaseDeDatosTemporal BD = BaseDeDatosTemporal.crear("t33hor");

    @DynamicPropertySource
    static void baseTemporal(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", BD::url);
        r.add("spring.datasource.username", BD::usuario);
        r.add("spring.datasource.password", BD::clave);
    }

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired SedeRepository sedeRepo;
    @Autowired UsuarioRepository usuarioRepo;

    private Long sedeId;
    private String tokenAdmin;

    @BeforeAll
    void sembrar() {
        Sede sede = new Sede();
        sede.setNombre("Sede de prueba");
        sede.setDireccion("Calle 123");
        sede.setHoraApertura("08:00");
        sede.setHoraCierre("23:00");
        sedeId = sedeRepo.save(sede).getId();

        Usuario admin = new Usuario();
        admin.setNombre("Admin");
        admin.setEmail("admin-horario@prueba.com");
        admin.setPassword("no-importa");
        admin.setDni("70000001");
        admin.setTelefono("1170000001");
        admin.setRol(Rol.ADMIN);
        admin.setVerificado(true);
        usuarioRepo.save(admin);
        tokenAdmin = "Bearer " + jwtUtil.generarToken(admin.getEmail(), "ADMIN");
    }

    private MvcResult crear(String apertura, String cierre) throws Exception {
        String body = "{\"nombre\":\"Cancha\",\"tipo\":5,\"precioBase\":10000,"
                + "\"horaApertura\":\"" + apertura + "\",\"horaCierre\":\"" + cierre + "\"}";
        return mvc.perform(post("/canchas/sede/" + sedeId).header("Authorization", tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andReturn();
    }

    private MvcResult editar(long id, String json) throws Exception {
        return mvc.perform(put("/canchas/" + id).header("Authorization", tokenAdmin)
                .contentType(MediaType.APPLICATION_JSON).content(json)).andReturn();
    }

    private long idDe(MvcResult r) throws Exception {
        Matcher m = Pattern.compile("\"id\":(\\d+)").matcher(r.getResponse().getContentAsString());
        assertTrue(m.find(), r.getResponse().getContentAsString());
        return Long.parseLong(m.group(1));
    }

    @Test
    void crear_con_cierre_antes_de_la_apertura_se_rechaza() throws Exception {
        MvcResult r = crear("20:00", "10:00");
        assertEquals(400, r.getResponse().getStatus());
        assertTrue(r.getResponse().getContentAsString().contains("cierre debe ser posterior"), r.getResponse().getContentAsString());
    }

    @Test
    void crear_con_cierre_igual_a_la_apertura_se_rechaza() throws Exception {
        assertEquals(400, crear("10:00", "10:00").getResponse().getStatus());
    }

    @Test
    void crear_con_un_horario_ilegible_se_rechaza_con_un_mensaje_claro() throws Exception {
        MvcResult r = crear("25:99", "10:00");
        assertEquals(400, r.getResponse().getStatus());
        assertTrue(r.getResponse().getContentAsString().contains("HH:mm"), r.getResponse().getContentAsString());
    }

    @Test
    void crear_con_un_horario_valido_funciona() throws Exception {
        assertEquals(200, crear("09:00", "21:00").getResponse().getStatus());
    }

    @Test
    void editar_dejando_el_cierre_antes_de_la_apertura_se_rechaza_y_no_cambia_nada() throws Exception {
        long id = idDe(crear("08:00", "22:00"));

        assertEquals(400, editar(id, "{\"horaCierre\":\"07:00\"}").getResponse().getStatus());   // solo el cierre
        assertEquals(400, editar(id, "{\"horaApertura\":\"23:00\"}").getResponse().getStatus()); // solo la apertura
        assertEquals(400, editar(id, "{\"horaApertura\":\"18:00\",\"horaCierre\":\"12:00\"}").getResponse().getStatus());

        MvcResult ok = editar(id, "{\"horaCierre\":\"20:00\"}");
        assertEquals(200, ok.getResponse().getStatus());
        assertTrue(ok.getResponse().getContentAsString().contains("\"horaApertura\":\"08:00\""));
        assertTrue(ok.getResponse().getContentAsString().contains("\"horaCierre\":\"20:00\""));
    }
}

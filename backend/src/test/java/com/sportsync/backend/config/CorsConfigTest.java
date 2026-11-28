package com.sportsync.backend.config;

import com.sportsync.backend.testsupport.BaseDeDatosTemporal;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** T-15: los orígenes permitidos por CORS salen de la configuración (CORS_ORIGINS), no del código. */
@SpringBootTest(properties = "sportsync.cors.allowed-origins=https://app.ejemplo.com, http://localhost:5173/")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class CorsConfigTest {

    private static final BaseDeDatosTemporal BD = BaseDeDatosTemporal.crear("cors");

    @DynamicPropertySource
    static void baseTemporal(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", BD::url);
        r.add("spring.datasource.username", BD::usuario);
        r.add("spring.datasource.password", BD::clave);
    }

    @Autowired MockMvc mvc;

    private org.springframework.test.web.servlet.ResultActions preflight(String origen) throws Exception {
        return mvc.perform(options("/sedes")
                .header("Origin", origen)
                .header("Access-Control-Request-Method", "GET"));
    }

    @Test
    void un_origen_configurado_es_aceptado() throws Exception {
        preflight("https://app.ejemplo.com")
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://app.ejemplo.com"));
    }

    @Test
    void se_ignoran_espacios_y_la_barra_final_al_configurar() throws Exception {
        preflight("http://localhost:5173").andExpect(status().isOk());
    }

    @Test
    void un_origen_no_configurado_es_rechazado() throws Exception {
        preflight("https://sitio-malicioso.com").andExpect(status().isForbidden());
    }

    @Test
    void parsea_la_lista_separada_por_comas() {
        assertEquals(List.of("https://a.com", "https://b.com"),
                CorsConfig.parsearOrigenes(" https://a.com/ , https://b.com,, "));
    }
}

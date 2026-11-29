package com.sportsync.backend.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

@Configuration
@EnableMethodSecurity
public class Security {

    private final JwtFilter jwtFilter;

    public Security(JwtFilter jwtFilter) {
        this.jwtFilter = jwtFilter;
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(session -> session
                        .sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .authorizeHttpRequests(auth -> auth
                        /*todos*/
                        .requestMatchers("/usuarios/login", "/usuarios/register",
                                "/usuarios/verificar", "/usuarios/reenviar-codigo",
                                "/usuarios/oauth/google", "/pagos/webhook", "/error").permitAll()

                        /* ADMIN sobre sedes/canchas/equipamiento.
                         * Spring Security aplica la PRIMERA regla que coincide, así que estas van
                         * antes de los GET públicos: si no, GET /sedes/admin/** quedaría público. */
                        .requestMatchers("/sedes/admin/**", "/canchas/admin/**", "/equipamiento/admin/**").hasRole("ADMIN")
                        .requestMatchers(
                                org.springframework.http.HttpMethod.POST,
                                "/sedes/**", "/canchas/**", "/equipamiento/**"
                        ).hasRole("ADMIN")
                        .requestMatchers(
                                org.springframework.http.HttpMethod.PUT,
                                "/sedes/**", "/canchas/**", "/equipamiento/**"
                        ).hasRole("ADMIN")
                        .requestMatchers(
                                org.springframework.http.HttpMethod.DELETE,
                                "/sedes/**", "/canchas/**", "/equipamiento/**"
                        ).hasRole("ADMIN")

                        /* GET públicos */
                        .requestMatchers(
                                org.springframework.http.HttpMethod.GET,
                                "/canchas/buscar"
                        ).permitAll()
                        .requestMatchers(
                                org.springframework.http.HttpMethod.GET,
                                "/sedes/**", "/canchas/**", "/equipamiento", "/reservas/disponibilidad", "/reservas/config"
                        ).permitAll()
                        .requestMatchers(
                                org.springframework.http.HttpMethod.GET,
                                "/criticas/**"
                        ).permitAll()
                        .requestMatchers("/ws/**").permitAll()

                        /*autenticados*/
                        .requestMatchers(
                                org.springframework.http.HttpMethod.PUT,
                                "/usuarios/*/acreditar", "/usuarios/*/cancelar-socio"
                        ).authenticated()

                        /*ADMIN (usuarios, críticas, reportes, precios, chat)*/
                        .requestMatchers("/usuarios").hasRole("ADMIN")
                        .requestMatchers("/usuarios/buscar").hasRole("ADMIN")
                        .requestMatchers("/usuarios/membresias").hasRole("ADMIN")
                        .requestMatchers(
                                org.springframework.http.HttpMethod.PUT,
                                "/usuarios/*/suspender", "/usuarios/*/rehabilitar"
                        ).hasRole("ADMIN")
                        .requestMatchers(
                                org.springframework.http.HttpMethod.DELETE,
                                "/usuarios/*"
                        ).hasRole("ADMIN")
                        .requestMatchers(
                                org.springframework.http.HttpMethod.POST,
                                "/criticas/usuarios"
                        ).hasRole("ADMIN")
                        .requestMatchers(
                                org.springframework.http.HttpMethod.GET,
                                "/reservas/usuario/*/sin-calificar-admin"
                        ).hasRole("ADMIN")
                        .requestMatchers("/precios/**").hasRole("ADMIN")
                        .requestMatchers("/reportes/**").hasRole("ADMIN")
                        .requestMatchers(org.springframework.http.HttpMethod.GET, "/chat/conversaciones").hasRole("ADMIN")

                        /*cualquier otra autenticados*/
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}

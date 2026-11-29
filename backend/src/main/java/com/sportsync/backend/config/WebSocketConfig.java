package com.sportsync.backend.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final StompAutenticacionInterceptor autenticacion;
    private final String origenesPermitidos;

    public WebSocketConfig(StompAutenticacionInterceptor autenticacion,
                           @Value("${sportsync.cors.allowed-origins}") String origenesPermitidos) {
        this.autenticacion = autenticacion;
        this.origenesPermitidos = origenesPermitidos;
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Mismos orígenes que CORS (CORS_ORIGINS), ya no "*". La autenticación va en el frame CONNECT.
        registry.addEndpoint("/ws")
                .setAllowedOrigins(CorsConfig.parsearOrigenes(origenesPermitidos).toArray(String[]::new));
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(autenticacion);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic");
        config.setApplicationDestinationPrefixes("/app");
    }
}

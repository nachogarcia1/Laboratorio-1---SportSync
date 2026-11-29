package com.sportsync.backend.config;

import com.sportsync.backend.model.admin.EstadoUsuario;
import com.sportsync.backend.model.entidades.Usuario;
import com.sportsync.backend.repository.UsuarioRepository;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Autentica y autoriza el WebSocket (T-06). El navegador no puede mandar cabeceras en el handshake HTTP,
 * así que el JWT viaja en el frame STOMP {@code CONNECT} (cabecera {@code Authorization: Bearer ...}).
 *
 * <ul>
 *   <li>CONNECT sin token válido (o de un usuario suspendido o inexistente): se rechaza.</li>
 *   <li>SUBSCRIBE: {@code /topic/chat/admin} solo para ADMIN; {@code /topic/chat/usuario/{id}} solo para ese
 *       usuario o un ADMIN. Cualquier otro destino se rechaza.</li>
 *   <li>SEND: {@code /app/chat/enviar} para cualquier autenticado; {@code /app/chat/responder} solo ADMIN.</li>
 * </ul>
 */
@Component
public class StompAutenticacionInterceptor implements ChannelInterceptor {

    static final String DESTINO_ADMIN = "/topic/chat/admin";
    static final String PREFIJO_USUARIO = "/topic/chat/usuario/";

    private final JwtUtil jwtUtil;
    private final UsuarioRepository usuarioRepo;

    public StompAutenticacionInterceptor(JwtUtil jwtUtil, UsuarioRepository usuarioRepo) {
        this.jwtUtil = jwtUtil;
        this.usuarioRepo = usuarioRepo;
    }

    @Override
    public Message<?> preSend(Message<?> message, MessageChannel channel) {
        StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
        if (accessor == null || accessor.getCommand() == null) return message;

        StompCommand cmd = accessor.getCommand();
        if (cmd == StompCommand.CONNECT) {
            accessor.setUser(autenticar(accessor.getFirstNativeHeader("Authorization")));
        } else if (cmd == StompCommand.SUBSCRIBE) {
            autorizarSuscripcion(accessor.getUser(), accessor.getDestination());
        } else if (cmd == StompCommand.SEND) {
            autorizarEnvio(accessor.getUser(), accessor.getDestination());
        }
        return message;
    }

    private Authentication autenticar(String cabecera) {
        if (cabecera == null || !cabecera.startsWith("Bearer ")) {
            throw new MessagingException("No autenticado: falta el token");
        }
        String token = cabecera.substring(7);
        if (!jwtUtil.esValido(token)) {
            throw new MessagingException("No autenticado: token inválido o vencido");
        }
        Usuario u = usuarioRepo.findByEmail(jwtUtil.extraerEmail(token)).orElse(null);
        if (u == null || (u.getEstado() != null && u.getEstado() != EstadoUsuario.ACTIVO)) {
            throw new MessagingException("No autenticado: usuario inexistente o suspendido");
        }
        // El rol sale del usuario en la base, no del token, igual que el resto de la autorización.
        UsernamePasswordAuthenticationToken auth = new UsernamePasswordAuthenticationToken(
                u.getEmail(), null, List.of(new SimpleGrantedAuthority("ROLE_" + u.getRol().name())));
        auth.setDetails(u.getId());
        return auth;
    }

    private void autorizarSuscripcion(java.security.Principal user, String destino) {
        Authentication auth = exigirAutenticado(user);
        if (DESTINO_ADMIN.equals(destino)) {
            if (!esAdmin(auth)) throw new MessagingException("Prohibido: solo el admin");
            return;
        }
        if (destino != null && destino.startsWith(PREFIJO_USUARIO)) {
            String id = destino.substring(PREFIJO_USUARIO.length());
            if (esAdmin(auth) || id.equals(String.valueOf(auth.getDetails()))) return;
            throw new MessagingException("Prohibido: no es tu conversación");
        }
        throw new MessagingException("Prohibido: destino no permitido");
    }

    private void autorizarEnvio(java.security.Principal user, String destino) {
        Authentication auth = exigirAutenticado(user);
        if ("/app/chat/enviar".equals(destino)) return;
        if ("/app/chat/responder".equals(destino) && esAdmin(auth)) return;
        throw new MessagingException("Prohibido: destino no permitido");
    }

    private static Authentication exigirAutenticado(java.security.Principal user) {
        if (user instanceof Authentication a && a.isAuthenticated()) return a;
        throw new MessagingException("No autenticado");
    }

    public static boolean esAdmin(Authentication auth) {
        return auth.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
    }
}

package com.quizroyale.quiz_royale.config;

import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.user.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessageDeliveryException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.Arrays;
import java.util.Collections;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    private final JwtService jwtService;
    private final UserRepository userRepository;
    private final String[] allowedOriginPatterns;

    public WebSocketConfig(
            JwtService jwtService,
            UserRepository userRepository,
            @Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:3000}") String allowedOriginsRaw
    ) {
        this.jwtService = jwtService;
        this.userRepository = userRepository;
        this.allowedOriginPatterns = Arrays.stream(allowedOriginsRaw.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Clients connect via WebSocket to ws://localhost:8080/ws
        registry.addEndpoint("/ws")
                .setAllowedOriginPatterns(allowedOriginPatterns);
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        // /topic -> public room broadcasts; /queue -> private user-specific messages
        registry.enableSimpleBroker("/topic", "/queue");
        // Client SEND destinations starting with /app route to @MessageMapping controller methods
        registry.setApplicationDestinationPrefixes("/app");
        // Prefix used with SimpMessagingTemplate.convertAndSendToUser(...)
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new JwtStompAuthInterceptor());
    }

    /**
     * Authenticates STOMP CONNECT frames using the JWT Bearer token from native STOMP headers
     * and prevents unauthenticated SEND/SUBSCRIBE frames on the WebSocket connection.
     */
    private class JwtStompAuthInterceptor implements ChannelInterceptor {

        @Override
        public Message<?> preSend(Message<?> message, MessageChannel channel) {
            StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
            if (accessor == null) {
                return message;
            }

            if (StompCommand.CONNECT.equals(accessor.getCommand())) {
                String authHeader = accessor.getFirstNativeHeader("Authorization");
                if (authHeader == null || !authHeader.startsWith("Bearer ")) {
                    throw new MessageDeliveryException(message, "Missing or invalid Authorization header");
                }

                String token = authHeader.substring(7);
                String username = jwtService.extractUsernameIfValid(token);
                if (username == null) {
                    throw new MessageDeliveryException(message, "Invalid or expired JWT token");
                }

                User user = userRepository.findByUsername(username).orElse(null);
                if (user == null) {
                    throw new MessageDeliveryException(message, "Authenticated user not found");
                }

                SimpleGrantedAuthority authority = new SimpleGrantedAuthority("ROLE_" + user.getRole().name());
                UsernamePasswordAuthenticationToken authToken = new UsernamePasswordAuthenticationToken(
                        user,
                        null,
                        Collections.singletonList(authority)
                );
                accessor.setUser(authToken);
            } else if (StompCommand.SEND.equals(accessor.getCommand())
                    || StompCommand.SUBSCRIBE.equals(accessor.getCommand())) {
                if (accessor.getUser() == null) {
                    throw new MessageDeliveryException(message, "Unauthenticated STOMP session");
                }
            }

            return message;
        }
    }
}

package com.quizroyale.quiz_royale;

import com.quizroyale.quiz_royale.dto.websocket.PingMessage;
import com.quizroyale.quiz_royale.dto.websocket.PingResponse;
import com.quizroyale.quiz_royale.entities.user.User;
import com.quizroyale.quiz_royale.repositories.user.UserRepository;
import com.quizroyale.quiz_royale.services.user.JwtService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.messaging.converter.JacksonJsonMessageConverter;
import org.springframework.messaging.simp.stomp.StompFrameHandler;
import org.springframework.messaging.simp.stomp.StompHeaders;
import org.springframework.messaging.simp.stomp.StompSession;
import org.springframework.messaging.simp.stomp.StompSessionHandlerAdapter;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.messaging.WebSocketStompClient;

import java.lang.reflect.Type;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class WebSocketFoundationIntegrationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JwtService jwtService;

    private WebSocketStompClient stompClient;
    private String wsUrl;
    private String aliceToken;
    private String bobToken;

    @BeforeEach
    void setUp() {
        userRepository.deleteAll();

        User alice = userRepository.save(new User(
                "ws_alice", "ws_alice@quizroyale.com", passwordEncoder.encode("pass123"), User.Role.PLAYER
        ));
        User bob = userRepository.save(new User(
                "ws_bob", "ws_bob@quizroyale.com", passwordEncoder.encode("pass123"), User.Role.PLAYER
        ));

        aliceToken = jwtService.generateToken(alice);
        bobToken = jwtService.generateToken(bob);

        stompClient = new WebSocketStompClient(new StandardWebSocketClient());
        stompClient.setMessageConverter(new JacksonJsonMessageConverter());
        wsUrl = "ws://localhost:" + port + "/ws";
    }

    @AfterEach
    void tearDown() {
        if (stompClient != null) {
            stompClient.stop();
        }
        userRepository.deleteAll();
    }

    @Test
    void connect_rejectsMissingOrInvalidJwt() {
        assertThatThrownBy(() -> stompClient
                .connectAsync(wsUrl, new WebSocketHttpHeaders(), new StompHeaders(), new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS))
                .isInstanceOf(Exception.class);

        StompHeaders badHeaders = new StompHeaders();
        badHeaders.add("Authorization", "Bearer invalid.jwt.token");
        assertThatThrownBy(() -> stompClient
                .connectAsync(wsUrl, new WebSocketHttpHeaders(), badHeaders, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS))
                .isInstanceOf(Exception.class);
    }

    @Test
    void authenticatedClients_receiveBroadcastAndPrivateMessages() throws Exception {
        StompSession aliceSession = connectWithToken(aliceToken);
        StompSession bobSession = connectWithToken(bobToken);

        CompletableFuture<PingResponse> aliceBroadcast = new CompletableFuture<>();
        CompletableFuture<PingResponse> bobBroadcast = new CompletableFuture<>();
        CompletableFuture<PingResponse> alicePrivate = new CompletableFuture<>();
        CompletableFuture<PingResponse> bobPrivate = new CompletableFuture<>();

        aliceSession.subscribe("/topic/pong", pingFrameHandler(aliceBroadcast));
        bobSession.subscribe("/topic/pong", pingFrameHandler(bobBroadcast));
        aliceSession.subscribe("/user/queue/reply", pingFrameHandler(alicePrivate));
        bobSession.subscribe("/user/queue/reply", pingFrameHandler(bobPrivate));

        Thread.sleep(200);

        aliceSession.send("/app/ping", new PingMessage("hello arena"));

        PingResponse aliceReceived = aliceBroadcast.get(5, TimeUnit.SECONDS);
        PingResponse bobReceived = bobBroadcast.get(5, TimeUnit.SECONDS);

        assertThat(aliceReceived.username()).isEqualTo("ws_alice");
        assertThat(aliceReceived.reply()).isEqualTo("Broadcast pong: hello arena");
        assertThat(aliceReceived.timestamp()).isNotNull();
        assertThat(bobReceived.reply()).isEqualTo("Broadcast pong: hello arena");

        aliceSession.send("/app/ping/private", new PingMessage("secret hello"));

        PingResponse alicePrivateReply = alicePrivate.get(5, TimeUnit.SECONDS);
        assertThat(alicePrivateReply.username()).isEqualTo("ws_alice");
        assertThat(alicePrivateReply.reply()).isEqualTo("Private pong: secret hello");

        Thread.sleep(250);
        assertThat(bobPrivate.isDone()).isFalse();

        aliceSession.disconnect();
        bobSession.disconnect();
    }

    private StompSession connectWithToken(String token) throws Exception {
        StompHeaders headers = new StompHeaders();
        headers.add("Authorization", "Bearer " + token);
        return stompClient
                .connectAsync(wsUrl, new WebSocketHttpHeaders(), headers, new StompSessionHandlerAdapter() {})
                .get(5, TimeUnit.SECONDS);
    }

    private StompFrameHandler pingFrameHandler(CompletableFuture<PingResponse> future) {
        return new StompFrameHandler() {
            @Override
            public Type getPayloadType(StompHeaders headers) {
                return PingResponse.class;
            }

            @Override
            public void handleFrame(StompHeaders headers, Object payload) {
                future.complete((PingResponse) payload);
            }
        };
    }
}

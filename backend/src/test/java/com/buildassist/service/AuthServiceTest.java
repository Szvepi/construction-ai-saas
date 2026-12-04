package com.buildassist.service;

import com.buildassist.config.AppProperties;
import com.buildassist.dto.AuthDtos.LoginResponse;
import com.buildassist.model.AuthToken;
import com.buildassist.model.User;
import com.buildassist.repository.AuthTokenRepository;
import com.buildassist.repository.UserRepository;
import com.buildassist.security.JwtTokenProvider;
import jakarta.mail.Multipart;
import jakarta.mail.Session;
import jakarta.mail.internet.MimeMessage;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.HexFormat;
import java.util.Optional;
import java.util.Properties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {
    private static final String RAW_TOKEN = "test-one-time-token";

    @Mock private UserRepository users;
    @Mock private AuthTokenRepository tokens;
    @Mock private PasswordEncoder passwordEncoder;
    @Mock private JwtTokenProvider jwtTokenProvider;
    @Mock private org.springframework.mail.javamail.JavaMailSender mailSender;
    @Mock private AuthRateLimitService rateLimits;

    private AuthService authService;

    @BeforeEach
    void setUp() {
        AppProperties properties = new AppProperties();
        properties.getAuth().setFromAddress("noreply@example.test");
        authService = new AuthService(users, tokens, passwordEncoder, jwtTokenProvider,
                mailSender, new MiraEmailTemplate(), rateLimits, properties, "http://localhost:3000/");
    }

    @Test
    void registerNormalizesEmailAndStoresOnlyHashedVerificationToken() throws Exception {
        when(mailSender.createMimeMessage())
                .thenReturn(new MimeMessage(Session.getInstance(new Properties())));
        when(users.existsByEmailIgnoreCase("person@example.test")).thenReturn(false);
        when(passwordEncoder.encode("long-enough-password")).thenReturn("bcrypt-hash");
        when(users.saveAndFlush(any(User.class))).thenAnswer(invocation -> {
            User user = invocation.getArgument(0);
            user.setId(42L);
            return user;
        });

        authService.register(" Person@Example.Test ", "long-enough-password", "127.0.0.1");

        ArgumentCaptor<MimeMessage> messageCaptor = ArgumentCaptor.forClass(MimeMessage.class);
        verify(mailSender).send(messageCaptor.capture());
        MimeMessage sentMessage = messageCaptor.getValue();
        sentMessage.saveChanges();
        assertTrue(sentMessage.isMimeType("multipart/alternative"), sentMessage.getContentType());
        String messageContent = flattenContent(sentMessage.getContent());
        assertTrue(messageContent.contains("MIRA"));
        assertTrue(messageContent.contains("24"));
        assertTrue(messageContent.contains("/auth/verify#token="));
        assertTrue(messageContent.contains("<a href="));

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(users).saveAndFlush(userCaptor.capture());
        assertEquals("person@example.test", userCaptor.getValue().getEmail());
        assertEquals("bcrypt-hash", userCaptor.getValue().getPasswordHash());
        assertFalse(userCaptor.getValue().isActive());

        ArgumentCaptor<AuthToken> tokenCaptor = ArgumentCaptor.forClass(AuthToken.class);
        verify(tokens).save(tokenCaptor.capture());
        AuthToken savedToken = tokenCaptor.getValue();
        assertEquals(AuthToken.TokenType.VERIFY_EMAIL, savedToken.getTokenType());
        assertEquals(42L, savedToken.getUser().getId());
        assertEquals(64, savedToken.getTokenHash().length());
        assertNotEquals(RAW_TOKEN, savedToken.getTokenHash());
    }

    private static String flattenContent(Object content) throws Exception {
        if (!(content instanceof Multipart multipart)) {
            return content.toString();
        }
        StringBuilder text = new StringBuilder();
        for (int i = 0; i < multipart.getCount(); i++) {
            text.append(flattenContent(multipart.getBodyPart(i).getContent()));
        }
        return text.toString();
    }

    @Test
    void verifyEmailActivatesAccountAndConsumesToken() throws Exception {
        User user = new User();
        user.setActive(false);
        AuthToken token = new AuthToken();
        token.setUser(user);
        when(tokens.findUsableToken(eq(hash(RAW_TOKEN)), eq(AuthToken.TokenType.VERIFY_EMAIL), any(Instant.class)))
                .thenReturn(Optional.of(token));

        authService.verifyEmail(RAW_TOKEN);

        assertTrue(user.isActive());
        verify(users).save(user);
        verify(tokens).delete(token);
    }

    @Test
    void loginIssuesJwtOnlyForActivePasswordAccount() {
        User user = new User();
        user.setId(42L);
        user.setEmail("person@example.test");
        user.setActive(true);
        user.setPasswordHash("bcrypt-hash");
        user.setTokenVersion(3);
        when(users.findByEmailIgnoreCase("person@example.test")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("long-enough-password", "bcrypt-hash")).thenReturn(true);
        when(jwtTokenProvider.createToken(42L, "person@example.test", 3L)).thenReturn("jwt");

        LoginResponse result = authService.login("Person@Example.Test", "long-enough-password", "127.0.0.1");

        assertEquals("jwt", result.token());
        assertEquals("person@example.test", result.email());
    }

    private static String hash(String value) throws Exception {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                .digest(value.getBytes(StandardCharsets.UTF_8)));
    }
}

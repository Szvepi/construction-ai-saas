package com.buildassist.service;

import com.buildassist.config.AppProperties;
import com.buildassist.dto.AuthDtos.LoginResponse;
import com.buildassist.dto.AuthDtos.MessageResponse;
import com.buildassist.exception.InvalidCredentialsException;
import com.buildassist.model.AuthToken;
import com.buildassist.model.User;
import com.buildassist.repository.AuthTokenRepository;
import com.buildassist.repository.UserRepository;
import com.buildassist.security.JwtTokenProvider;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeBodyPart;
import jakarta.mail.internet.MimeMessage;
import jakarta.mail.internet.MimeMultipart;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
public class AuthService {
    private static final String GENERIC_EMAIL_MESSAGE =
            "Ha az e-mail-címhez aktív fiók tartozik, elküldtük a szükséges útmutatót.";
    private static final String REGISTER_MESSAGE =
            "Ha a regisztráció feldolgozható, ellenőrizd a postafiókodat a megerősítő levélért.";
    private static final Pattern EMAIL_PATTERN = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final AuthTokenRepository tokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtTokenProvider jwtTokenProvider;
    private final JavaMailSender mailSender;
    private final MiraEmailTemplate emailTemplate;
    private final AuthRateLimitService rateLimits;
    private final AppProperties.Auth authProperties;
    private final String frontendUrl;

    public AuthService(
            UserRepository users,
            AuthTokenRepository tokens,
            PasswordEncoder passwordEncoder,
            JwtTokenProvider jwtTokenProvider,
            JavaMailSender mailSender,
            MiraEmailTemplate emailTemplate,
            AuthRateLimitService rateLimits,
            AppProperties appProperties,
            @Value("${app.frontend-url:http://localhost:3000}") String frontendUrl) {
        this.users = users;
        this.tokens = tokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtTokenProvider = jwtTokenProvider;
        this.mailSender = mailSender;
        this.emailTemplate = emailTemplate;
        this.rateLimits = rateLimits;
        this.authProperties = appProperties.getAuth();
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        if (authProperties.getVerificationTokenHours() < 1
                || authProperties.getPasswordResetTokenMinutes() < 1) {
            throw new IllegalArgumentException("Authentication token lifetimes must be positive");
        }
    }

    @Transactional
    public MessageResponse register(String emailInput, String password, String clientIp) {
        String email = normalizeEmail(emailInput);
        rateLimits.check("register", clientIp, email, 5);
        validatePassword(password);
        if (users.existsByEmailIgnoreCase(email)) {
            return new MessageResponse(REGISTER_MESSAGE);
        }
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(password));
        user.setActive(false);
        user = users.saveAndFlush(user);
        issueToken(user, AuthToken.TokenType.VERIFY_EMAIL,
                authProperties.getVerificationTokenHours(), ChronoUnit.HOURS);
        return new MessageResponse(REGISTER_MESSAGE);
    }

    @Transactional
    public LoginResponse login(String emailInput, String password, String clientIp) {
        String email = normalizeEmail(emailInput);
        rateLimits.check("login", clientIp, email, 8);
        User user = users.findByEmailIgnoreCase(email)
                .filter(candidate -> candidate.isActive()
                        && candidate.getPasswordHash() != null
                        && passwordEncoder.matches(password, candidate.getPasswordHash()))
                .orElseThrow(InvalidCredentialsException::new);
        return new LoginResponse(
                jwtTokenProvider.createToken(user.getId(), user.getEmail(), user.getTokenVersion()),
                user.getEmail());
    }

    @Transactional
    public MessageResponse verifyEmail(String rawToken) {
        AuthToken token = findUsableToken(rawToken, AuthToken.TokenType.VERIFY_EMAIL);
        User user = token.getUser();
        user.setActive(true);
        users.save(user);
        tokens.delete(token);
        return new MessageResponse("Az e-mail-címed megerősítése sikerült. Most már bejelentkezhetsz.");
    }

    @Transactional
    public MessageResponse resendVerification(String emailInput, String clientIp) {
        String email = normalizeEmail(emailInput);
        rateLimits.check("verify-email", clientIp, email, 3);
        users.findByEmailIgnoreCase(email)
                .filter(user -> !user.isActive() && user.getPasswordHash() != null)
                .ifPresent(user -> issueToken(user, AuthToken.TokenType.VERIFY_EMAIL,
                        authProperties.getVerificationTokenHours(), ChronoUnit.HOURS));
        return new MessageResponse(GENERIC_EMAIL_MESSAGE);
    }

    @Transactional
    public MessageResponse requestPasswordReset(String emailInput, String clientIp) {
        String email = normalizeEmail(emailInput);
        rateLimits.check("password-reset", clientIp, email, 3);
        users.findByEmailIgnoreCase(email)
                .filter(user -> user.isActive() && user.getPasswordHash() != null)
                .ifPresent(user -> issueToken(user, AuthToken.TokenType.RESET_PASSWORD,
                        authProperties.getPasswordResetTokenMinutes(), ChronoUnit.MINUTES));
        return new MessageResponse(GENERIC_EMAIL_MESSAGE);
    }

    @Transactional
    public MessageResponse resetPassword(String rawToken, String newPassword, String clientIp) {
        rateLimits.check("reset-password", clientIp, null, 8);
        validatePassword(newPassword);
        AuthToken token = findUsableToken(rawToken, AuthToken.TokenType.RESET_PASSWORD);
        User user = token.getUser();
        user.setPasswordHash(passwordEncoder.encode(newPassword));
        user.setTokenVersion(user.getTokenVersion() + 1);
        users.save(user);
        tokens.delete(token);
        return new MessageResponse("A jelszavad frissült. Jelentkezz be az új jelszóval.");
    }

    private AuthToken findUsableToken(String rawToken, AuthToken.TokenType type) {
        if (rawToken == null || rawToken.isBlank() || rawToken.length() > 200) {
            throw invalidToken();
        }
        return tokens.findUsableToken(hash(rawToken), type, Instant.now())
                .orElseThrow(AuthService::invalidToken);
    }

    private void issueToken(User user, AuthToken.TokenType type, int amount, ChronoUnit unit) {
        tokens.deleteByUserIdAndTokenType(user.getId(), type);
        String rawToken = newToken();
        AuthToken token = new AuthToken();
        token.setUser(user);
        token.setTokenHash(hash(rawToken));
        token.setTokenType(type);
        token.setExpiresAt(Instant.now().plus(amount, unit));
        tokens.save(token);
        sendTokenEmail(user.getEmail(), type, rawToken);
    }

    private void sendTokenEmail(String recipient, AuthToken.TokenType type, String rawToken) {
        boolean verification = type == AuthToken.TokenType.VERIFY_EMAIL;
        String path = verification ? "/auth/verify" : "/auth/reset-password";
        String subject = verification ? "MIRA e-mail-cím megerősítése" : "MIRA jelszó-visszaállítás";
        String link = frontendUrl + path + "#token=" + rawToken;
        String title = verification ? "Erősítsd meg az e-mail-címed" : "Állíts be új jelszót";
        String introduction = verification
                ? "Köszönjük, hogy regisztráltál a MIRÁ-ra. A fiókod aktiválásához erősítsd meg az e-mail-címed."
                : "Jelszó-visszaállítási kérelmet kaptunk a MIRA-fiókodhoz. Az alábbi gombbal új jelszót állíthatsz be.";
        String action = verification ? "E-mail-cím megerősítése" : "Jelszó beállítása";
        String expiry = verification
                ? "A hivatkozás " + authProperties.getVerificationTokenHours() + " óráig érvényes."
                : "A hivatkozás " + authProperties.getPasswordResetTokenMinutes() + " percig érvényes.";
        String plainText = "Szia!\n\n" + introduction + "\n\n" + action + ":\n" + link
                + "\n\n" + expiry + "\n\nHa nem te kérted ezt, hagyd figyelmen kívül ezt a levelet."
                + "\n\nMIRA | Ajánlatkészítés egyszerűbben";
        String htmlText = emailTemplate.render(
                title,
                "FIÓKBIZTONSÁG",
                title,
                introduction,
                action,
                link,
                expiry,
                "Ha nem te kezdeményezted ezt a műveletet, hagyd figyelmen kívül ezt az e-mailt. A fiókod biztonságban marad.",
                null);
        try {
            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, StandardCharsets.UTF_8.name());
            helper.setFrom(authProperties.getFromAddress());
            helper.setTo(recipient);
            helper.setSubject(subject);
            MimeBodyPart plainPart = new MimeBodyPart();
            plainPart.setText(plainText, StandardCharsets.UTF_8.name());
            MimeBodyPart htmlPart = new MimeBodyPart();
            htmlPart.setContent(htmlText, "text/html; charset=UTF-8");
            MimeMultipart content = new MimeMultipart("alternative");
            content.addBodyPart(plainPart);
            content.addBodyPart(htmlPart);
            message.setContent(content);
            mailSender.send(message);
        } catch (MessagingException exception) {
            throw new IllegalStateException("A fiókhoz tartozó e-mailt nem sikerült elküldeni.", exception);
        }
    }

    private String normalizeEmail(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Érvényes e-mail-címet adj meg.");
        }
        String email = value.trim().toLowerCase(Locale.ROOT);
        if (email.length() > 255 || !EMAIL_PATTERN.matcher(email).matches()) {
            throw new IllegalArgumentException("Érvényes e-mail-címet adj meg.");
        }
        return email;
    }

    private void validatePassword(String password) {
        if (password == null || password.length() < 10 || password.length() > 128) {
            throw new IllegalArgumentException("A jelszó hossza 10 és 128 karakter között legyen.");
        }
    }

    private String newToken() {
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    private String hash(String value) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is unavailable", exception);
        }
    }

    private static ResponseStatusException invalidToken() {
        return new ResponseStatusException(HttpStatus.BAD_REQUEST,
                "A hivatkozás érvénytelen vagy lejárt. Kérj újat.");
    }
}

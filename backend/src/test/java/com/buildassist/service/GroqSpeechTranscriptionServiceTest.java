package com.buildassist.service;

import com.buildassist.config.AppProperties;
import com.buildassist.model.CatalogItem;
import com.buildassist.model.TradeProfile;
import com.buildassist.model.User;
import com.buildassist.repository.CatalogItemRepository;
import com.buildassist.repository.UserRepository;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import org.springframework.web.server.ResponseStatusException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

class GroqSpeechTranscriptionServiceTest {

    private final UserRepository userRepository = mock(UserRepository.class);
    private final CatalogItemRepository catalogItemRepository = mock(CatalogItemRepository.class);
    private final AppProperties appProperties = new AppProperties();
    private MockRestServiceServer server;
    private GroqSpeechTranscriptionService service;

    @BeforeEach
    void setUp() {
        appProperties.getGroq().setApiKey("test-groq-key");
        appProperties.getGroq().setTranscriptionModel("whisper-large-v3");

        User user = new User();
        user.setId(1L);
        user.setPrimaryTradeProfile(TradeProfile.PAINTING);
        when(userRepository.findById(1L)).thenReturn(Optional.of(user));

        CatalogItem catalogItem = new CatalogItem();
        catalogItem.setName("Mennyezet glettelése");
        when(catalogItemRepository.findAllByUserId(1L)).thenReturn(List.of(catalogItem));

        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        service = new GroqSpeechTranscriptionService(
                appProperties, userRepository, catalogItemRepository,
                new HungarianConstructionVocabulary(), builder);
    }

    @AfterEach
    void verifyRequests() {
        server.verify();
    }

    @Test
    void sendsHungarianAudioAndTradeVocabularyToGroq() {
        server.expect(requestTo("https://api.groq.com/openai/v1/audio/transcriptions"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer test-groq-key"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.MULTIPART_FORM_DATA))
                .andExpect(content().string(org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("whisper-large-v3"),
                        org.hamcrest.Matchers.containsString("language"),
                        org.hamcrest.Matchers.containsString("hu"),
                        org.hamcrest.Matchers.containsString("mennyezet glettelése"))))
                .andRespond(withSuccess("45 négyzetméter mennyezet glettelése",
                        MediaType.parseMediaType("text/plain;charset=UTF-8")));

        String transcript = service.transcribe(1L, webmFile());

        assertEquals("45 négyzetméter mennyezet glettelése", transcript);
    }

    @Test
    void rejectsUnsupportedAudioFormatBeforeCallingGroq() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "audio.aac", "audio/aac", new byte[]{1, 2, 3});

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.transcribe(1L, file));

        assertEquals(HttpStatus.UNSUPPORTED_MEDIA_TYPE, exception.getStatusCode());
    }

    @Test
    void rejectsAudioLargerThanApplicationLimit() {
        MockMultipartFile file = new MockMultipartFile(
                "file", "audio.webm", "audio/webm", new byte[25_000_001]);

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.transcribe(1L, file));

        assertEquals(HttpStatus.PAYLOAD_TOO_LARGE, exception.getStatusCode());
    }

    @Test
    void doesNotCallGroqWhenApiKeyIsMissing() {
        appProperties.getGroq().setApiKey("");

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.transcribe(1L, webmFile()));

        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, exception.getStatusCode());
    }

    @Test
    void translatesProviderFailureWithoutExposingProviderDetails() {
        server.expect(requestTo("https://api.groq.com/openai/v1/audio/transcriptions"))
                .andRespond(withServerError().body("sensitive provider response"));

        ResponseStatusException exception = assertThrows(
                ResponseStatusException.class, () -> service.transcribe(1L, webmFile()));

        assertEquals(HttpStatus.BAD_GATEWAY, exception.getStatusCode());
        assertTrue(!exception.getReason().contains("sensitive provider response"));
        verify(userRepository).findById(1L);
    }

    private MockMultipartFile webmFile() {
        return new MockMultipartFile(
                "file", "recording.webm", "audio/webm;codecs=opus", new byte[]{1, 2, 3});
    }
}

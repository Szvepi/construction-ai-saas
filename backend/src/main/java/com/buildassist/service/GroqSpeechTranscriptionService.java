package com.buildassist.service;

import com.buildassist.config.AppProperties;
import com.buildassist.model.CatalogItem;
import com.buildassist.model.TradeProfile;
import com.buildassist.model.User;
import com.buildassist.repository.CatalogItemRepository;
import com.buildassist.repository.UserRepository;
import java.io.IOException;
import java.util.Locale;
import java.util.Map;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

@Service
public class GroqSpeechTranscriptionService {

    private static final long MAX_AUDIO_BYTES = 25_000_000L;
    private static final Map<String, String> SUPPORTED_AUDIO_TYPES = Map.of(
            "audio/webm", "recording.webm",
            "audio/mp4", "recording.mp4",
            "audio/mpeg", "recording.mp3",
            "audio/wav", "recording.wav",
            "audio/x-wav", "recording.wav",
            "audio/ogg", "recording.ogg",
            "audio/flac", "recording.flac");

    private final AppProperties.Groq properties;
    private final UserRepository userRepository;
    private final CatalogItemRepository catalogItemRepository;
    private final HungarianConstructionVocabulary vocabulary;
    private final RestClient restClient;

    public GroqSpeechTranscriptionService(
            AppProperties appProperties,
            UserRepository userRepository,
            CatalogItemRepository catalogItemRepository,
            HungarianConstructionVocabulary vocabulary,
            RestClient.Builder restClientBuilder) {
        this.properties = appProperties.getGroq();
        this.userRepository = userRepository;
        this.catalogItemRepository = catalogItemRepository;
        this.vocabulary = vocabulary;
        this.restClient = restClientBuilder.clone()
                .baseUrl("https://api.groq.com/openai/v1")
                .build();
    }

    public String transcribe(Long userId, MultipartFile file) {
        if (file == null || file.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rögzíts vagy válassz ki egy hangfelvételt.");
        }
        if (file.getSize() > MAX_AUDIO_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE,
                    "A hangfelvétel túl nagy. Próbálj rövidebb felvételt készíteni.");
        }
        String contentType = baseContentType(file.getContentType());
        String filename = SUPPORTED_AUDIO_TYPES.get(contentType);
        if (filename == null) {
            throw new ResponseStatusException(HttpStatus.UNSUPPORTED_MEDIA_TYPE,
                    "A hangfelvétel formátuma nem támogatott.");
        }
        if (properties.getApiKey() == null || properties.getApiKey().isBlank()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "A magyar beszédátírás jelenleg nem érhető el.");
        }

        byte[] audio;
        try {
            audio = file.getBytes();
        } catch (IOException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "A hangfelvételt nem sikerült beolvasni.", exception);
        }

        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.UNAUTHORIZED, "A felhasználó nem található."));
        TradeProfile tradeProfile = user.getPrimaryTradeProfile() == null
                ? TradeProfile.GENERAL : user.getPrimaryTradeProfile();
        String prompt = vocabulary.buildPrompt(tradeProfile, catalogItemRepository.findAllByUserId(userId)
                .stream().map(CatalogItem::getName).toList());

        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("file", audioPart(audio, filename, contentType));
        body.add("model", properties.getTranscriptionModel());
        body.add("language", "hu");
        body.add("prompt", prompt);
        body.add("response_format", "text");

        String transcription;
        try {
            transcription = restClient.post()
                    .uri("/audio/transcriptions")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + properties.getApiKey())
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .body(String.class);
        } catch (RestClientException exception) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "A hang átírása nem sikerült. Próbáld újra később.");
        }
        if (transcription == null || transcription.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Nem sikerült felismerni a beszédet. Próbáld meg újra, vagy írd be a szöveget.");
        }
        return transcription.trim();
    }

    private HttpEntity<ByteArrayResource> audioPart(byte[] audio, String filename, String contentType) {
        ByteArrayResource resource = new ByteArrayResource(audio) {
            @Override
            public String getFilename() {
                return filename;
            }
        };
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.parseMediaType(contentType));
        headers.setContentDispositionFormData("file", filename);
        return new HttpEntity<>(resource, headers);
    }

    private String baseContentType(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return "";
        }
        String baseType = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
        return baseType;
    }
}

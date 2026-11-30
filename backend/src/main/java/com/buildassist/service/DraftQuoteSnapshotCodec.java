package com.buildassist.service;

import com.buildassist.calculation.DraftQuoteSnapshot;
import com.buildassist.calculation.DraftQuoteSnapshotValidator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.List;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
public final class DraftQuoteSnapshotCodec {

    private final ObjectMapper objectMapper;
    private final DraftQuoteSnapshotValidator validator;

    public DraftQuoteSnapshotCodec(ObjectMapper objectMapper) {
        this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper");
        this.validator = new DraftQuoteSnapshotValidator();
    }

    public String encode(DraftQuoteSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        if (snapshot.schemaVersion() != DraftQuoteSnapshot.CURRENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Unsupported quote snapshot version.");
        }
        if (!Objects.equals(snapshot.fingerprint(), fingerprint(snapshot))) {
            throw new IllegalArgumentException("The quote snapshot fingerprint does not match its contents.");
        }
        List<String> validationErrors = validator.validate(snapshot);
        if (!validationErrors.isEmpty()) {
            throw new IllegalArgumentException(String.join(" ", validationErrors));
        }
        try {
            return objectMapper.writeValueAsString(snapshot);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not serialize the quote snapshot.", exception);
        }
    }

    public DraftQuoteSnapshot decode(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            JsonNode stored = objectMapper.readTree(json);
            if (stored == null || !stored.isObject()) {
                throw new IllegalStateException("The stored quote snapshot is empty.");
            }
            int storedVersion = stored.path("schemaVersion").asInt(-1);
            DraftQuoteSnapshot snapshot;
            if (storedVersion == 5) {
                snapshot = migrateVersionFive((ObjectNode) stored);
            } else if (storedVersion == DraftQuoteSnapshot.CURRENT_SCHEMA_VERSION) {
                snapshot = objectMapper.readValue(json, DraftQuoteSnapshot.class);
            } else {
                throw new IllegalStateException("Unsupported quote snapshot version.");
            }
            if (storedVersion == DraftQuoteSnapshot.CURRENT_SCHEMA_VERSION
                    && !Objects.equals(snapshot.fingerprint(), fingerprint(snapshot))) {
                throw new IllegalStateException("The stored quote snapshot fingerprint does not match its contents.");
            }
            List<String> validationErrors = validator.validate(snapshot);
            if (!validationErrors.isEmpty()) {
                throw new IllegalStateException(String.join(" ", validationErrors));
            }
            return snapshot;
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("The stored quote snapshot is invalid.", exception);
        }
    }

    private DraftQuoteSnapshot migrateVersionFive(ObjectNode stored) throws JsonProcessingException {
        String storedFingerprint = stored.path("fingerprint").asText(null);
        ObjectNode legacyFingerprintInput = stored.deepCopy();
        legacyFingerprintInput.putNull("fingerprint");
        if (!Objects.equals(storedFingerprint, sha256(objectMapper.writeValueAsBytes(legacyFingerprintInput)))) {
            throw new IllegalStateException("The stored quote snapshot fingerprint does not match its contents.");
        }
        DraftQuoteSnapshot legacy = objectMapper.treeToValue(stored, DraftQuoteSnapshot.class);
        DraftQuoteSnapshot migrated = new DraftQuoteSnapshot(
                DraftQuoteSnapshot.CURRENT_SCHEMA_VERSION, null, legacy.workItems(), legacy.lineItems());
        return seal(migrated);
    }

    public DraftQuoteSnapshot seal(DraftQuoteSnapshot snapshot) {
        Objects.requireNonNull(snapshot, "snapshot");
        DraftQuoteSnapshot unhashed = new DraftQuoteSnapshot(
                snapshot.schemaVersion(), null, snapshot.workItems(), snapshot.lineItems());
        return new DraftQuoteSnapshot(
                snapshot.schemaVersion(), fingerprint(unhashed), snapshot.workItems(), snapshot.lineItems());
    }

    private String fingerprint(DraftQuoteSnapshot snapshot) {
        try {
            String json = objectMapper.writeValueAsString(new DraftQuoteSnapshot(
                    snapshot.schemaVersion(), null, snapshot.workItems(), snapshot.lineItems()));
            return sha256(json.getBytes(StandardCharsets.UTF_8));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Could not fingerprint the quote snapshot.", exception);
        }
    }

    private String sha256(byte[] input) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(input);
            return java.util.HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is not available.", exception);
        }
    }
}

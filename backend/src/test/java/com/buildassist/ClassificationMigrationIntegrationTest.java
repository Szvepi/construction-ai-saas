package com.buildassist;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

@SpringBootTest(properties = {
        "spring.ai.openai.api-key=test-only-not-used",
        "spring.security.oauth2.client.registration.google.client-id=test-only-client",
        "spring.security.oauth2.client.registration.google.client-secret=test-only-secret",
        "app.encryption.aes-key=0123456789abcdef0123456789abcdef",
        "app.email-classification.enabled=false"
})
@ActiveProfiles("test")
class ClassificationMigrationIntegrationTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void latestSchemaAllowsManualClassificationMetadata() {
        String queueTypeConstraint = jdbcTemplate.queryForObject("""
                SELECT pg_get_constraintdef(oid)
                FROM pg_constraint
                WHERE conrelid = 'emails'::regclass
                AND conname = 'emails_classification_queue_type_check'
                """, String.class);
        String originConstraint = jdbcTemplate.queryForObject("""
                SELECT pg_get_constraintdef(oid)
                FROM pg_constraint
                WHERE conrelid = 'emails'::regclass
                AND conname = 'emails_classification_origin_check'
                """, String.class);

        assertTrue(queueTypeConstraint.contains("'MANUAL'"), queueTypeConstraint);
        assertTrue(originConstraint.contains("'MANUAL'"), originConstraint);
    }
}

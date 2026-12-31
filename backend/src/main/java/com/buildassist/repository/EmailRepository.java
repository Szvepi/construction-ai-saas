package com.buildassist.repository;

import com.buildassist.model.Email;
import java.time.Instant;
import java.time.OffsetDateTime;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface EmailRepository extends JpaRepository<Email, Long> {

    interface SearchRow {
        Long getId();
        String getSubject();
        String getFromAddress();
        Instant getReceivedAt();
        Instant getModifiedAt();
        Boolean getReplied();
        String getCategory();
        String getDraftStatus();
        String getSentQuoteStatus();
        String getQuoteResponseStatus();
        String getClassificationStatus();
        String getClassificationReason();
        String getClassificationEvidence();
        String getSource();
    }

    interface CategoryCount {
        String getCategory();
        Long getCount();
    }

    interface QuoteLifecycleCount {
        String getStatus();
        Long getCount();
    }

    List<Email> findByGmailConnectionIdOrderByEmailReceivedAtDesc(Long gmailConnectionId);

    Optional<Email> findByIdAndGmailConnectionUserId(Long id, Long userId);

    List<Email> findByUserIdOrderByEmailReceivedAtDescIdDesc(Long userId);

    Optional<Email> findByIdAndUserId(Long id, Long userId);

    List<Email> findByGmailConnectionId(Long gmailConnectionId);

    boolean existsByGmailConnectionIdAndGmailMessageId(Long gmailConnectionId, String gmailMessageId);

    @Modifying
    @Transactional
    @Query(value = """
            INSERT INTO emails (
               gmail_connection_id, user_id, source, gmail_message_id, subject, from_address, body_text,
                email_received_at, synced_at, is_replied, category, classification_metadata,
                classification_status, classification_source, classification_retry_at,
                classification_queue_type, classification_origin, classification_queued_at
            ) VALUES (
               :gmailConnectionId, :userId, 'GMAIL', :gmailMessageId, :subject, :fromAddress, :bodyText,
                :receivedAt, NOW(), FALSE, 'UNCLASSIFIED', :classificationMetadata,
                'PENDING', 'PENDING', NOW(), :queueType, :queueType, NOW()
            )
            ON CONFLICT DO NOTHING
            """, nativeQuery = true)
    int insertIfAbsent(
            @Param("gmailConnectionId") Long gmailConnectionId,
            @Param("userId") Long userId,
            @Param("gmailMessageId") String gmailMessageId,
            @Param("subject") String subject,
            @Param("fromAddress") String fromAddress,
            @Param("bodyText") String bodyText,
            @Param("receivedAt") OffsetDateTime receivedAt,
            @Param("queueType") String queueType,
            @Param("classificationMetadata") String classificationMetadata);

    @Query(value = """
            SELECT e.* FROM emails e
            JOIN gmail_connections gc ON gc.id = e.gmail_connection_id
            LEFT JOIN email_classification_user_daily_budget user_budget
              ON user_budget.user_id = gc.user_id
             AND user_budget.budget_date = :budgetDate
            WHERE e.classification_source <> 'MANUAL'
              AND (
                    (e.classification_status IN ('PENDING', 'RETRY')
                     AND (e.classification_retry_at IS NULL OR e.classification_retry_at <= :now))
                    OR (e.classification_status = 'PROCESSING'
                        AND e.classification_started_at <= :staleBefore)
              )
              AND COALESCE(user_budget.attempts, 0) < :maxPerUserPerDay
            ORDER BY user_budget.last_claimed_at ASC NULLS FIRST,
                     CASE
                         WHEN e.classification_queue_type = 'FRESH'
                              AND e.classification_queued_at >= :freshPriorityBefore THEN 0
                         WHEN e.classification_queue_type = 'RETRY' THEN 1
                         ELSE 2
                     END,
                     CASE WHEN e.classification_queue_type = 'FRESH'
                          THEN e.email_received_at END DESC NULLS LAST,
                     e.classification_queued_at ASC,
                     e.email_received_at ASC,
                     e.id ASC
            LIMIT 1
            FOR UPDATE OF e SKIP LOCKED
            """, nativeQuery = true)
    Optional<Email> lockNextClassificationDue(
            @Param("now") Instant now,
            @Param("staleBefore") Instant staleBefore,
            @Param("budgetDate") java.sql.Date budgetDate,
            @Param("maxPerUserPerDay") int maxPerUserPerDay,
            @Param("freshPriorityBefore") Instant freshPriorityBefore);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select email from Email email where email.id = :emailId")
    Optional<Email> findByIdForClassificationUpdate(@Param("emailId") Long emailId);

    @Modifying
    @Query(value = """
            INSERT INTO email_classification_user_daily_budget (budget_date, user_id, last_claimed_at)
            VALUES (:budgetDate, :userId, NOW())
            ON CONFLICT (budget_date, user_id) DO UPDATE
            SET last_claimed_at = GREATEST(
                COALESCE(email_classification_user_daily_budget.last_claimed_at, '-infinity'::timestamptz),
                NOW()
            ) + INTERVAL '1 microsecond'
            """, nativeQuery = true)
    void touchUserClassificationClaim(
            @Param("budgetDate") java.sql.Date budgetDate,
            @Param("userId") Long userId);

    @Query(value = """
            SELECT COUNT(*)
            FROM emails
            WHERE classification_status IN ('PENDING', 'RETRY', 'PROCESSING')
            """, nativeQuery = true)
    long countQueuedForClassification();

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            SELECT email FROM Email email
            WHERE email.gmailConnection.id = :gmailConnectionId
              AND email.classificationSource <> 'MANUAL'
              AND email.classificationStatus IN ('LEGACY', 'CLASSIFIED', 'REVIEW', 'FAILED')
              AND (
                    email.classificationStatus = 'LEGACY'
                    OR email.classificationVersion IS NULL
                    OR email.classificationVersion <> :classificationVersion
              )
            ORDER BY email.emailReceivedAt ASC, email.id ASC
            """)
    List<Email> findReclassificationCandidates(
            @Param("gmailConnectionId") Long gmailConnectionId,
            @Param("classificationVersion") String classificationVersion,
            org.springframework.data.domain.Pageable pageable);

    String SEARCH_FROM_WHERE = """
            FROM emails e
            LEFT JOIN LATERAL (
                SELECT d.status
                FROM email_drafts d
                WHERE d.email_id = e.id
                  AND d.quote_snapshot IS NOT NULL
                  AND BTRIM(d.quote_snapshot) <> ''
                ORDER BY d.created_at DESC, d.id DESC
                LIMIT 1
            ) latest ON TRUE
            LEFT JOIN LATERAL (
                SELECT d.updated_at
                FROM email_drafts d
                WHERE d.email_id = e.id
                ORDER BY d.updated_at DESC, d.id DESC
                LIMIT 1
            ) latest_modified ON TRUE
            LEFT JOIN LATERAL (
                SELECT d.status, d.quote_response_status
                FROM email_drafts d
                WHERE d.email_id = e.id
                  AND d.status = 'SENT'
                ORDER BY d.sent_at DESC NULLS LAST, d.id DESC
                LIMIT 1
            ) sent_quote ON TRUE
            WHERE e.user_id = :userId
              AND (CAST(:searchPattern AS VARCHAR) IS NULL
                   OR LOWER(e.subject) LIKE :searchPattern ESCAPE '!'
                   OR LOWER(e.from_address) LIKE :searchPattern ESCAPE '!')
              AND (CAST(:category AS VARCHAR) IS NULL OR e.category = :category)
              AND (
                  CAST(:draftStatus AS VARCHAR) IS NULL
                  OR (
                      CAST(:draftStatus AS VARCHAR) = 'REVIEW'
                      AND e.category = 'QUOTE_REQUEST'
                      AND latest.status IN ('DRAFT', 'PENDING_REVIEW')
                  )
                  OR (
                      CAST(:draftStatus AS VARCHAR) = 'QUOTE_IN_PROGRESS'
                      AND e.category = 'QUOTE_REQUEST'
                      AND sent_quote.status IS NULL
                  )
                  OR (
                      CAST(:draftStatus AS VARCHAR) = 'QUOTE_SENT'
                      AND e.category = 'QUOTE_REQUEST'
                      AND sent_quote.status = 'SENT'
                      AND sent_quote.quote_response_status IS NULL
                  )
                  OR (
                      CAST(:draftStatus AS VARCHAR) = 'QUOTE_ACCEPTED'
                      AND e.category = 'QUOTE_REQUEST'
                      AND sent_quote.quote_response_status = 'ACCEPTED'
                  )
                  OR (
                      CAST(:draftStatus AS VARCHAR) = 'QUOTE_REJECTED'
                      AND e.category = 'QUOTE_REQUEST'
                      AND sent_quote.quote_response_status = 'REJECTED'
                  )
                  OR (
                      CAST(:draftStatus AS VARCHAR) NOT IN (
                          'REVIEW', 'QUOTE_IN_PROGRESS', 'QUOTE_SENT', 'QUOTE_ACCEPTED', 'QUOTE_REJECTED'
                      )
                      AND latest.status = :draftStatus
                  )
              )
            """;

    String SEARCH_SELECT = """
            SELECT e.id AS "id",
                   e.subject AS "subject",
                   e.from_address AS "fromAddress",
                   e.email_received_at AS "receivedAt",
                   GREATEST(e.updated_at, COALESCE(latest_modified.updated_at, e.email_received_at)) AS "modifiedAt",
                   e.is_replied AS "replied",
                   e.category AS "category",
                   latest.status AS "draftStatus",
                   sent_quote.status AS "sentQuoteStatus",
                   sent_quote.quote_response_status AS "quoteResponseStatus",
                   e.classification_status AS "classificationStatus",
                   e.classification_reason AS "classificationReason",
                   e.classification_evidence AS "classificationEvidence",
                   e.source AS "source"
            """ + SEARCH_FROM_WHERE;

    String SEARCH_COUNT = "SELECT COUNT(*)\n" + SEARCH_FROM_WHERE;

    @Query(value = SEARCH_SELECT + " ORDER BY e.email_received_at DESC, e.id DESC",
            countQuery = SEARCH_COUNT,
            nativeQuery = true)
    Page<SearchRow> searchEmailsDescending(
            @Param("userId") Long userId,
            @Param("searchPattern") String searchPattern,
            @Param("category") String category,
            @Param("draftStatus") String draftStatus,
            Pageable pageable);

    @Query(value = SEARCH_SELECT + " ORDER BY e.email_received_at ASC, e.id ASC",
            countQuery = SEARCH_COUNT,
            nativeQuery = true)
    Page<SearchRow> searchEmailsAscending(
            @Param("userId") Long userId,
            @Param("searchPattern") String searchPattern,
            @Param("category") String category,
            @Param("draftStatus") String draftStatus,
            Pageable pageable);

    @Query(value = SEARCH_SELECT
                    + " ORDER BY GREATEST(e.updated_at, COALESCE(latest_modified.updated_at, e.email_received_at)) DESC, e.id DESC",
            countQuery = SEARCH_COUNT,
            nativeQuery = true)
    Page<SearchRow> searchEmailsByModifiedAtDescending(
            @Param("userId") Long userId,
            @Param("searchPattern") String searchPattern,
            @Param("category") String category,
            @Param("draftStatus") String draftStatus,
            Pageable pageable);

    @Query(value = SEARCH_SELECT
                    + " ORDER BY GREATEST(e.updated_at, COALESCE(latest_modified.updated_at, e.email_received_at)) ASC, e.id ASC",
            countQuery = SEARCH_COUNT,
            nativeQuery = true)
    Page<SearchRow> searchEmailsByModifiedAtAscending(
            @Param("userId") Long userId,
            @Param("searchPattern") String searchPattern,
            @Param("category") String category,
            @Param("draftStatus") String draftStatus,
            Pageable pageable);

    @Query(value = """
            SELECT e.category AS "category", COUNT(*) AS "count"
            FROM emails e
            WHERE e.user_id = :userId
              AND (CAST(:searchPattern AS VARCHAR) IS NULL
                   OR LOWER(e.subject) LIKE :searchPattern ESCAPE '!'
                   OR LOWER(e.from_address) LIKE :searchPattern ESCAPE '!')
            GROUP BY e.category
            """,
            nativeQuery = true)
    List<CategoryCount> countSearchEmailsByCategory(
            @Param("userId") Long userId,
            @Param("searchPattern") String searchPattern);

    @Query(value = """
            SELECT lifecycle.status AS "status", COUNT(*) AS "count"
            FROM (
                SELECT CASE
                           WHEN sent_quote.quote_response_status = 'ACCEPTED' THEN 'QUOTE_ACCEPTED'
                           WHEN sent_quote.quote_response_status = 'REJECTED' THEN 'QUOTE_REJECTED'
                           WHEN sent_quote.status = 'SENT' THEN 'QUOTE_SENT'
                           ELSE 'QUOTE_IN_PROGRESS'
                       END AS status
                FROM emails e
                LEFT JOIN LATERAL (
                    SELECT d.status, d.quote_response_status
                    FROM email_drafts d
                    WHERE d.email_id = e.id
                      AND d.status = 'SENT'
                    ORDER BY d.sent_at DESC NULLS LAST, d.id DESC
                    LIMIT 1
                ) sent_quote ON TRUE
                WHERE e.user_id = :userId
                  AND e.category = 'QUOTE_REQUEST'
                  AND (CAST(:searchPattern AS VARCHAR) IS NULL
                       OR LOWER(e.subject) LIKE :searchPattern ESCAPE '!'
                       OR LOWER(e.from_address) LIKE :searchPattern ESCAPE '!')
            ) lifecycle
            GROUP BY lifecycle.status
            """, nativeQuery = true)
    List<QuoteLifecycleCount> countQuoteLifecycleStatuses(
            @Param("userId") Long userId,
            @Param("searchPattern") String searchPattern);

    @Query(value = """
            SELECT COUNT(*)
            FROM emails e
            LEFT JOIN LATERAL (
                SELECT d.status
                FROM email_drafts d
                WHERE d.email_id = e.id
                  AND d.quote_snapshot IS NOT NULL
                  AND BTRIM(d.quote_snapshot) <> ''
                ORDER BY d.created_at DESC, d.id DESC
                LIMIT 1
            ) latest ON TRUE
            WHERE e.user_id = :userId
              AND (CAST(:searchPattern AS VARCHAR) IS NULL
                   OR LOWER(e.subject) LIKE :searchPattern ESCAPE '!'
                   OR LOWER(e.from_address) LIKE :searchPattern ESCAPE '!')
              AND e.category = 'QUOTE_REQUEST'
              AND latest.status IN ('DRAFT', 'PENDING_REVIEW')
            """,
            nativeQuery = true)
    long countReviewEmails(
            @Param("userId") Long userId,
            @Param("searchPattern") String searchPattern);
}

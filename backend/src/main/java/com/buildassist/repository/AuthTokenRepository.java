package com.buildassist.repository;

import com.buildassist.model.AuthToken;
import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import jakarta.persistence.LockModeType;

public interface AuthTokenRepository extends JpaRepository<AuthToken, Long> {
    @Modifying
    void deleteByUserIdAndTokenType(Long userId, AuthToken.TokenType tokenType);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("""
            select token from AuthToken token
            where token.tokenHash = :tokenHash
              and token.tokenType = :tokenType
              and token.expiresAt > :now
            """)
    Optional<AuthToken> findUsableToken(
            @Param("tokenHash") String tokenHash,
            @Param("tokenType") AuthToken.TokenType tokenType,
            @Param("now") Instant now);
}

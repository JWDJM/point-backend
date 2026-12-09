package com.pointplatform.user.application;

import com.pointplatform.common.error.CommonErrorCode;
import com.pointplatform.user.domain.PasswordPolicy;
import com.pointplatform.user.domain.UserErrorCode;
import com.pointplatform.common.error.BusinessException;
import com.pointplatform.user.common.security.AuthProperties;
import com.pointplatform.user.domain.RefreshToken;
import com.pointplatform.user.domain.UserAccount;
import com.pointplatform.user.infra.RefreshTokenRepository;
import com.pointplatform.user.infra.UserRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.Optional;

/**
 * 회원가입·로그인·토큰 재발급·로그아웃.
 * <ul>
 *   <li>access token: RS256 JWT (sub = 사용자 id), 짧은 수명</li>
 *   <li>refresh token: 랜덤 256bit, DB 에는 SHA-256 해시만. 재발급할 때마다 새 토큰으로 교체(rotation)</li>
 * </ul>
 * 비밀번호 해시(bcrypt)는 CPU 를 많이 쓰고 오래 걸린다 → 가입·로그인은 bcrypt 를 트랜잭션 <b>밖</b>에서 하고,
 * DB 쓰기만 짧은 트랜잭션으로 묶는다. 트랜잭션 안에서 하면 bcrypt 동안 DB 커넥션을 쥐고 있어서
 * 부하 때 커넥션 풀(Hikari)이 바닥난다 (2026-12-09 prod 부하 테스트).
 */
@Service
public class AuthService {

    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final RefreshTokenRepository refreshTokens;
    private final PasswordEncoder passwordEncoder;
    private final JwtEncoder jwtEncoder;
    private final AuthProperties props;
    /** 같은 클래스 안에서 부르는 짧은 트랜잭션용 — @Transactional 은 자기 자신을 부를 때 적용되지 않는다 */
    private final TransactionTemplate tx;
    /** 없는 이메일로 로그인해도 비밀번호 검증 시간을 똑같이 써서 가입 여부가 응답 시간으로 드러나지 않게 한다 */
    private final String dummyHash;

    public AuthService(UserRepository users, RefreshTokenRepository refreshTokens, PasswordEncoder passwordEncoder,
                       JwtEncoder jwtEncoder, AuthProperties props, TransactionTemplate tx) {
        this.users = users;
        this.refreshTokens = refreshTokens;
        this.passwordEncoder = passwordEncoder;
        this.jwtEncoder = jwtEncoder;
        this.props = props;
        this.tx = tx;
        this.dummyHash = passwordEncoder.encode("timing-equalizer");
    }

    public AuthSession signup(String email, String password, String name) {
        PasswordPolicy.validate(password);
        String normalized = normalizeEmail(email);
        String hash = passwordEncoder.encode(password);   // bcrypt — 트랜잭션(커넥션) 밖에서
        return tx.execute(status -> {
            long userId;
            try {
                userId = users.insertUser(normalized, name.strip());
            } catch (DuplicateKeyException e) {
                throw new BusinessException(UserErrorCode.EMAIL_ALREADY_EXISTS);
            }
            users.insertCredential(userId, hash);
            UserAccount user = users.findById(userId).orElseThrow();
            return issue(user);
        });
    }

    public AuthSession login(String email, String password) {
        // 읽기는 쿼리마다 커넥션을 잠깐 빌렸다 바로 돌려준다 (트랜잭션 없음)
        Optional<UserAccount> user = users.findByEmail(normalizeEmail(email));
        String hash = user.flatMap(u -> users.findPasswordHash(u.id())).orElse(null);
        // bcrypt — 커넥션을 쥐지 않은 상태에서
        boolean matches = passwordEncoder.matches(password, hash != null ? hash : dummyHash);
        if (user.isEmpty() || hash == null || !matches) {
            throw new BusinessException(UserErrorCode.INVALID_CREDENTIALS);
        }
        // 쓰기만 짧은 트랜잭션으로
        return tx.execute(status -> {
            refreshTokens.deleteStale(user.get().id());
            return issue(user.get());
        });
    }

    /** 쓴 refresh token 은 즉시 폐기하고 새로 발급한다 → 탈취된 토큰은 한 번밖에 못 쓴다 */
    @Transactional
    public AuthSession refresh(String rawRefreshToken) {
        if (rawRefreshToken == null || rawRefreshToken.isBlank()) {
            throw new BusinessException(UserErrorCode.INVALID_REFRESH_TOKEN);
        }
        RefreshToken token = refreshTokens.findForUpdate(sha256(rawRefreshToken))
                .filter(t -> t.usableAt(OffsetDateTime.now(ZoneOffset.UTC)))
                .orElseThrow(() -> new BusinessException(UserErrorCode.INVALID_REFRESH_TOKEN));
        refreshTokens.revoke(token.id());
        UserAccount user = users.findById(token.userId())
                .orElseThrow(() -> new BusinessException(UserErrorCode.INVALID_REFRESH_TOKEN));
        return issue(user);
    }

    @Transactional
    public void logout(String rawRefreshToken) {
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            refreshTokens.revokeByHash(sha256(rawRefreshToken));
        }
    }

    @Transactional(readOnly = true)
    public UserProfile me(long userId) {
        return users.findById(userId).map(UserProfile::of)
                .orElseThrow(() -> new BusinessException(CommonErrorCode.UNAUTHORIZED));
    }

    private AuthSession issue(UserAccount user) {
        Instant now = Instant.now();
        Instant expiresAt = now.plus(props.accessTokenTtl());
        JwtClaimsSet claims = JwtClaimsSet.builder()
                .issuer(props.issuer())
                .subject(String.valueOf(user.id()))
                .issuedAt(now)
                .expiresAt(expiresAt)
                .build();
        String accessToken = jwtEncoder.encode(
                JwtEncoderParameters.from(JwsHeader.with(SignatureAlgorithm.RS256).build(), claims)).getTokenValue();

        byte[] random = new byte[32];
        RANDOM.nextBytes(random);
        String refreshToken = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
        refreshTokens.insert(user.id(), sha256(refreshToken),
                OffsetDateTime.ofInstant(now.plus(props.refreshTokenTtl()), ZoneOffset.UTC));

        return new AuthSession(accessToken, props.accessTokenTtl().toSeconds(), refreshToken, UserProfile.of(user));
    }

    static String normalizeEmail(String email) {
        return email.strip().toLowerCase(Locale.ROOT);
    }

    private static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}

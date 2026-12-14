package com.pointplatform.pointcommand.infra;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;

/**
 * DR 깃발(Route 53 헬스체크가 읽는 공개 객체, 값 "aws" | "gcp")을 주기적으로 읽어 보상 consumer 를 켜고 끈다 (point-infra ADR-0031).
 * - 깃발이 "aws" 일 때만 consumer 가 원장에 반영한다. "gcp"(DR 운영 중) 이면 즉시 멈춘다
 *   → 장애 복구 뒤 AWS 가 RDS 에만 보상을 먼저 기록해 Cloud SQL 과 갈라지는 것을 막는다 (Failback 3단계 전제).
 *   Failback 10단계에서 깃발이 "aws" 로 바뀌면 자동으로 다시 반영한다 (밀린 항목은 Stream 에 남아 있다, ADR-0019).
 * - 읽기 실패: 처음 확인 전에는 멈춘 상태로 시작하고, 동작 중에는 연속 {@link #FAILURES_TO_PAUSE}회 실패해야 멈춘다
 *   (일시적인 네트워크 오류로 지급이 끊기지 않게). 멈춰도 항목은 Stream 에 남아 지연만 생긴다.
 * - URL 미설정(local·dev·테스트): 항상 동작 — 기존과 같다.
 * 클라우드 SDK 없이 HTTP GET 만 쓴다 (공통 규칙 §5 클라우드 중립).
 */
@Component
@ConditionalOnProperty(name = "app.reward-stream.enabled", havingValue = "true")
public class DrFlagGate {

    private static final Logger log = LoggerFactory.getLogger(DrFlagGate.class);

    static final String ACTIVE_VALUE = "aws";
    static final int FAILURES_TO_PAUSE = 3;

    /** 깃발 값을 읽는다. 읽지 못하면 empty */
    @FunctionalInterface
    interface FlagReader {
        Optional<String> read();
    }

    private final FlagReader reader;
    private final boolean enabled;
    private volatile boolean open;
    private int failures;

    @Autowired
    public DrFlagGate(@Value("${app.reward-stream.dr-flag-url:}") String url, ObjectProvider<MeterRegistry> meters) {
        this(url == null || url.isBlank() ? null : httpReader(url.trim()));
        meters.ifAvailable(registry -> Gauge.builder("reward_stream_paused", this, g -> g.allowsConsume() ? 0 : 1)
                .description("1 = DR 깃발이 aws 가 아니거나 확인하지 못해 보상 consumer 가 멈춘 상태 (ADR-0031)")
                .register(registry));
    }

    DrFlagGate(FlagReader reader) {
        this.reader = reader;
        this.enabled = reader != null;
        this.open = !enabled;   // 깃발을 쓰면 첫 확인 전까지 멈춤
        if (enabled) {
            log.info("reward consumer DR flag gate enabled — paused until the first flag check");
        }
    }

    /** 깃발을 쓰지 않는 게이트 (항상 동작) */
    public static DrFlagGate alwaysOpen() {
        return new DrFlagGate((FlagReader) null);
    }

    public boolean allowsConsume() {
        return open;
    }

    @Scheduled(fixedDelayString = "${app.reward-stream.dr-flag-check-delay:10s}")
    public void refresh() {
        if (!enabled) {
            return;
        }
        Optional<String> value;
        try {
            value = reader.read();
        } catch (RuntimeException e) {
            value = Optional.empty();
        }
        if (value.isEmpty()) {
            failures++;
            if (open && failures >= FAILURES_TO_PAUSE) {
                set(false, "flag unreadable " + failures + " times in a row");
            } else if (!open) {
                log.warn("reward consumer stays paused: DR flag unreadable");
            }
            return;
        }
        failures = 0;
        String flag = value.get().trim();
        set(ACTIVE_VALUE.equals(flag), "flag=" + flag);
    }

    private void set(boolean next, String reason) {
        if (next == open) {
            return;
        }
        open = next;
        if (next) {
            log.info("reward consumer RESUMED ({})", reason);
        } else {
            log.warn("reward consumer PAUSED ({})", reason);
        }
    }

    private static FlagReader httpReader(String url) {
        HttpClient client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(2)).build();
        HttpRequest request = HttpRequest.newBuilder(URI.create(url))
                .timeout(Duration.ofSeconds(3))
                .header("Cache-Control", "no-cache")
                .GET().build();
        return () -> {
            try {
                HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());
                return response.statusCode() == 200 ? Optional.of(response.body()) : Optional.empty();
            } catch (java.io.IOException e) {
                return Optional.empty();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return Optional.empty();
            }
        };
    }
}

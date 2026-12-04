package com.pointplatform.event.ops;

import com.pointplatform.event.common.ApiResponse;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Arrays;

/**
 * 운영/인프라 검증용 읽기 전용 API (프론트 "시스템 상태" 화면).
 * DR 모드에서는 Gateway(HTTPRoute)가 /api/system/event/** 를 maintenance 로 라우팅해 503(EVENT_MAINTENANCE)을 준다 (ADR-0004).
 * 운영에서 끄려면 OPS_API_ENABLED=false.
 * 로그인(JWT) 필요 (#57, SecurityConfig). 관리자 역할로 좁히는 것은 후속.
 */
@RestController
// 모든 서비스 공통 형식 /api/system/{서비스}/** (ADR-0024). DR 에서는 Gateway 가 maintenance 로 보내 503
@RequestMapping("/api/system/event")
@ConditionalOnProperty(name = "app.ops.enabled", havingValue = "true", matchIfMissing = true)
public class SystemInfoController {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(3);

    private final RedisProbe redisProbe;
    private final Environment environment;

    public SystemInfoController(RedisProbe redisProbe, Environment environment) {
        this.redisProbe = redisProbe;
        this.environment = environment;
    }

    /** 외부 점검 없이 인스턴스 정보만 (부하 분산 확인용으로 연속 호출해도 가볍다) */
    @GetMapping("/whoami")
    public ApiResponse<InstanceInfo> whoami() {
        return ApiResponse.of("OK", instance(), null);
    }

    @GetMapping("/info")
    public ApiResponse<SystemInfo> info() {
        InstanceInfo instance = instance();
        ComponentStatus redis = Probes.run(PROBE_TIMEOUT, redisProbe::check);
        return ApiResponse.of("OK", new SystemInfo(instance, redis), null);
    }

    /** event-service 는 DR 대상이 아니고(ADR-0004) 판정과 보상 기록이 같은 Redis 라 항상 drMode=false, rewardStreamEnabled=true */
    private InstanceInfo instance() {
        // 활성 프로필이 없으면 spring.profiles.default(local) 로 동작 중이므로 그것을 보여준다
        String[] profiles = environment.getActiveProfiles().length > 0
                ? environment.getActiveProfiles() : environment.getDefaultProfiles();
        return InstanceInfo.current("event-service", Arrays.asList(profiles), false, true);
    }

    public record SystemInfo(InstanceInfo instance, ComponentStatus redis) {}
}

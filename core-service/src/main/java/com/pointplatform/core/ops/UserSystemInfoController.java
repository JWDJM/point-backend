package com.pointplatform.core.ops;

import com.pointplatform.common.error.ApiResponse;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Arrays;

/**
 * user 쪽 운영/인프라 검증 API — 모든 서비스 공통 형식 /api/system/{서비스}/** (ADR-0024).
 * core-service 가 user-service 로 바뀐 뒤(#21)에도 이 컨트롤러가 남는다. 보상 Stream 은 point-command 가 읽으므로 포함하지 않는다.
 * 옛 경로(/api/system/{info,whoami,ledger}, SystemInfoController)는 프론트 전환 후 제거한다 (#23).
 * 내부 정보를 노출하므로 운영에서 끄려면 OPS_API_ENABLED=false.
 */
@RestController
@RequestMapping("/api/system/user")
@ConditionalOnProperty(name = "app.ops.enabled", havingValue = "true", matchIfMissing = true)
public class UserSystemInfoController {

    private static final Duration PROBE_TIMEOUT = Duration.ofSeconds(3);

    private final DatabaseProbe databaseProbe;
    private final Environment environment;
    private final String serviceName;
    private final boolean drMode;

    public UserSystemInfoController(DatabaseProbe databaseProbe, Environment environment,
                                    @Value("${spring.application.name}") String serviceName,
                                    @Value("${app.dr-mode:false}") boolean drMode) {
        this.databaseProbe = databaseProbe;
        this.environment = environment;
        this.serviceName = serviceName;   // core-service → user-service 로 이름이 바뀌면 그대로 따라간다
        this.drMode = drMode;
    }

    @GetMapping("/whoami")
    public ApiResponse<InstanceInfo> whoami() {
        return ApiResponse.ok(instance());
    }

    @GetMapping("/info")
    public ApiResponse<SystemInfo> info() {
        return ApiResponse.ok(new SystemInfo(instance(), Probes.run(PROBE_TIMEOUT, databaseProbe::check)));
    }

    private InstanceInfo instance() {
        String[] profiles = environment.getActiveProfiles().length > 0
                ? environment.getActiveProfiles() : environment.getDefaultProfiles();
        return InstanceInfo.current(serviceName, Arrays.asList(profiles), drMode, false);
    }

    /** point-query 의 /api/system/point-query/info 와 같은 형식 (instance, database) */
    public record SystemInfo(InstanceInfo instance, ComponentStatus database) {}
}

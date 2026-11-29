package com.pointplatform.user.ops;

import com.pointplatform.common.error.ApiResponse;
import com.pointplatform.common.ops.ComponentStatus;
import com.pointplatform.common.ops.DatabaseProbe;
import com.pointplatform.common.ops.InstanceInfo;
import com.pointplatform.common.ops.Probes;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Import;
import org.springframework.core.env.Environment;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.Arrays;

/**
 * user-service 운영/인프라 검증 API — 모든 서비스 공통 형식 /api/system/{서비스}/** (ADR-0024).
 * 보상 Stream 은 point-command 가 읽으므로 포함하지 않는다.
 * 내부 정보를 노출하므로 운영에서 끄려면 OPS_API_ENABLED=false.
 */
@RestController
@RequestMapping("/api/system/user")
@ConditionalOnProperty(name = "app.ops.enabled", havingValue = "true", matchIfMissing = true)
@Import(DatabaseProbe.class)   // libs/common — DB 점검 (서비스마다 빈 등록)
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
        this.serviceName = serviceName;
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

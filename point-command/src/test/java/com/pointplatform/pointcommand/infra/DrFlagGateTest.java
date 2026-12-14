package com.pointplatform.pointcommand.infra;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.ApplicationConversionService;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

/** DR 깃발 게이트 (point-infra ADR-0031): "aws" 일 때만 보상 consumer 가 동작한다 */
class DrFlagGateTest {

    /** 미리 정한 응답을 차례로 돌려주는 reader (empty = 읽기 실패) */
    private static DrFlagGate.FlagReader replies(Deque<Optional<String>> answers) {
        return answers::removeFirst;
    }

    private static Deque<Optional<String>> answers(Optional<String>... values) {
        return new ArrayDeque<>(java.util.List.of(values));
    }

    @Test
    void URL_을_설정하지_않으면_항상_동작한다() {
        DrFlagGate gate = DrFlagGate.alwaysOpen();
        gate.refresh();
        assertThat(gate.allowsConsume()).isTrue();
    }

    @Test
    void 깃발을_쓰면_첫_확인_전에는_멈춘_상태로_시작한다() {
        DrFlagGate gate = new DrFlagGate(replies(answers(Optional.of("aws"))));
        assertThat(gate.allowsConsume()).isFalse();
        gate.refresh();
        assertThat(gate.allowsConsume()).isTrue();
    }

    @Test
    void 깃발이_gcp_로_바뀌면_바로_멈추고_aws_로_돌아오면_다시_동작한다() {
        DrFlagGate gate = new DrFlagGate(replies(answers(Optional.of("aws"), Optional.of("gcp"), Optional.of("aws\n"))));
        gate.refresh();
        assertThat(gate.allowsConsume()).isTrue();
        gate.refresh();
        assertThat(gate.allowsConsume()).isFalse();
        gate.refresh();   // 앞뒤 공백·줄바꿈은 무시한다
        assertThat(gate.allowsConsume()).isTrue();
    }

    @Test
    void 동작_중_읽기_실패는_연속_3회째에_멈춘다() {
        DrFlagGate gate = new DrFlagGate(replies(answers(Optional.of("aws"),
                Optional.empty(), Optional.empty(), Optional.empty())));
        gate.refresh();
        gate.refresh();
        gate.refresh();
        assertThat(gate.allowsConsume()).isTrue();   // 2회 실패까지는 유지
        gate.refresh();
        assertThat(gate.allowsConsume()).isFalse();
    }

    @Test
    void 중간에_한_번_성공하면_실패_횟수를_다시_센다() {
        DrFlagGate gate = new DrFlagGate(replies(answers(Optional.of("aws"),
                Optional.empty(), Optional.empty(), Optional.of("aws"), Optional.empty(), Optional.empty())));
        for (int i = 0; i < 6; i++) {
            gate.refresh();
        }
        assertThat(gate.allowsConsume()).isTrue();
    }

    @Test
    void 처음부터_읽지_못하면_멈춘_상태를_유지하고_reader_예외도_실패로_본다() {
        DrFlagGate gate = new DrFlagGate(() -> {
            throw new IllegalStateException("boom");
        });
        gate.refresh();
        assertThat(gate.allowsConsume()).isFalse();
    }

    @Test
    void HTTP_로_깃발을_읽고_200_이_아니면_실패로_본다() throws Exception {
        AtomicReference<String> body = new AtomicReference<>("aws");
        AtomicReference<Integer> status = new AtomicReference<>(200);
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/dr-flag", exchange -> {
            byte[] bytes = body.get().getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(status.get(), bytes.length);
            exchange.getResponseBody().write(bytes);
            exchange.close();
        });
        server.start();
        try {
            String url = "http://127.0.0.1:" + server.getAddress().getPort() + "/dr-flag";
            @SuppressWarnings("unchecked")
            ObjectProvider<MeterRegistry> meters = mock(ObjectProvider.class);
            DrFlagGate gate = new DrFlagGate(url, meters);
            gate.refresh();
            assertThat(gate.allowsConsume()).isTrue();

            body.set("gcp");
            gate.refresh();
            assertThat(gate.allowsConsume()).isFalse();

            body.set("aws");
            status.set(404);
            gate.refresh();
            assertThat(gate.allowsConsume()).isFalse();   // 404 는 값으로 보지 않는다
        } finally {
            server.stop(0);
        }
    }

    @Test
    void 멈춤_상태를_지표로_내보낸다() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        @SuppressWarnings("unchecked")
        ObjectProvider<MeterRegistry> meters = mock(ObjectProvider.class);
        org.mockito.Mockito.doAnswer(inv -> {
            ((java.util.function.Consumer<MeterRegistry>) inv.getArgument(0)).accept(registry);
            return null;
        }).when(meters).ifAvailable(org.mockito.ArgumentMatchers.any());
        new DrFlagGate("http://127.0.0.1:9/never", meters);
        assertThat(registry.get("reward_stream_paused").gauge().value()).isEqualTo(1.0);
    }

    @Test
    void 게이트가_닫혀_있으면_consumer_는_Redis_를_읽지_않는다() {
        StringRedisTemplate redis = mock(StringRedisTemplate.class);
        RewardStreams streams = mock(RewardStreams.class);
        RewardMessageHandler handler = mock(RewardMessageHandler.class);
        DrFlagGate closed = new DrFlagGate(replies(answers(Optional.of("gcp"))));
        closed.refresh();
        RewardStreamConsumer consumer = new RewardStreamConsumer(redis, streams, handler, Clock.systemUTC(),
                "pod-a", Duration.ZERO, 3, closed);

        consumer.poll();
        consumer.reclaim();

        verifyNoInteractions(streams, handler);
    }

    @Test
    void 스프링이_깃발_URL_을_주입한_게이트를_consumer_에_넣는다() {
        new ApplicationContextRunner()
                // 실제 앱처럼 "60s" → Duration 변환기를 쓴다
                .withInitializer(ctx -> ctx.getBeanFactory().setConversionService(ApplicationConversionService.getSharedInstance()))
                .withPropertyValues("app.reward-stream.enabled=true", "app.reward-stream.dr-flag-url=http://127.0.0.1:9/never")
                .withBean(StringRedisTemplate.class, () -> mock(StringRedisTemplate.class))
                .withBean(RewardStreams.class, () -> mock(RewardStreams.class))
                .withBean(RewardMessageHandler.class, () -> mock(RewardMessageHandler.class))
                .withBean(Clock.class, Clock::systemUTC)
                .withBean(SimpleMeterRegistry.class)
                .withUserConfiguration(DrFlagGate.class, RewardStreamConsumer.class)
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    assertThat(ctx.getBean(DrFlagGate.class).allowsConsume()).isFalse();   // 첫 확인 전 멈춤
                    assertThat(ctx.getBean(MeterRegistry.class).get("reward_stream_paused").gauge().value()).isEqualTo(1.0);
                    ctx.getBean(RewardStreamConsumer.class).poll();
                    verifyNoInteractions(ctx.getBean(RewardStreams.class));
                });
    }
}

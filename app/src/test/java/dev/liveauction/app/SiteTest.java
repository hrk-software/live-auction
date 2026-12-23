package dev.liveauction.app;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.ApplicationContext;

class SiteTest extends HttpTest {

    @Autowired
    private ApplicationContext context;

    @Test
    void everyAnswerHasTheSecurityHeaders() {
        for (String path : new String[] {"/api/config", "/api/lots/999999999", "/", "/actuator/health"}) {
            Api.Answer answer = api.get(path);
            assertThat(answer.header("Content-Security-Policy")).as(path)
                    .contains("default-src 'none'", "script-src 'self'", "frame-ancestors 'none'")
                    .doesNotContain("unsafe");
            assertThat(answer.header("X-Content-Type-Options")).isEqualTo("nosniff");
        }
        assertThat(api.get("/api/config").header("Cache-Control")).isEqualTo("no-store");
    }

    @Test
    void onlyHealthAndMetricsAreExposed() {
        Api.Answer health = api.get("/actuator/health");
        assertThat(health.status()).isEqualTo(200);
        assertThat(health.json().get("status").asString()).isEqualTo("UP");
        assertThat(health.json().get("components")).isNull();
        assertThat(api.get("/actuator/metrics").status()).isEqualTo(200);
        assertThat(api.get("/actuator/env").status()).isEqualTo(404);
        assertThat(api.get("/actuator/beans").status()).isEqualTo(404);
    }

    @Test
    void unknownPathsAndMethodsAnswerWithACode() {
        Api.Answer unknown = api.get("/api/nothing");
        assertThat(unknown.status()).isEqualTo(404);
        assertThat(unknown.json().get("code").asString()).isEqualTo("NOT_FOUND");

        Api.Answer wrongMethod = api.post("/api/config", null, "{}", Map.of());
        assertThat(wrongMethod.status()).isEqualTo(405);
        assertThat(wrongMethod.json().get("code").asString()).isEqualTo("METHOD_NOT_ALLOWED");
    }

    @Test
    void withoutTheDemoProfileThereIsNoDemo() {
        assertThat(api.get("/api/config").json().get("demo").asBoolean()).isFalse();
        assertThat(api.post("/api/demo/session", null, "", Map.of()).status()).isEqualTo(404);
        assertThat(Arrays.stream(context.getBeanDefinitionNames()).map(name -> context.getType(name)))
                .noneMatch(type -> type != null && type.getPackageName().startsWith("dev.liveauction.app.demo"));
    }
}

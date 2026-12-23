package dev.liveauction.app.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import java.io.IOException;
import org.junit.jupiter.api.Test;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.context.request.WebRequest;

class ApiErrorsTest {

    private final ApiErrors errors = new ApiErrors();
    private final WebRequest request = mock(WebRequest.class);

    @Test
    void anUnexpectedErrorTellsTheClientNothingAboutTheCause() {
        ResponseEntity<Object> answer = errors.handleUnexpected(new IllegalStateException("password=123"), request);

        assertThat(answer.getStatusCode().value()).isEqualTo(500);
        ProblemDetail problem = (ProblemDetail) answer.getBody();
        assertThat(problem.getProperties()).containsEntry("code", "INTERNAL_SERVER_ERROR");
        assertThat(problem.getDetail()).doesNotContain("password");
    }

    @Test
    void aClosedTabIsNotAnError() {
        assertThat(errors.handleUnexpected(new IOException("Broken pipe"), request)).isNull();
    }
}

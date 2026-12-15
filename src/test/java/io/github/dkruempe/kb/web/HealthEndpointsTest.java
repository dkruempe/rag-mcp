package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

class HealthEndpointsTest {

    private final RuntimeStatusService runtimeStatus = mock(RuntimeStatusService.class);
    private final HealthEndpoints endpoints = new HealthEndpoints(runtimeStatus);

    @Test
    void liveNeverTouchesTheStoreOrTheIndex() {
        ResponseEntity<Map<String, Object>> response = endpoints.live();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "UP");
        verify(runtimeStatus, org.mockito.Mockito.never()).status(false);
        verify(runtimeStatus, org.mockito.Mockito.never()).status(true);
    }

    @Test
    void readyReportsTheFullStatusWithoutTheAnnProbe() {
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "none", Map.of("derby", "ok")));

        ResponseEntity<Map<String, Object>> response = endpoints.ready();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "READY");
        verify(runtimeStatus).status(false);
    }

    @Test
    void downIsAnUnavailableReadiness() {
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.DOWN, List.of("Derby is unreachable"), "fix it",
                Map.of("derby", "unreachable")));

        ResponseEntity<Map<String, Object>> response = endpoints.ready();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(response.getBody()).containsEntry("status", "DOWN");
    }

    @Test
    void degradedStillServesTraffic() {
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.DEGRADED, List.of("embedding fallback"), "install model",
                Map.of("embedding", "fallback")));

        ResponseEntity<Map<String, Object>> response = endpoints.ready();

        assertThat(response.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(response.getBody()).containsEntry("status", "DEGRADED");
    }
}

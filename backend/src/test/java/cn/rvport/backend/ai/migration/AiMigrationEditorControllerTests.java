package cn.rvport.backend.ai.migration;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.security.RvPortUserPrincipal;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** EditorController.requireRunIdle 分支覆盖：运行中/排队中拒绝人工写入。 */
class AiMigrationEditorControllerTests {

    private final AiMigrationRepository repository = mock(AiMigrationRepository.class);
    private final AiMigrationHistoryService historyService = mock(AiMigrationHistoryService.class);
    private final AiMigrationEditorController controller =
            new AiMigrationEditorController(historyService, repository);

    private final UUID runId = UUID.randomUUID();
    private final UUID actor = UUID.randomUUID();
    private final RvPortUserPrincipal principal = new RvPortUserPrincipal(
            UUID.randomUUID(), "admin", "Admin", "a@b.c", true, false,
            cn.rvport.backend.user.UserStatus.ACTIVE);

    private void stubRun(String status) {
        var run = new AiMigrationRunView(runId, UUID.randomUUID(), null, null, null, status,
                Map.of(), 0, 0, 0, 0, null, null, null, null, null);
        when(repository.findRun(runId)).thenReturn(java.util.Optional.of(run));
    }

    @Test
    void runningMigrationRejectsEditorCommit() {
        stubRun("RUNNING");
        var body = new AiMigrationEditorController.SaveEditsRequest("base", List.of());
        assertThatThrownBy(() -> controller.save(principal, runId, body,
                mock(jakarta.servlet.http.HttpServletRequest.class)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("迁移执行中");
    }

    @Test
    void succeededMigrationAllowsEditorCommit() throws Exception {
        stubRun("SUCCEEDED");
        var body = new AiMigrationEditorController.SaveEditsRequest("base", List.of());
        var response = controller.save(principal, runId, body,
                mock(jakarta.servlet.http.HttpServletRequest.class));
        assertThat(response.data()).isNotNull();
    }

    @Test
    void failedMigrationAllowsEditorCommit() throws Exception {
        stubRun("FAILED");
        var body = new AiMigrationEditorController.SaveEditsRequest("base", List.of());
        var response = controller.save(principal, runId, body,
                mock(jakarta.servlet.http.HttpServletRequest.class));
        assertThat(response.data()).isNotNull();
    }

    @Test
    void queuedMigrationRejectsEditorCommit() {
        stubRun("PENDING");
        var body = new AiMigrationEditorController.SaveEditsRequest("base", List.of());
        assertThatThrownBy(() -> controller.save(principal, runId, body,
                mock(jakarta.servlet.http.HttpServletRequest.class)))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("迁移执行中");
    }

    @Test
    void saveEndpointStillRejectsRunningMigrationBeforeService() throws Exception {
        stubRun("RUNNING");
        var body = new AiMigrationEditorController.SaveEditsRequest("base",
                List.of(Map.of("path", "source/a.c", "content", "x")));
        assertThatThrownBy(() -> controller.save(principal, runId, body,
                mock(jakarta.servlet.http.HttpServletRequest.class)))
                .isInstanceOf(ApiException.class);
        org.mockito.Mockito.verify(historyService, org.mockito.Mockito.never())
                .saveEdits(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.any(),
                        org.mockito.ArgumentMatchers.any());
    }

    @Test
    void saveResponsePassesThroughPublicationFields() throws Exception {
        stubRun("SUCCEEDED");
        when(historyService.saveEdits(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.anyBoolean(), org.mockito.ArgumentMatchers.any(),
                org.mockito.ArgumentMatchers.any()))
                .thenReturn(java.util.Map.of("baseCommit", "b".repeat(40), "commit", "c".repeat(40),
                        "published", "true", "runHead", "r".repeat(40),
                        "projectCommit", "p".repeat(40), "sourceRevisionId", UUID.randomUUID().toString()));
        var body = new AiMigrationEditorController.SaveEditsRequest("base",
                List.of(Map.of("path", "source/a.c", "content", "x")));
        var response = controller.save(principal, runId, body,
                mock(jakarta.servlet.http.HttpServletRequest.class));
        assertThat(response.data()).containsKey("published");
        assertThat(response.data().get("published")).isEqualTo("true");
        assertThat(response.data()).containsKey("sourceRevisionId");
    }
}

package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

import cn.rvport.backend.audit.AuditLogService;
import cn.rvport.backend.artifact.StoredArtifactRepository;
import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.modelprofile.ModelProfileService;
import cn.rvport.backend.project.ProjectAccessService;
import cn.rvport.backend.source.SourceRepository;
import cn.rvport.backend.task.TaskCreateCommand;
import cn.rvport.backend.task.TaskResponse;
import cn.rvport.backend.task.TaskService;
import cn.rvport.backend.task.TaskStatus;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

/** createVerification 发起链：SUCCEEDED 校验、workspace 可用性、并发互斥、verifyRunId 先于任务生成。 */
@ExtendWith(MockitoExtension.class)
class AiMigrationVerificationServiceTests {

    @Mock AiMigrationVerifyRepository verifyRepository;
    @Mock AiMigrationRepository migrationRepository;
    @Mock SourceRepository sourceRepository;
    @Mock ProjectAccessService projectAccessService;
    @Mock TaskService taskService;
    @Mock ModelProfileService models;
    @Mock AuditLogService auditLogService;
    @Mock StoredArtifactRepository storedArtifactRepository;
    @Mock AiMigrationWorkspaceGateway workspaceGateway;

    AiMigrationService service;
    UUID projectId = UUID.randomUUID();
    UUID migrationRunId = UUID.randomUUID();
    UUID actorId = UUID.randomUUID();
    AiMigrationRunView succeededRun;

    @BeforeEach
    void setUp() {
        // 既有构造参数表尾部追加 verifyRepository、workspaceGateway；其余为既有依赖的 null 占位
        service = new AiMigrationService(migrationRepository, null, sourceRepository, projectAccessService,
                taskService, models, auditLogService, storedArtifactRepository, null, null,
                verifyRepository, workspaceGateway);
        succeededRun = new AiMigrationRunView(migrationRunId, projectId, UUID.randomUUID(), null,
                UUID.randomUUID(), "SUCCEEDED", Map.of(), 0, 0, 0, 0, null, null,
                OffsetDateTime.now(), null, null);
    }

    private AiMigrationRunView runWithStatus(String status) {
        return new AiMigrationRunView(migrationRunId, projectId, UUID.randomUUID(), null,
                UUID.randomUUID(), status, Map.of(), 0, 0, 0, 0, null, null,
                OffsetDateTime.now(), null, null);
    }

    @Test
    void createVerificationRejectsNonSucceededMigrationRun() {
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(runWithStatus("RUNNING")));
        assertThatThrownBy(() -> service.createVerification(projectId, migrationRunId, actorId, false, null))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.code()).isEqualTo("AI_MIGRATION_VERIFY_RUN_NOT_SUCCEEDED"));
    }

    @Test
    void createVerificationRejectsMissingWorkspaceForNonGitRun() {
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        when(workspaceGateway.gitRepoAvailable(migrationRunId)).thenReturn(false);
        assertThatThrownBy(() -> service.createVerification(projectId, migrationRunId, actorId, false, null))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.code()).isEqualTo("AI_MIGRATION_VERIFY_WORKSPACE_UNAVAILABLE"));
    }

    @Test
    void createVerificationRejectsConcurrentActiveVerification() {
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        when(workspaceGateway.gitRepoAvailable(migrationRunId)).thenReturn(true);
        when(verifyRepository.hasActiveByMigrationRun(migrationRunId)).thenReturn(true);
        assertThatThrownBy(() -> service.createVerification(projectId, migrationRunId, actorId, false, null))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.code()).isEqualTo("AI_MIGRATION_VERIFY_ALREADY_RUNNING"));
    }

    @Test
    void createVerificationGeneratesRunIdBeforeTaskCreation() {
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        when(workspaceGateway.gitRepoAvailable(migrationRunId)).thenReturn(true);
        when(verifyRepository.hasActiveByMigrationRun(migrationRunId)).thenReturn(false);
        AtomicReference<Map<String, ?>> capturedInput = new AtomicReference<>();
        when(taskService.create(any(TaskCreateCommand.class))).thenAnswer(inv -> {
            capturedInput.set(((TaskCreateCommand) inv.getArgument(0)).inputSnapshot());
            return new TaskResponse(UUID.randomUUID(), projectId, "AI_MIGRATION_VERIFY", TaskStatus.PENDING,
                    0, null, null, null, null, null, null, null, Map.of());
        });
        service.createVerification(projectId, migrationRunId, actorId, false, null);
        assertThat(capturedInput.get()).containsKeys("verifyRunId", "migrationRunId", "projectId", "sourceRevisionId");
        // verifyRunId 同源不变量：任务输入里的 verifyRunId 与写库收到的 verifyRunId 是同一个 ID。
        var runIdCaptor = ArgumentCaptor.forClass(UUID.class);
        org.mockito.Mockito.verify(verifyRepository).createRun(runIdCaptor.capture(), any(UUID.class),
                any(UUID.class), any(UUID.class));
        assertThat(runIdCaptor.getValue())
                .isEqualTo(UUID.fromString((String) capturedInput.get().get("verifyRunId")));
    }

    @Test
    void listVerificationsRejectsMigrationRunFromAnotherProject() {
        UUID otherProjectId = UUID.randomUUID();
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(
                new AiMigrationRunView(migrationRunId, otherProjectId, UUID.randomUUID(), null,
                        UUID.randomUUID(), "SUCCEEDED", Map.of(), 0, 0, 0, 0, null, null,
                        OffsetDateTime.now(), null, null)));
        assertThatThrownBy(() -> service.listVerifications(projectId, migrationRunId, actorId, false))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.code()).isEqualTo("AI_MIGRATION_RUN_NOT_FOUND"));
    }

    @Test
    void listVerificationsRejectsMissingMigrationRun() {
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.listVerifications(projectId, migrationRunId, actorId, false))
                .isInstanceOfSatisfying(ApiException.class,
                        ex -> assertThat(ex.code()).isEqualTo("AI_MIGRATION_RUN_NOT_FOUND"));
    }

    @Test
    void listVerificationsReturnsRunsForOwnedMigrationRun() {
        when(migrationRepository.findRun(migrationRunId)).thenReturn(Optional.of(succeededRun));
        var verifyRun = new AiMigrationVerifyRunView(UUID.randomUUID(), projectId, UUID.randomUUID(),
                migrationRunId, "SUCCEEDED", Map.of(), OffsetDateTime.now(), null, null);
        when(verifyRepository.listByMigrationRun(migrationRunId)).thenReturn(List.of(verifyRun));
        assertThat(service.listVerifications(projectId, migrationRunId, actorId, false))
                .extracting(AiMigrationVerifyResponse::id)
                .containsExactly(verifyRun.id());
    }
}

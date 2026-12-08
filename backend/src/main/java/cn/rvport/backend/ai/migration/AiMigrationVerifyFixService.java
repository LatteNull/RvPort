package cn.rvport.backend.ai.migration;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.project.ProjectAccessService;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

/**
 * 构建验证修复通道读侧（修订 1 切片 2）：从 run 仓库提取 verifiedHead 之后的修复提交，
 * 供面板预览 base/head/files/patch（R3 发布逻辑所在，后续任务交付写侧）。
 */
@Service
public class AiMigrationVerifyFixService {

    private final AiMigrationWorkspaceGateway gateway;
    private final AiMigrationVerifyRepository verifyRepository;
    private final ProjectAccessService projectAccessService;

    public AiMigrationVerifyFixService(
            AiMigrationWorkspaceGateway gateway,
            AiMigrationVerifyRepository verifyRepository,
            ProjectAccessService projectAccessService) {
        this.gateway = gateway;
        this.verifyRepository = verifyRepository;
        this.projectAccessService = projectAccessService;
    }

    /**
     * 修复 diff 预览：verifyRunId 反查项目归属后走 requireProjectAccess（形态与
     * {@link AiMigrationService#getVerification} 一致——跨项目一律 404 不泄露存在性）。
     */
    public FixDiffView fixDiff(UUID verifyRunId, UUID actorUserId, boolean superAdmin) {
        AiMigrationVerifyRunView run = verifyRepository.findRun(verifyRunId)
                .orElseThrow(() -> new ApiException(HttpStatus.NOT_FOUND, "AI_MIGRATION_VERIFY_RUN_NOT_FOUND",
                        "构建验证运行不存在 / Verification run not found"));
        projectAccessService.requireProjectAccess(run.projectId(), actorUserId, superAdmin);
        return gateway.reflowFixPatch(run);
    }

    /**
     * 修复 diff 视图：hasFixes=false 时后四项为 null（无修复/无基线/无新提交场景）。
     * reason 取 run summary 的 failureReason（执行失败原因），无则 null——前端兜底文案自拟。
     */
    public record FixDiffView(
            boolean hasFixes,
            String baseRef,
            String headRef,
            String reason,
            List<String> files,
            String patch) {

        /** 无修复形态（后四项全 null）的统一工厂。 */
        public static FixDiffView noFixes() {
            return new FixDiffView(false, null, null, null, null, null);
        }
    }
}

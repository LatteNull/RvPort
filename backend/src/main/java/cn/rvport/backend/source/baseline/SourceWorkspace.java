package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** 数据库登记的项目源码事实，不以磁盘 HEAD 或可变工作树推断资格。 */
public record SourceWorkspace(UUID projectId, String originType, String initialCommit, String baselineCommit,
        String headCommit, UUID baselineRevisionId, UUID headRevisionId, State state, long version,
        long baselineGeneration, long leaseGeneration, String repositoryPath) {
    public enum State { READY, EDITING, BASELINE_PENDING, RECOVERY_REQUIRED }

    public SourceWorkspace {
        Objects.requireNonNull(projectId); Objects.requireNonNull(state);
        requireCommit(initialCommit); requireCommit(baselineCommit); requireCommit(headCommit);
        Objects.requireNonNull(baselineRevisionId); Objects.requireNonNull(headRevisionId);
        Objects.requireNonNull(repositoryPath);
        if (!("GIT".equals(originType) || "ARCHIVE".equals(originType)) || version < 1
                || baselineGeneration < 1 || leaseGeneration < 0
                || state == State.READY && !baselineCommit.equals(headCommit)
                || state == State.BASELINE_PENDING && baselineCommit.equals(headCommit)) {
            throw new IllegalArgumentException("SOURCE_WORKSPACE_INVALID");
        }
    }

    public boolean hasPendingBaseline() { return !baselineCommit.equals(headCommit); }
    public boolean canAnalyze() { return state == State.READY; }
    public boolean canConfirm() { return state == State.BASELINE_PENDING; }

    public String blocker() {
        return switch (state) {
            case READY -> null;
            case EDITING -> "SOURCE_WORKSPACE_EDITING";
            case BASELINE_PENDING -> "SOURCE_BASELINE_PENDING";
            case RECOVERY_REQUIRED -> "SOURCE_WORKSPACE_RECOVERY_REQUIRED";
        };
    }

    public void requireAnalysis(UUID revision) {
        if (!canAnalyze()) throw conflict(blocker());
        if (!baselineRevisionId.equals(revision)) throw conflict("SOURCE_INPUT_SUPERSEDED");
    }

    public void requireExpected(String expectedHead, long expectedVersion) {
        if (!headCommit.equals(expectedHead) || version != expectedVersion) throw conflict("SOURCE_WORKSPACE_CHANGED");
    }

    public void requireConfirmation(String expectedHead, String expectedBaseline, long expectedVersion) {
        requireExpected(expectedHead, expectedVersion);
        if (!baselineCommit.equals(expectedBaseline)) throw conflict("SOURCE_WORKSPACE_CHANGED");
        if (state == State.READY) throw conflict("BASELINE_ALREADY_CURRENT");
        if (!canConfirm()) throw conflict(blocker());
    }

    public static void requireCommit(String commit) {
        if (commit == null || !commit.matches("(?:[0-9a-f]{40}|[0-9a-f]{64})")) {
            throw new ApiException(HttpStatus.BAD_REQUEST, "SOURCE_REQUEST_INVALID", "提交标识无效",
                    Map.of("messageEn", "Invalid commit identifier"));
        }
    }

    public static ApiException conflict(String code) {
        String message = switch (code) {
            case "SOURCE_BASELINE_CONFIRMATION_REQUIRED" -> "请使用源码工作区的基线确认操作，不再支持自动激活源码";
            case "SOURCE_VALIDATION_BASELINE_REQUIRED" -> "部署、构建和测试只能使用已确认基线，不能使用待确认候选";
            case "SOURCE_WORKSPACE_UNINITIALIZED" -> "请先初始化受管理源码基线";
            case "SOURCE_WORKSPACE_EDITING" -> "源码正在编辑，请等待提交或放弃会话";
            case "SOURCE_BASELINE_PENDING" -> "有新提交尚未设为分析基线，请确认最新提交";
            case "SOURCE_WORKSPACE_RECOVERY_REQUIRED" -> "源码发布尚需恢复，请稍后重试";
            case "BASELINE_ALREADY_CURRENT" -> "最新提交已经是当前基线";
            case "SOURCE_INPUT_SUPERSEDED" -> "任务源码身份已被替代，请重新发起";
            case "SOURCE_REPAIR_LEASE_LOST" -> "源码写入会话已失效";
            case "SOURCE_CHAIN_CONFIGURATION_CHANGED" -> "自动分析链的固定配置已变化，请检查配置后重新发起";
            case "SOURCE_CHAIN_ACTOR_UNAVAILABLE" -> "原确认者账号不可用，请恢复账号权限后重试";
            case "SOURCE_CHAIN_RESULT_UNAVAILABLE" -> "本次自动分析链所需的有效结果尚不可用";
            case "SOURCE_CHAIN_SUPERSEDED" -> "报告或草稿已被其他操作更新，本次自动分析链不再继续";
            case "SOURCE_CHAIN_CHANGED" -> "自动分析链状态已变化，请刷新后重试";
            case "SOURCE_CHAIN_KB_FAILED" -> "本次知识库扫描未成功，可在排查原因后恢复任务链";
            case "SOURCE_CHAIN_REPORT_FAILED" -> "本次报告生成未成功，可在排查原因后恢复任务链";
            default -> "源码状态已变化，请刷新后重试";
        };
        String english = switch (code) {
            case "SOURCE_BASELINE_CONFIRMATION_REQUIRED" -> "Use source workspace baseline confirmation; automatic source activation is no longer supported";
            case "SOURCE_VALIDATION_BASELINE_REQUIRED" -> "Deployment, build and test require a confirmed baseline; pending candidates are not eligible";
            case "SOURCE_WORKSPACE_UNINITIALIZED" -> "Initialize the managed source baseline first";
            case "SOURCE_WORKSPACE_EDITING" -> "Source editing is in progress; commit or abort the session";
            case "SOURCE_BASELINE_PENDING" -> "Confirm the latest commit as the analysis baseline";
            case "SOURCE_WORKSPACE_RECOVERY_REQUIRED" -> "Source publication requires recovery";
            case "BASELINE_ALREADY_CURRENT" -> "The latest commit is already the current baseline";
            case "SOURCE_INPUT_SUPERSEDED" -> "The task source identity was superseded; start a new task";
            case "SOURCE_REPAIR_LEASE_LOST" -> "The source write session has expired";
            case "SOURCE_CHAIN_CONFIGURATION_CHANGED" -> "The automatic analysis chain configuration changed; review it and start a new chain";
            case "SOURCE_CHAIN_ACTOR_UNAVAILABLE" -> "The original confirming account is unavailable; restore its access before retrying";
            case "SOURCE_CHAIN_RESULT_UNAVAILABLE" -> "A valid result required by this automatic analysis chain is unavailable";
            case "SOURCE_CHAIN_SUPERSEDED" -> "Another operation updated the report or draft; this automatic analysis chain will not continue";
            case "SOURCE_CHAIN_CHANGED" -> "The automatic analysis chain state changed; refresh and retry";
            case "SOURCE_CHAIN_KB_FAILED" -> "This KB scan did not succeed; diagnose the failure before resuming the chain";
            case "SOURCE_CHAIN_REPORT_FAILED" -> "This report generation did not succeed; diagnose the failure before resuming the chain";
            default -> "Source state changed; refresh and retry";
        };
        return new ApiException(HttpStatus.CONFLICT, code, message, Map.of("messageEn", english));
    }
}

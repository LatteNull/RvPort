package cn.rvport.backend.ai.migration;

import cn.rvport.backend.artifact.StoredArtifactCreateCommand;
import cn.rvport.backend.artifact.StoredArtifactOwnerType;
import cn.rvport.backend.artifact.StoredArtifactService;
import cn.rvport.backend.artifact.StoredArtifactView;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.apache.commons.compress.archivers.tar.TarArchiveEntry;
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream;
import org.apache.commons.compress.compressors.gzip.GzipCompressorOutputStream;
import org.springframework.stereotype.Service;

/**
 * 构建验证产物入库（计划 Task 5，设计 §4 artifactType 约定）：
 * owner=AI_MIGRATION、owner_id=verifyRunId，三类产物沿用 storeImmutable 的 _V1 版本后缀——
 * <ul>
 *   <li>VERIFY_RESULT：output/verify/verify_result.json（结构化结论主产物）</li>
 *   <li>VERIFY_SCAN_RESULT：output/verify/scan_result.json（marking 副本，存在才存）</li>
 *   <li>VERIFY_REPORT：output/verify/test/ 全目录 tar.gz（验证报告与产物集；
 *       目录不存在或为空 → 跳过并由调用方在 summary 记 reportSkipped=true）</li>
 * </ul>
 * executor.log 不入库（已落 run 仓库文件，日志走任务日志 API）。
 */
@Service
public class AiMigrationVerifyArtifacts {

    static final String ARTIFACT_TYPE_VERIFY_RESULT = "VERIFY_RESULT";
    static final String ARTIFACT_TYPE_VERIFY_SCAN_RESULT = "VERIFY_SCAN_RESULT";
    static final String ARTIFACT_TYPE_VERIFY_REPORT = "VERIFY_REPORT";

    /** 报告包体积护栏（防 test/ 目录失控写入无界 tar.gz）。 */
    private static final long MAX_REPORT_BYTES = 512L * 1024 * 1024;

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(AiMigrationVerifyArtifacts.class);

    private final StoredArtifactService storedArtifactService;
    private final cn.rvport.backend.artifact.StoredArtifactRepository storedArtifactRepository;

    public AiMigrationVerifyArtifacts(StoredArtifactService storedArtifactService,
            cn.rvport.backend.artifact.StoredArtifactRepository storedArtifactRepository) {
        this.storedArtifactService = storedArtifactService;
        this.storedArtifactRepository = storedArtifactRepository;
    }

    /**
     * 复活重试清旧产物：上次 attempt 部分入库（如 VERIFY_REPORT_V1 已存而 VERIFY_RESULT 入库失败
     * → 任务可重试失败）后重跑，容器重写 output 使 tar 字节必变，旧 _V1 行会让 storeImmutable 的
     * requireSame sha256 校验抛 ARTIFACT_VERSION_CONFLICT 且每次重试同样冲突——复活路径被入库层
     * 废掉。清行后重存全部产物，语义=验证重跑产物以最后一次为准（旧对象存储对象成孤儿无害）。
     */
    public void purgeForRetry(AiMigrationVerifyRunView run) {
        int removed = storedArtifactRepository.deleteByOwner(StoredArtifactOwnerType.AI_MIGRATION, run.id());
        if (removed > 0) {
            log.info("Verify retry purged stale artifacts verifyRunId={} removed={}", run.id(), removed);
        }
    }

    /** 入库结果：artifacts 为实际入库清单，reportSkipped 表示报告产物被跳过。 */
    public record StoredResult(List<StoredArtifactView> artifacts, boolean reportSkipped) {
    }

    /**
     * SUCCEEDED 主路径：三类产物入库。context 经 TaskExecutionContext.publish 把元数据发布
     * 挂进任务事务（同迁移 storeArtifacts）；context 为 null 仅用于测试直调。
     */
    public StoredResult store(AiMigrationVerifyRunView run, Path workspace,
            cn.rvport.backend.worker.TaskExecutionContext context) throws IOException {
        List<StoredArtifactView> artifacts = new ArrayList<>();
        boolean reportSkipped = storeReport(run, workspace, context, artifacts);
        storeResultIfPresent(run, workspace, context, artifacts);
        storeScanResultIfPresent(run, workspace, context, artifacts);
        return new StoredResult(List.copyOf(artifacts), reportSkipped);
    }

    /**
     * 失败路径：仅结论文件（若技能写了 verify_result.json）入库——报告与扫描副本只在成功链有语义。
     * context 为 null 仅用于测试直调。
     */
    public void storeResultIfPresent(AiMigrationVerifyRunView run, Path workspace,
            cn.rvport.backend.worker.TaskExecutionContext context) throws IOException {
        storeResultIfPresent(run, workspace, context, new ArrayList<>());
    }

    private void storeResultIfPresent(AiMigrationVerifyRunView run, Path workspace,
            cn.rvport.backend.worker.TaskExecutionContext context, List<StoredArtifactView> artifacts)
            throws IOException {
        Path resultFile = workspace.resolve("output").resolve("verify").resolve("verify_result.json");
        if (!Files.isRegularFile(resultFile, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        artifacts.add(storeJson(run, context, ARTIFACT_TYPE_VERIFY_RESULT, resultFile));
    }

    private void storeScanResultIfPresent(AiMigrationVerifyRunView run, Path workspace,
            cn.rvport.backend.worker.TaskExecutionContext context, List<StoredArtifactView> artifacts)
            throws IOException {
        Path scanFile = workspace.resolve("output").resolve("verify").resolve("scan_result.json");
        if (!Files.isRegularFile(scanFile, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        artifacts.add(storeJson(run, context, ARTIFACT_TYPE_VERIFY_SCAN_RESULT, scanFile));
    }

    /** 报告目录打包入库；目录不存在或没有条目时跳过（返回 reportSkipped=true）。 */
    private boolean storeReport(AiMigrationVerifyRunView run, Path workspace,
            cn.rvport.backend.worker.TaskExecutionContext context, List<StoredArtifactView> artifacts)
            throws IOException {
        Path testDir = workspace.resolve("output").resolve("verify").resolve("test");
        if (!Files.isDirectory(testDir, LinkOption.NOFOLLOW_LINKS) || isEmptyDirectory(testDir)) {
            return true;
        }
        byte[] archive = tarGzDirectory(testDir);
        artifacts.add(store(run, context, ARTIFACT_TYPE_VERIFY_REPORT, archive, "application/gzip", ".tar.gz"));
        return false;
    }

    private boolean isEmptyDirectory(Path directory) throws IOException {
        try (Stream<Path> entries = Files.list(directory)) {
            return entries.findAny().isEmpty();
        }
    }

    private StoredArtifactView storeJson(AiMigrationVerifyRunView run,
            cn.rvport.backend.worker.TaskExecutionContext context, String artifactType, Path file)
            throws IOException {
        return store(run, context, artifactType, Files.readAllBytes(file), "application/json", ".json");
    }

    private StoredArtifactView store(AiMigrationVerifyRunView run,
            cn.rvport.backend.worker.TaskExecutionContext context, String artifactType, byte[] content,
            String contentType, String extension) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("artifactVersion", 1L);
        return storedArtifactService.storeImmutable(new StoredArtifactCreateCommand(
                run.projectId(), run.taskId(), StoredArtifactOwnerType.AI_MIGRATION, run.id(),
                artifactType + "_V1", contentType, content, summary, extension), context);
    }

    /** 目录 tar.gz：条目相对 test/ 目录，LONGFILE_POSIX 防超长路径（照 MigrationRunArtifacts 形态）。 */
    private byte[] tarGzDirectory(Path sourceRoot) throws IOException {
        var bytes = new java.io.ByteArrayOutputStream();
        try (var gzip = new java.util.zip.GZIPOutputStream(new java.io.FilterOutputStream(bytes) {
            @Override
            public void write(int value) throws IOException {
                check(1);
                out.write(value);
            }

            @Override
            public void write(byte[] value, int start, int size) throws IOException {
                check(size);
                out.write(value, start, size);
            }

            private void check(int size) throws IOException {
                if ((long) bytes.size() + size > MAX_REPORT_BYTES) {
                    throw new IOException("AI_MIGRATION_VERIFY_REPORT_TOO_LARGE");
                }
            }
        }); var archive = new TarArchiveOutputStream(gzip); Stream<Path> paths = Files.walk(sourceRoot)) {
            archive.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for (Path path : paths.sorted().toList()) {
                if (path.equals(sourceRoot)) {
                    continue;
                }
                // 软链接跳过：TarArchiveEntry(path.toFile(),...) 读 link 目标 size 与 NOFOLLOW
                // 判定写数据不一致，closeArchiveEntry 必炸；验证报告以容器实产文件为准
                if (Files.isSymbolicLink(path)) {
                    continue;
                }
                String entryName = sourceRoot.relativize(path).toString().replace('\\', '/');
                TarArchiveEntry entry = new TarArchiveEntry(path.toFile(), entryName);
                archive.putArchiveEntry(entry);
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    Files.copy(path, archive);
                }
                archive.closeArchiveEntry();
            }
        }
        return bytes.toByteArray();
    }
}

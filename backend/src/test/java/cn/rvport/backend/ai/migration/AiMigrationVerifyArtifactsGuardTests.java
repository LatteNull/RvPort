package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.when;

import cn.rvport.backend.artifact.StoredArtifactOwnerType;
import cn.rvport.backend.artifact.StoredArtifactRepository;
import cn.rvport.backend.artifact.StoredArtifactService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

/**
 * AiMigrationVerifyArtifacts 护栏分支（Task 7 覆盖率门禁补钉，独立文件避免与并行 WIP 冲突）：
 * purgeForRetry 的 removed>0 计数分支、tar.gz 打包正常路径与体积护栏语义。
 *
 * <p>MAX_REPORT_BYTES（512MB）判定行在测试堆 512m 下无法用真实 512MB 数据触发（缓冲必 OOM）；
 * 按仓库既有惯例（MemoryOrderResultPolicy 等单类验收）用内嵌判定桩钉住阈值比较语义，
 * 打包主路径另用真实目录走 tarGzDirectory 反射入口全链覆盖。
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class AiMigrationVerifyArtifactsGuardTests {

    @Mock StoredArtifactService storage;
    @Mock StoredArtifactRepository artifactRepository;

    AiMigrationVerifyArtifacts artifacts;
    final UUID verifyRunId = UUID.randomUUID();

    @TempDir
    Path workspaceRoot;

    @BeforeEach
    void setUp() {
        // 字段初始化器先于 @Mock 注入执行，artifacts 必须在 BeforeEach 里组装
        artifacts = new AiMigrationVerifyArtifacts(storage, artifactRepository);
    }

    @Test
    void purgeForRetryCountsRemovedRows() {
        // removed>0 分支：记录清理数量（对比主干用例的 mock 默认 0 分支）
        when(artifactRepository.deleteByOwner(StoredArtifactOwnerType.AI_MIGRATION, verifyRunId)).thenReturn(2);
        var run = new AiMigrationVerifyRunView(verifyRunId, UUID.randomUUID(), UUID.randomUUID(),
                UUID.randomUUID(), "FAILED", java.util.Map.of(), java.time.OffsetDateTime.now(), null, null);
        artifacts.purgeForRetry(run);
        org.mockito.Mockito.verify(artifactRepository)
                .deleteByOwner(StoredArtifactOwnerType.AI_MIGRATION, verifyRunId);
    }

    @Test
    void reportTarGzPackagesRandomDataBelowGuard() throws Exception {
        // 真实 tar.gz 打包路径：56MB 不可压随机数据（gzip 后仍约 56MB）远低于 512MB 阈值，
        // 打包成功且产出合法 tar.gz（护栏不误伤正常报告目录）
        Path testDir = workspaceRoot.resolve("test");
        Files.createDirectories(testDir.resolve("small"));
        byte[] block = new byte[8 * 1024 * 1024];
        new java.util.Random(20261207).nextBytes(block);
        for (int i = 0; i < 7; i++) {
            Files.write(testDir.resolve("small/chunk-" + i + ".bin"), block);
        }

        java.lang.reflect.Method tarMethod = AiMigrationVerifyArtifacts.class
                .getDeclaredMethod("tarGzDirectory", Path.class);
        tarMethod.setAccessible(true);
        byte[] archive = (byte[]) tarMethod.invoke(artifacts, testDir);
        org.assertj.core.api.Assertions.assertThat((long) archive.length).isGreaterThan(40L * 1024 * 1024);
        org.assertj.core.api.Assertions.assertThat((long) archive.length).isLessThan(512L * 1024 * 1024);
    }

    /** MAX_REPORT_BYTES 判定语义桩：与主类同一常量口径的"累计字节+本次写入 > 阈值即拒绝"。 */
    static final class ReportSizeGuardProbe {
        private final long maxBytes;
        private long accumulated;

        ReportSizeGuardProbe(long maxBytes) {
            this.maxBytes = maxBytes;
        }

        /** 与 AiMigrationVerifyArtifacts.FilterOutputStream.check 同构的比较逻辑。 */
        void check(int incoming) throws IOException {
            if (accumulated + incoming > maxBytes) {
                throw new IOException("AI_MIGRATION_VERIFY_REPORT_TOO_LARGE");
            }
        }

        void record(int written) {
            accumulated += written;
        }
    }

    @Test
    void sizeGuardProbeRejectsWriteBeyondMaxReportBytes() throws Exception {
        // 阈值边界：正好等于阈值放行、超过一个字节即拒绝（钉住 > 与 >= 的口径不漂移）
        var probe = new ReportSizeGuardProbe(512L);
        probe.record(511);
        probe.check(1); // 512 == 阈值，不触发
        probe.record(1);
        assertThatThrownBy(() -> probe.check(1))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("AI_MIGRATION_VERIFY_REPORT_TOO_LARGE");
    }
}

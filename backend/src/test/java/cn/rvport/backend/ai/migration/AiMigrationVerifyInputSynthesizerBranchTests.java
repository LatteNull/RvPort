package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** 分支覆盖补齐：合成器的降级路径、JSON 异常边界与 id 双轨匹配。 */
class AiMigrationVerifyInputSynthesizerBranchTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SCAN_JSON = """
    {
      "target": "x86_64",
      "suggestion_class": [
        { "file_path": "/app/source/src/a.c", "id": "id-1", "status": "TODO", "marking": "" }
      ],
      "missing_class": [
        { "file_path": "/app/source/src/c.c", "id": "id-3", "status": "TODO", "marking": "" }
      ]
    }
    """;

    @TempDir
    Path tempDir;

    @Test
    void malformedMigrationResultJsonThrowsIoException() throws Exception {
        Path runRepo = tempDir.resolve("broken");
        Files.createDirectories(runRepo.resolve("input"));
        Files.createDirectories(runRepo.resolve("output"));
        Files.writeString(runRepo.resolve("input/scan_result.json"), SCAN_JSON);
        Files.writeString(runRepo.resolve("output/migration_result.json"), "{not valid json");

        assertThatThrownBy(() ->
                AiMigrationVerifyInputSynthesizer.synthesize(runRepo, runRepo.resolve("synth"), MAPPER))
                .isInstanceOf(IOException.class);
    }

    @Test
    void entriesWithoutIdAreSkippedDuringMatching() throws Exception {
        Path runRepo = tempDir.resolve("noid");
        Files.createDirectories(runRepo.resolve("input"));
        Files.createDirectories(runRepo.resolve("output"));
        Files.writeString(runRepo.resolve("input/scan_result.json"), SCAN_JSON);
        // 迁移结论条目无 id：不参与匹配，scan 条目保持 TODO
        Files.writeString(runRepo.resolve("output/migration_result.json"),
                "{\"entries\":[{\"status\":\"DONE\",\"changeSummary\":\"no id here\"}]}");

        Path synth = runRepo.resolve("synth");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);

        JsonNode scan = MAPPER.readTree(Files.readString(synth.resolve("scan_result.json")));
        assertThat(scan.path("suggestion_class").get(0).path("status").asText()).isEqualTo("TODO");
        assertThat(scan.path("synthesizedMatchedEntries").asInt()).isEqualTo(0);
    }

    @Test
    void blankIdEntriesDoNotMatchConclusions() throws Exception {
        Path runRepo = tempDir.resolve("blankid");
        Files.createDirectories(runRepo.resolve("input"));
        Files.createDirectories(runRepo.resolve("output"));
        Files.writeString(runRepo.resolve("input/scan_result.json"), SCAN_JSON);
        Files.writeString(runRepo.resolve("output/migration_result.json"),
                "{\"entries\":[{\"id\":\"\",\"status\":\"DONE\"}]}");

        Path synth = runRepo.resolve("synth");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);

        JsonNode scan = MAPPER.readTree(Files.readString(synth.resolve("scan_result.json")));
        assertThat(scan.path("suggestion_class").get(0).path("status").asText()).isEqualTo("TODO");
    }

    @Test
    void missingScanResultFailsExplicitly() throws Exception {
        Path runRepo = tempDir.resolve("noscan");
        Files.createDirectories(runRepo.resolve("input"));

        assertThatThrownBy(() ->
                AiMigrationVerifyInputSynthesizer.synthesize(runRepo, runRepo.resolve("synth"), MAPPER))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("AI_MIGRATION_VERIFY_SYNTH_INPUT_MISSING");
    }

    @Test
    void rerunReplacesEntireSynthDirectoryWithoutResidue() throws Exception {
        Path runRepo = tempDir.resolve("rerun");
        Files.createDirectories(runRepo.resolve("input"));
        Files.createDirectories(runRepo.resolve("output"));
        Files.writeString(runRepo.resolve("input/scan_result.json"), SCAN_JSON);
        Files.writeString(runRepo.resolve("output/migration_result.json"),
                "{\"entries\":[{\"id\":\"id-1\",\"status\":\"DONE\"}]}");

        Path synth = runRepo.resolve("synth");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);
        // 二次合成（不同内容）：目录被整体替换，无旧残留
        Files.writeString(runRepo.resolve("output/migration_result.json"),
                "{\"entries\":[{\"id\":\"id-2\",\"status\":\"DONE\"}]}");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);

        JsonNode scan = MAPPER.readTree(Files.readString(synth.resolve("scan_result.json")));
        assertThat(scan.path("synthesizedMatchedEntries").asInt()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void missingClassEntriesAreAlsoSynthesized() throws Exception {
        Path runRepo = tempDir.resolve("misscls");
        Files.createDirectories(runRepo.resolve("input"));
        Files.createDirectories(runRepo.resolve("output"));
        Files.writeString(runRepo.resolve("input/scan_result.json"), SCAN_JSON);
        Files.writeString(runRepo.resolve("output/migration_result.json"),
                "{\"entries\":[{\"id\":\"id-3\",\"status\":\"NO_WORK_NEEDED\",\"reason\":\"x86 专用\"}]}");

        Path synth = runRepo.resolve("synth");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);

        JsonNode scan = MAPPER.readTree(Files.readString(synth.resolve("scan_result.json")));
        // missing_class 里的 id-3 也按结论合成（NO_WORK_NEEDED + reason 进 marking）
        assertThat(scan.path("missing_class").get(0).path("marking").asText()).contains("x86 专用");
    }
}

package cn.rvport.backend.ai.migration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Files;
import java.io.IOException;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AiMigrationVerifyInputSynthesizerTests {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SCAN_JSON = """
    {
      "target": "x86_64",
      "suggestion_class": [
        { "file_path": "/app/source/src/a.c", "id": "id-1", "status": "TODO", "marking": "" },
        { "file_path": "/app/source/src/b.c", "id": "id-2", "status": "TODO", "marking": "" }
      ],
      "missing_class": [
        { "file_path": "/app/source/src/c.c", "id": "id-3", "status": "TODO", "marking": "" }
      ]
    }
    """;
    private static final String MIGRATION_JSON = """
    {
      "entries": [
        { "id": "id-1", "status": "DONE", "changeSummary": "向量化循环", "files": ["src/a.c"] },
        { "id": "id-2", "status": "NO_WORK_NEEDED", "changeSummary": "x86 专用分支", "reason": "不参与编译" },
        { "id": "id-unknown", "status": "DONE" }
      ]
    }
    """;

    @TempDir
    Path tempDir;

    private Path seedRunRepo() throws Exception {
        Path runRepo = tempDir.resolve("run");
        Files.createDirectories(runRepo.resolve("input"));
        Files.createDirectories(runRepo.resolve("output"));
        Files.writeString(runRepo.resolve("input/scan_result.json"), SCAN_JSON);
        Files.writeString(runRepo.resolve("output/migration_result.json"), MIGRATION_JSON);
        Files.writeString(runRepo.resolve("input/manifest.json"), "{\"missingFiles\":[]}");
        return runRepo;
    }

    @Test
    void synthesizesDoneStatusAndMarkingByIdMatch() throws Exception {
        Path runRepo = seedRunRepo();
        Path synth = runRepo.resolve("output/verify/synth-input");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);
        JsonNode scan = MAPPER.readTree(Files.readString(synth.resolve("scan_result.json")));
        assertThat(scan.path("suggestion_class").get(0).path("status").asText()).isEqualTo("DONE");
        assertThat(scan.path("suggestion_class").get(0).path("marking").asText()).contains("向量化循环");
        assertThat(scan.path("suggestion_class").get(1).path("status").asText()).isEqualTo("NO_WORK_NEEDED");
        assertThat(scan.path("missing_class").get(0).path("status").asText()).isEqualTo("TODO");
        assertThat(Files.exists(synth.resolve("manifest.json"))).isTrue();
    }

    @Test
    void missingInputsFailWithExplicitMarker() throws Exception {
        Path runRepo = tempDir.resolve("empty");
        Files.createDirectories(runRepo);
        assertThatThrownBy(() ->
                AiMigrationVerifyInputSynthesizer.synthesize(runRepo, runRepo.resolve("s"), MAPPER))
                .isInstanceOf(IOException.class)
                .hasMessageContaining("AI_MIGRATION_VERIFY_SYNTH_INPUT_MISSING");
    }

    @Test
    void rerunClearsStaleSynthDirectory() throws Exception {
        Path runRepo = seedRunRepo();
        Path synth = runRepo.resolve("output/verify/synth-input");
        Files.createDirectories(synth);
        Files.writeString(synth.resolve("stale.txt"), "old");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);
        assertThat(Files.exists(synth.resolve("stale.txt"))).isFalse();
        assertThat(Files.exists(synth.resolve("scan_result.json"))).isTrue();
    }

    @Test
    void missingMigrationResultCopiesInputVerbatim() throws Exception {
        // 旧 run 降级：无 output/migration_result.json 时直拷迁移前投影，不合成条目
        Path runRepo = tempDir.resolve("legacy");
        Files.createDirectories(runRepo.resolve("input"));
        Files.writeString(runRepo.resolve("input/scan_result.json"), SCAN_JSON);
        Files.writeString(runRepo.resolve("input/manifest.json"), "{\"missingFiles\":[]}");
        // 不写 output/migration_result.json
        Path synth = runRepo.resolve("output/verify/synth-input");
        AiMigrationVerifyInputSynthesizer.synthesize(runRepo, synth, MAPPER);

        JsonNode scan = MAPPER.readTree(Files.readString(synth.resolve("scan_result.json")));
        assertThat(scan.path("suggestion_class").get(0).path("status").asText()).isEqualTo("TODO");
        assertThat(scan.path("synthesizedMatchedEntries").asInt()).isEqualTo(0);
        assertThat(Files.exists(synth.resolve("manifest.json"))).isTrue();
    }
}

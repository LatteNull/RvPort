package cn.rvport.backend.ai.migration;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 构建验证输入合成（修订 1 补遗）：verify 的 /app/input 必须呈现"迁移后状态"的
 * scan_result.json（条目 DONE + marking），否则技能按前置合同判"全 TODO 无可验证产物"
 * 恒 FAIL——冒烟实测确认的缺陷。
 *
 * <p>合成来源：run 仓库 input/scan_result.json（迁移前投影，条目 id 投影合同双轨）+
 * output/migration_result.json（迁移结论 entries[].id 同为条目 UUID）。按 id 匹配置
 * status/marking；无匹配条目保持原状。manifest.json 一并复制（技能读取）。
 *
 * <p>合成副本写 {@code output/verify/synth-input/}，容器挂载 /app/input 指向该目录
 * （ExecutorContainerCommandFactory 的 inputHostPath，同 outputHostPath 先例）。迁移前的
 * 原始 input/ 不动（审计保留）。
 */
public final class AiMigrationVerifyInputSynthesizer {

    private AiMigrationVerifyInputSynthesizer() {
    }

    /**
     * 合成结果：synthDir 内含 scan_result.json（迁移后状态）与 manifest.json。
     *
     * @param runRepo     run 仓库根（含 input/ 与 output/）
     * @param synthDir    合成输出目录（调用方保证位于 output/verify/ 下；已存在则先清空）
     * @throws IOException 读输入/写副本失败（调用方转 FAILED 终态并留痕）
     */
    public static void synthesize(Path runRepo, Path synthDir, ObjectMapper mapper) throws IOException {
        Path inputScan = runRepo.resolve("input").resolve("scan_result.json");
        Path inputManifest = runRepo.resolve("input").resolve("manifest.json");
        Path migrationResult = runRepo.resolve("output").resolve("migration_result.json");
        if (Files.notExists(inputScan)) {
            // scan_result 缺失 = run 仓库结构异常，显性报错（真异常不静默）
            throw new IOException("AI_MIGRATION_VERIFY_SYNTH_INPUT_MISSING " + inputScan);
        }
        // migration_result.json 缺失（旧 run 兼容）→ 降级直拷迁移前投影，不合成条目

        if (Files.exists(synthDir)) {
            try (var walk = Files.walk(synthDir)) {
                walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
            }
        }
        Files.createDirectories(synthDir);

        JsonNode scan = mapper.readTree(Files.readString(inputScan));
        JsonNode migration = Files.exists(migrationResult)
                ? mapper.readTree(Files.readString(migrationResult))
                : null; // 旧 run（无迁移结论文件）降级：保持迁移前投影原样，不合成条目

        // 迁移结论索引：entries[].id → {status, changeSummary, reason}；旧 run 无结论文件→空索引
        Map<String, JsonNode> conclusionById = new LinkedHashMap<>();
        for (JsonNode entry : migration == null ? com.fasterxml.jackson.databind.node.MissingNode.getInstance()
                : migration.path("entries")) {
            String id = entry.path("id").asText(null);
            if (id != null && !id.isBlank()) {
                conclusionById.put(id, entry);
            }
        }

        // 按投影合同双轨匹配：scan_result 条目 id（evidence.scannerFindingId 覆写的 UUID）。
        // suggestion_class[] 与 missing_class[] 两个数组都要覆盖。
        int matched = 0;
        for (String group : new String[]{"suggestion_class", "missing_class"}) {
            JsonNode items = scan.path(group);
            if (items.isArray()) {
                for (JsonNode item : items) {
                    if (item instanceof ObjectNode obj && tryApply(obj, conclusionById)) {
                        matched++;
                    }
                }
            }
        }

        // 写副本（缩进保持与输入一致的处理从简：2 空格，技能读取是 JSON 解析不依赖缩进）
        ((ObjectNode) scan).put("synthesizedForVerification", true);
        ((ObjectNode) scan).put("synthesizedMatchedEntries", matched);
        Files.writeString(synthDir.resolve("scan_result.json"),
                mapper.writerWithDefaultPrettyPrinter().writeValueAsString(scan));
        if (Files.exists(inputManifest)) {
            Files.copy(inputManifest, synthDir.resolve("manifest.json"),
                    StandardCopyOption.REPLACE_EXISTING);
        }
    }

    /** 按 id 命中迁移结论则置 DONE + marking（changeSummary 摘要），返回是否命中。 */
    private static boolean tryApply(ObjectNode item, Map<String, JsonNode> conclusionById) {
        String id = resolveItemId(item);
        JsonNode conclusion = id == null ? null : conclusionById.get(id);
        if (conclusion == null) {
            return false;
        }
        String status = conclusion.path("status").asText("DONE");
        item.put("status", status);
        String marking = "无异常";
        String changeSummary = conclusion.path("changeSummary").asText("");
        if (!changeSummary.isBlank()) {
            marking = "无异常；迁移说明：" + changeSummary;
        }
        String reason = conclusion.path("reason").asText("");
        if (!reason.isBlank()) {
            marking += "；" + reason;
        }
        item.put("marking", marking);
        return true;
    }

    /**
     * 条目 id 解析（投影双轨合同）：id 字段（平台投影时覆写为条目 UUID）优先，
     * 退回 evidence.scannerFindingId。
     */
    private static String resolveItemId(ObjectNode item) {
        String id = item.path("id").asText(null);
        if (id == null || id.isBlank()) {
            id = item.path("evidence").path("scannerFindingId").asText(null);
        }
        return (id == null || id.isBlank()) ? null : id;
    }
}

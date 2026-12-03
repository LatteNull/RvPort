package cn.rvport.backend.ai.migration;

import cn.rvport.backend.kb.FindingView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 报告条目 → 迁移投影的输入适配（change add-migration-report-loop 任务 1.1）。
 *
 * <p>迁移输入源从 KB 扫描 findings 切换为当前评估报告的全部条目。报告条目经
 * {@code ReviewWorkspaceRepository.items(reportId)} 读出为 {@code Map}（camelCase 键），
 * 本适配器将其还原为投影器消费的 {@link FindingView} 形态——身份经
 * {@code originalSnapshot.evidence.scannerFindingId} 对齐（双轨同源，投影合同零改动）。
 *
 * <p>语义（spec：迁移输入必须取自当前评估报告的全部条目）：
 * <ul>
 *   <li>全部 SCANNER 条目投影，MUST NOT 以 reviewState（TO_FIX 与否）过滤；</li>
 *   <li>MANUAL 条目也参与迁移：以条目自身 UUID 合成 scannerFindingId（回写匹配键），
 *       agent 按人工描述执行迁移，结果回写到同一 MANUAL 条目；</li>
 *   <li>report_review_items.id 即条目身份——适配层保证每条产出的
 *       evidence.scannerFindingId 非空，供 MigrationStatusWriter 回写定位。</li>
 * </ul>
 */
final class AiMigrationReportItems {

    private AiMigrationReportItems() {
    }

    /** 适配结果：可投影 findings + 跳过的条目（无文件路径等无法定位的条目）。 */
    record Adapted(List<FindingView> findings, List<String> skippedManual) {
    }

    static Adapted adapt(List<Map<String, Object>> reportItems) {
        List<FindingView> findings = new ArrayList<>();
        List<String> skipped = new ArrayList<>();
        for (Map<String, Object> item : reportItems) {
            String origin = text(item.get("origin"));
            Map<String, Object> original = map(item.get("originalSnapshot"));
            Map<String, Object> evidence = map(original.get("evidence"));
            // 条目自身 UUID（report_review_items.id）：所有条目类型的唯一身份与回写匹配键
            String itemId = text(item.get("id"));

            if ("MANUAL".equals(origin)) {
                // ── 人工条目：以条目 UUID 合成 scannerFindingId，与 SCANNER 条目同流程迁移 ──
                String filePath = text(original.get("filePath")) != null
                        ? text(original.get("filePath"))
                        : text(item.get("relativePath"));
                if (filePath == null || filePath.isBlank()) {
                    skipped.add(text(item.get("title")));
                    continue;
                }
                // 合成 evidence：注入 scannerFindingId = 条目 UUID（回写匹配键）
                Map<String, Object> synthEvidence = new LinkedHashMap<>(evidence);
                synthEvidence.putIfAbsent("scannerFindingId", itemId);
                synthEvidence.putIfAbsent("factKind", "manual");
                findings.add(toManualFinding(item, original, Map.copyOf(synthEvidence), filePath));
            } else if ("SCANNER".equals(origin)) {
                // ── 扫描条目：走既有逻辑（上游的 instanceof 空白校验形态） ──
                if (!(evidence.get("scannerFindingId") instanceof String scannerId) || scannerId.isBlank()) {
                    // SCANNER 条目必带 scannerFindingId（快照工厂契约）；防御性跳过
                    skipped.add(text(item.get("title")));
                    continue;
                }
                findings.add(toFinding(item, original, evidence));
            } else {
                skipped.add(text(item.get("title")));
            }
        }
        return new Adapted(List.copyOf(findings), List.copyOf(skipped));
    }

    /** SCANNER 条目 → FindingView（原有逻辑，不改）。 */
    private static FindingView toFinding(Map<String, Object> item, Map<String, Object> original,
            Map<String, Object> evidence) {
        UUID id = uuid(item.get("id"));
        return new FindingView(
                id,
                uuid(item.get("projectId")),
                uuid(original.get("scanRunId")),
                uuid(original.get("sourceRevisionId")),
                text(original.get("ruleId")),
                text(original.get("category")),
                text(original.get("severity")),
                text(original.get("title")),
                text(original.get("description")),
                text(item.get("relativePath")),
                integer(item.get("startLine")),
                integer(item.get("endLine")),
                text(evidence.get("symbol")) != null ? text(evidence.get("symbol")) : text(original.get("symbol")),
                evidence,
                text(original.get("suggestion")),
                text(original.get("fingerprint")),
                text(original.get("status")),
                null);
    }

    /**
     * MANUAL 条目 → FindingView。
     * scannerFindingId 合成为条目自身 UUID（MigrationStatusWriter 回写匹配键）。
     */
    private static FindingView toManualFinding(Map<String, Object> item, Map<String, Object> original,
            Map<String, Object> evidence, String filePath) {
        UUID itemId = uuid(item.get("id"));
        return new FindingView(
                itemId,
                uuid(item.get("projectId")),
                null,
                uuid(original.get("sourceRevisionId")),
                "MANUAL",
                "manual",
                text(original.get("severity")) != null ? text(original.get("severity")) : "MEDIUM",
                text(item.get("title")),
                text(original.get("description")),
                filePath,
                integer(original.get("lineStart")),
                integer(original.get("lineEnd")),
                null,
                evidence,
                text(original.get("suggestion")),
                itemId.toString(),
                "OPEN",
                null);
    }

    private static String text(Object value) {
        return value == null ? null : value.toString();
    }

    private static Integer integer(Object value) {
        return value instanceof Number number ? number.intValue() : null;
    }

    private static UUID uuid(Object value) {
        return value == null ? null : UUID.fromString(value.toString());
    }

    private static Map<String, Object> map(Object value) {
        return value instanceof Map<?, ?> raw
                ? (Map<String, Object>) raw
                : Map.of();
    }
}

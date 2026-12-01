package cn.rvport.backend.report.review;

import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Map;

/** 与内存查询共享公开正文白名单；bytea 的无符号比较对应 Java UTF-16 字符顺序。 */
record ReviewQueryProjection(Object evidence, String evidenceOrigin, String[] segments, String risk,
        String kind, int rank, byte[] path, byte[] title, byte[] state, byte[] created) {
    static ReviewQueryProjection from(Map<String,Object> item) {
        return new ReviewQueryProjection(item.get("displayEvidence"), text(item.get("displayEvidenceOrigin")),
                ReviewDisplayTextExtractor.text(item).map(value->value.toLowerCase(Locale.ROOT)).distinct().toArray(String[]::new),
                text(value(item,"riskLevel")),text(value(item,"findingKind")),rank(text(value(item,"riskLevel"))),
                key(item.get("relativePath")),key(item.get("title")),key(item.get("reviewState")),key(item.get("createdAt")));
    }
    static Object value(Map<String,Object> item,String field) {
        if(item.containsKey(field)) return item.get(field);
        return item.get("originalSnapshot") instanceof Map<?,?> original?original.get(field):null;
    }
    static int rank(String risk) {
        return switch(risk) {case "CRITICAL"->0;case "HIGH"->1;case "MEDIUM"->2;case "LOW"->3;
            case "INFO"->4;case "COMMENT"->5;default->6;};
    }
    static String text(Object value) {return value==null?"":value.toString();}
    static byte[] key(Object value) {return text(value).getBytes(StandardCharsets.UTF_16BE);}
}

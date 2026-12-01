package cn.rvport.backend.report.review;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** 服务端可信失败分类；不携带原始源码、模型输出或服务器路径。 */
public final class ReportAiFailure extends IOException {
    private Map<String,Object> diagnostics;
    public ReportAiFailure(String code,String phase,String kind,long actual,long limit,String unit,boolean atLeast) {
        super(code);
        var values=new LinkedHashMap<String,Object>();
        values.put("phase",switch(phase){case "EXECUTION"->"EXECUTE";case "OUTPUT","VALIDATION"->"VALIDATE_OUTPUT";case "CREATE"->"PLAN";default->phase;});
        values.put("limitKind",switch(kind){case "COUNT"->"ITEM_COUNT";case "SIZE"->"WORKSPACE_BYTES";case "TIME"->"ACTIVE_SECONDS";
            case "OUTPUT"->"OUTPUT_BYTES";case "RECORD"->"OUTPUT_RECORD_CHARACTERS";default->kind;});
        values.put("actual",actual);values.put("limit",limit);
        values.put("unit",unit.toUpperCase(java.util.Locale.ROOT));values.put("actualRelation",atLeast?"AT_LEAST":"EXACT");values.put("retryable",false);
        values.put("recoveryAction","ADJUST_INPUT_OR_CONFIGURATION");
        values.put("message","复核输入或执行资源不符合限制，请调整输入或配置后重新发起");
        values.put("messageEn","Review input or execution resources exceed the limit; adjust the input or configuration and start a new task");
        diagnostics=Map.copyOf(values);
    }
    public Map<String,Object> diagnostics() {return diagnostics;}
    public ReportAiFailure context(Map<String,Object> facts) {
        var enriched=new LinkedHashMap<>(diagnostics);enriched.putAll(facts);diagnostics=Map.copyOf(enriched);return this;
    }
    public static ReportAiFailure invalid(String code) {return new ReportAiFailure(code,"VALIDATION","INPUT_INVALID",0,0,"objects",false);}
}

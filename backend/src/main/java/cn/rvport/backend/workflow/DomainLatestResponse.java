package cn.rvport.backend.workflow;

public record DomainLatestResponse<T>(
        ProjectContextSnapshot context,
        DomainLatestFreshness freshness,
        DomainLatestExecutionResponse execution,
        T result,
        T currentResult,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        java.util.Map<String,Object> sourceWorkspace,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        ProjectContextSnapshot analysisContext,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        cn.rvport.backend.source.validation.ValidationSourceContext validationContext
) {
    public DomainLatestResponse(ProjectContextSnapshot context,DomainLatestFreshness freshness,
            DomainLatestExecutionResponse execution,T result,T currentResult,java.util.Map<String,Object> sourceWorkspace) {
        this(context,freshness,execution,result,currentResult,sourceWorkspace,null,null);
    }
    public DomainLatestResponse<T> withValidation(ProjectContextSnapshot analysis,cn.rvport.backend.source.validation.ValidationSourceContext validation) {
        return new DomainLatestResponse<>(context,freshness,execution,result,currentResult,sourceWorkspace,analysis,validation);
    }
    public DomainLatestResponse(ProjectContextSnapshot context,DomainLatestFreshness freshness,
            DomainLatestExecutionResponse execution,T result,T currentResult) {
        this(context,freshness,execution,result,currentResult,null);
    }
    public DomainLatestResponse<T> withSourceWorkspace(java.util.Map<String,Object> workspace) {
        return new DomainLatestResponse<>(context,freshness,execution,result,currentResult,workspace,analysisContext,validationContext);
    }
    public DomainLatestResponse(ProjectContextSnapshot context, DomainLatestFreshness freshness,
            DomainLatestExecutionResponse execution, T result) {
        this(context, freshness, execution, result, null);
    }
    public static <T> DomainLatestResponse<T> empty(ProjectContextSnapshot context) {
        return new DomainLatestResponse<>(context, DomainLatestFreshness.EMPTY, null, null);
    }

    public static <T> DomainLatestResponse<T> current(
            ProjectContextSnapshot context,
            DomainLatestExecutionResponse execution,
            T result
    ) {
        return new DomainLatestResponse<>(context, DomainLatestFreshness.CURRENT, execution, result);
    }

    public static <T> DomainLatestResponse<T> stale(
            ProjectContextSnapshot context,
            DomainLatestExecutionResponse execution,
            T result
    ) {
        return new DomainLatestResponse<>(context, DomainLatestFreshness.STALE, execution, result);
    }
}

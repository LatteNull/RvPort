package cn.rvport.backend.workflow;

public record DomainLatestResponse<T>(
        ProjectContextSnapshot context,
        DomainLatestFreshness freshness,
        DomainLatestExecutionResponse execution,
        T result,
        T currentResult,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        java.util.Map<String,Object> sourceWorkspace
) {
    public DomainLatestResponse(ProjectContextSnapshot context,DomainLatestFreshness freshness,
            DomainLatestExecutionResponse execution,T result,T currentResult) {
        this(context,freshness,execution,result,currentResult,null);
    }
    public DomainLatestResponse<T> withSourceWorkspace(java.util.Map<String,Object> workspace) {
        return new DomainLatestResponse<>(context,freshness,execution,result,currentResult,workspace);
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

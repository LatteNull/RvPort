package cn.rvport.backend.workflow;

import java.util.List;

public record StageReadinessResponse(
        String stageId,
        ProjectContextSnapshot context,
        List<StagePrerequisiteResponse> prerequisites,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        ProjectContextSnapshot analysisContext,
        @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL)
        cn.rvport.backend.source.validation.ValidationSourceContext validationContext
) {
    public StageReadinessResponse(String stageId,ProjectContextSnapshot context,List<StagePrerequisiteResponse> prerequisites) {
        this(stageId,context,prerequisites,null,null);
    }
}

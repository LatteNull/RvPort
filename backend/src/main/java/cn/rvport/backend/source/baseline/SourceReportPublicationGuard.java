package cn.rvport.backend.source.baseline;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.report.ReportRepository;
import cn.rvport.backend.report.review.ReportReviewManifest;
import cn.rvport.backend.task.TaskRepository;
import org.springframework.stereotype.Service;
import java.util.UUID;

/** 发布旧固定源码的结果可以留历史，但不能覆盖当前报告或推进过期自动链。 */
@Service
public class SourceReportPublicationGuard {
    private final ReportRepository reports;
    private final TaskRepository tasks;
    private final SourceTaskGate gate;
    private final SourceAnalysisChainRepository chains;
    private final SourceBaselineConfirmationRepository confirmations;
    public SourceReportPublicationGuard(ReportRepository reports,TaskRepository tasks,SourceTaskGate gate,
            SourceAnalysisChainRepository chains,SourceBaselineConfirmationRepository confirmations) {
        this.reports=reports;this.tasks=tasks;this.gate=gate;this.chains=chains;this.confirmations=confirmations;
    }
    public boolean current(UUID id,ReportReviewManifest manifest) {
        var report=reports.findById(id).orElseThrow(()->SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED"));
        var task=tasks.findRecordById(report.taskId()).orElseThrow(()->SourceWorkspace.conflict("SOURCE_INPUT_SUPERSEDED"));
        try {gate.requireExecution(manifest.projectId(),"REPORT_GENERATE",task.getInputSnapshot());}
        catch(ApiException ex) {return false;}
        var chain=chains.forReport(manifest.projectId(),id).orElse(null);
        return chain==null || chain.state()==SourceAnalysisChainRepository.State.REPORT_RUNNING
                && SourceAnalysisChainService.sameGuard(chain.reportGuard(),confirmations.reportGuard(manifest.projectId()));
    }
}

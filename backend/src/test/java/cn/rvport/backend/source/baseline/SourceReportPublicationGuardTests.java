package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.jooq.tables.records.TasksRecord;
import cn.rvport.backend.report.*;
import cn.rvport.backend.report.review.*;
import cn.rvport.backend.task.*;
import java.util.*;
import org.jooq.JSONB;
import org.junit.jupiter.api.Test;

class SourceReportPublicationGuardTests {
    @Test void onlyUnchangedSourceAndUnmodifiedAutomaticReportGuardCanPublishCurrent() {
        var reports=mock(ReportRepository.class);var tasks=mock(TaskRepository.class);var gate=mock(SourceTaskGate.class);
        var chains=mock(SourceAnalysisChainRepository.class);var confirmations=mock(SourceBaselineConfirmationRepository.class);
        var service=new SourceReportPublicationGuard(reports,tasks,gate,chains,confirmations);
        UUID report=UUID.randomUUID(),project=UUID.randomUUID(),source=UUID.randomUUID(),task=UUID.randomUUID(),actor=UUID.randomUUID();
        var manifest=new ReportReviewManifest(project,source,"ctx",ReportMode.STANDARD,null,null,List.of(),null,null);
        assertThatThrownBy(()->service.current(report,manifest)).hasMessageContaining("替代");
        when(reports.findById(report)).thenReturn(Optional.of(new ReportView(report,project,task,source,ReportType.EVALUATION,TaskStatus.RUNNING,"r",Map.of(),null,actor,null,null)));
        assertThatThrownBy(()->service.current(report,manifest)).hasMessageContaining("替代");
        var record=new TasksRecord();record.setInputSnapshot(JSONB.valueOf("{\"sourceBaseline\":{}}"));when(tasks.findRecordById(task)).thenReturn(Optional.of(record));
        assertThat(service.current(report,manifest)).isTrue();verify(gate).requireExecution(project,"REPORT_GENERATE",record.getInputSnapshot());
        for(var state:SourceAnalysisChainRepository.State.values()) {
            var chain=new SourceAnalysisChainRepository.Chain(UUID.randomUUID(),project,UUID.randomUUID(),actor,1,state,Map.of(),Map.of("generationSequence",1),null);
            when(chains.forReport(project,report)).thenReturn(Optional.of(chain));when(confirmations.reportGuard(project)).thenReturn(Map.of("generationSequence",1L));
            assertThat(service.current(report,manifest)).isEqualTo(state==SourceAnalysisChainRepository.State.REPORT_RUNNING);
            when(confirmations.reportGuard(project)).thenReturn(Map.of("generationSequence",2));assertThat(service.current(report,manifest)).isFalse();
        }
        doThrow(SourceWorkspace.conflict("SOURCE_BASELINE_PENDING")).when(gate).requireExecution(any(),any(),any());assertThat(service.current(report,manifest)).isFalse();
    }
}

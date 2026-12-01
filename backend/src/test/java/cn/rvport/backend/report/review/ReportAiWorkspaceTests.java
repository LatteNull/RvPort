package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.artifact.*;
import cn.rvport.backend.worker.TaskExecutionContext;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ByteArrayResource;

class ReportAiWorkspaceTests {
    final ReportAiBatchPlanTests fixture=new ReportAiBatchPlanTests();
    final TaskExecutionContext context=mock(TaskExecutionContext.class);
    final StoredArtifactService artifacts=mock(StoredArtifactService.class);
    @Test void streamsLargeEvidenceAndSharedAnalysisOnceAndReusesSourceAcrossBatches() throws Exception {
        var first=fixture.item(1,"SCANNER",ReviewState.TO_FIX,"证据".repeat(60000));
        var second=fixture.item(2,"SCANNER",ReviewState.PENDING_REVIEW);
        var source=new ReportInputSelectionPolicy.Source("KB_FINDING",fixture.source,"SUCCEEDED","v1",null,Map.of("limitations","约束".repeat(50000)),List.of(),List.of());
        var selection=new ReportInputSelectionPolicy.Selection(fixture.project,fixture.source,"ctx",List.of(source));
        byte[] code="x\r\ny\rz\n".getBytes(StandardCharsets.UTF_8);UUID artifact=UUID.randomUUID();
        var file=new ReportSourceSnapshotService.File("file","a.c",SourceSelection.hash(code),4,artifact,true,null);
        when(artifacts.download(artifact)).thenReturn(new StoredArtifactResource(null,new ByteArrayResource(code)));
        var manifest=new ReportReviewManifest(fixture.project,fixture.source,"ctx",ReportMode.AI_ENHANCED,selection,
                new ReportSourceSnapshotService.Manifest(fixture.source,"hash",List.of(file),null),List.of(first,second),null,null);
        var plan=ReportAiBatchPlan.create(manifest,fixture.mapper,fixture.limits(1,20));Path root;
        try(var workspace=new ReportAiWorkspace(fixture.mapper,fixture.limits(1,20),context)) {
            root=workspace.root();workspace.prepare(manifest,plan,artifacts);workspace.batch(manifest,plan,0);
            var row=fixture.mapper.readTree(Files.readString(root.resolve("input/findings.jsonl")));
            assertThat(row.path("detailRef").asText()).isEqualTo("detail:"+first.id());assertThat(row.has("finding")).isFalse();
            var metadata=fixture.mapper.readTree(Files.readString(root.resolve("input/manifest.json")));
            assertThat(metadata.path("schemaVersion").asText()).isEqualTo("report-ai-review.v2");
            String ref=row.path("detailRef").asText();long cursor=0;var rebuilt=new StringBuilder();
            while(true) {
                var page=fixture.mapper.readTree(ReportEvidenceReader.read(root.resolve("input"),ref,Long.toString(cursor)));
                rebuilt.append(page.path("content").asText());if(!page.path("hasMore").asBoolean())break;cursor=page.path("nextCursor").asLong();
            }
            assertThat(fixture.mapper.readTree(rebuilt.toString())).isEqualTo(fixture.mapper.valueToTree(first));
            assertThatThrownBy(()->ReportEvidenceReader.read(root.resolve("input"),"detail:"+second.id())).hasMessage("REPORT_AI_READER_INPUT_INVALID");
            var process=new ProcessBuilder("java","-jar",root.resolve("input/reader.jar").toString(),ref,"0").redirectErrorStream(true).start();
            String output=new String(process.getInputStream().readAllBytes(),StandardCharsets.UTF_8);
            assertThat(process.waitFor()).isZero();assertThat(fixture.mapper.readTree(output).path("ref").asText()).isEqualTo(ref);
            Files.writeString(root.resolve("output/results.jsonl"),"old");workspace.batch(manifest,plan,1);
            assertThat(root.resolve("output/results.jsonl")).doesNotExist();
            assertThatThrownBy(()->ReportEvidenceReader.read(root.resolve("input"),ref)).hasMessage("REPORT_AI_READER_INPUT_INVALID");
            assertThat(Files.readString(root.resolve("input/registry.properties"))).contains("analysis");
            try(var files=Files.list(root.resolve("input/objects"))) {assertThat(files.filter(p->p.getFileName().toString().startsWith("run-")).count()).isOne();}
            verify(artifacts,times(1)).download(artifact);workspace.verify();assertThat(workspace.bytes()).isGreaterThan(256*1024);
            Files.writeString(root.resolve("input/objects/item-"+first.id()+".json"),"tampered");
            assertThatThrownBy(workspace::verify).hasMessage("REPORT_AI_INPUT_MODIFIED");
        }
        assertThat(root).doesNotExist();
    }
    @Test void exactWorkspaceQuotaIsTypedAndAllFilesAreRemovedOnFailure() throws Exception {
        var budget=new ReportAiBudget(1,4096,4096,2,10000,1000,10);
        var manifest=fixture.manifest(List.of(fixture.item(1,"SCANNER",ReviewState.TO_FIX,"x".repeat(20000))));
        Path root;
        try(var workspace=new ReportAiWorkspace(fixture.mapper,budget,context)) {
            root=workspace.root();
            assertThatThrownBy(()->workspace.prepare(manifest,ReportAiBatchPlan.create(manifest,fixture.mapper,budget),artifacts))
                    .isInstanceOfSatisfying(ReportAiFailure.class,f->assertThat(f.diagnostics()).containsEntry("limitKind","WORKSPACE_BYTES").containsEntry("actualRelation","AT_LEAST"));
        }
        assertThat(root).doesNotExist();verifyNoInteractions(artifacts);
    }
}

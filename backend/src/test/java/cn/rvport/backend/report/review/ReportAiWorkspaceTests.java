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

    @Test void unavailableSourceStaysInNavigationButCannotBeCitedAsVerifiedCode() throws Exception {
        var missing=new ReportSourceSnapshotService.File("missing","missing.c","hash",1,null,true,"ARTIFACT_MISSING");
        var unreadable=new ReportSourceSnapshotService.File("binary","binary.c","hash",1,UUID.randomUUID(),false,"BINARY_FILE");
        var item=fixture.item(1,"SCANNER",ReviewState.TO_FIX);
        var manifest=manifest(List.of(missing,unreadable),List.of(item),null);
        try(var workspace=new ReportAiWorkspace(fixture.mapper,fixture.limits(4,20),context)) {
            var plan=ReportAiBatchPlan.create(manifest,fixture.mapper);
            workspace.prepare(manifest,plan,artifacts);workspace.batch(manifest,plan,0);
            assertThat(workspace.allowed(List.of(item)).get(item.id())).containsExactly("analysis:"+item.id());
            var rows=Files.readAllLines(workspace.root().resolve("input/source-index-0.jsonl"));
            assertThat(rows).hasSize(2);
            for(String row:rows) {
                var node=fixture.mapper.readTree(row);
                assertThat(node.path("contextAvailable").asBoolean()).isFalse();
                assertThat(node.path("sourceRef").isNull()).isTrue();
                assertThat(node.path("reasonCode").asText()).isIn("ARTIFACT_MISSING","BINARY_FILE");
            }
            var finding=fixture.mapper.readTree(Files.readString(workspace.root().resolve("input/findings.jsonl")));
            assertThat(finding.path("sourceAvailable").asBoolean()).isFalse();
            verifyNoInteractions(artifacts);
        }
    }

    @Test void rejectsEscapingOrDuplicateSourcePathsAndChangedArtifacts() throws Exception {
        byte[] code="x\n".getBytes(StandardCharsets.UTF_8);UUID artifact=UUID.randomUUID();
        when(artifacts.download(artifact)).thenReturn(new StoredArtifactResource(null,new ByteArrayResource(code)));
        for(String path:List.of("../escaped.c",".")) {
            var file=new ReportSourceSnapshotService.File("key",path,SourceSelection.hash(code),2,artifact,true,null);
            assertPreparationFailure(manifest(List.of(file),List.of(),null),"REPORT_SOURCE_PATH_UNSAFE");
        }
        verifyNoInteractions(artifacts);
        var file=new ReportSourceSnapshotService.File("key","a.c",SourceSelection.hash(code),2,artifact,true,null);
        assertPreparationFailure(manifest(List.of(file,file),List.of(),null),"REPORT_SOURCE_PATH_UNSAFE");
        var changed=new ReportSourceSnapshotService.File("key","a.c","incorrect-hash",2,artifact,true,null);
        assertPreparationFailure(manifest(List.of(changed),List.of(),null),"SOURCE_CONTENT_CHANGED");
        verify(artifacts,times(2)).download(artifact);
    }

    @Test void sourceEvidenceRequiresMatchingHashAndAnExistingNonemptyLineRange() throws Exception {
        byte[] code="one\r\ntwo\rthree\n".getBytes(StandardCharsets.UTF_8);UUID artifact=UUID.randomUUID();
        String hash=SourceSelection.hash(code);
        when(artifacts.download(artifact)).thenReturn(new StoredArtifactResource(null,new ByteArrayResource(code)));
        var file=new ReportSourceSnapshotService.File("key","a.c",hash,4,artifact,true,null);
        var cases=List.of(
                location(1,"a.c",hash,1,4),location(2,"a.c",hash,2,null),
                location(3,null,hash,1,1),location(4,"a.c","other",1,1),
                location(5,"missing.c",null,1,1),location(6,"a.c",hash,null,null),
                location(7,"a.c",hash,0,1),location(8,"a.c",hash,2,1),location(9,"a.c",hash,1,5));
        var manifest=manifest(List.of(file),cases,null);
        try(var workspace=new ReportAiWorkspace(fixture.mapper,fixture.limits(10,20),context)) {
            workspace.prepare(manifest,ReportAiBatchPlan.create(manifest,fixture.mapper),artifacts);
            var allowed=workspace.allowed(cases);
            assertThat(allowed.get(cases.get(0).id())).containsExactlyInAnyOrder("analysis:"+cases.get(0).id(),"source:key:"+hash+":1-4");
            assertThat(allowed.get(cases.get(1).id())).containsExactlyInAnyOrder("analysis:"+cases.get(1).id(),"source:key:"+hash+":2-2");
            for(var item:cases.subList(2,cases.size()))assertThat(allowed.get(item.id())).containsExactly("analysis:"+item.id());
        }
    }

    @Test void duplicateAnalysisIdentityIsRejectedWhileSourcesWithoutRunIdsAreSkipped() throws Exception {
        var absent=new ReportInputSelectionPolicy.Source("KB_FINDING",null,"SUCCEEDED","v1",null,Map.of(),List.of(),List.of());
        var source=new ReportInputSelectionPolicy.Source("KB_FINDING",fixture.source,"SUCCEEDED","v1",null,Map.of(),List.of(),List.of());
        var selection=new ReportInputSelectionPolicy.Selection(fixture.project,fixture.source,"ctx",List.of(absent,source,source));
        assertPreparationFailure(manifest(List.of(),List.of(),selection),"REPORT_AI_REVIEW_INPUT_INVALID");
        verifyNoInteractions(artifacts);
    }

    @Test void paginatesIndexesWithoutTruncatingStoredEvidenceAndRejectsRemovedInputs() throws Exception {
        var budget=new ReportAiBudget(32,4096,4096,32,1L<<25,1L<<20,30);
        var files=new ArrayList<ReportSourceSnapshotService.File>();var items=new ArrayList<ReviewItemSnapshot>();
        for(int i=1;i<=20;i++) {
            files.add(new ReportSourceSnapshotService.File("file-"+i,"unavailable-"+i+"x".repeat(120)+".c","hash",1,null,false,"NOT_CAPTURED"));
            var node=fixture.mapper.valueToTree(fixture.item(i,"SCANNER",ReviewState.TO_FIX));
            ((com.fasterxml.jackson.databind.node.ObjectNode)node).put("title","😀".repeat(200)).putNull("titleEn");
            items.add(fixture.mapper.treeToValue(node,ReviewItemSnapshot.class));
        }
        var manifest=manifest(files,items,null);var plan=ReportAiBatchPlan.create(manifest,fixture.mapper,budget);
        try(var workspace=new ReportAiWorkspace(fixture.mapper,budget,context)) {
            workspace.prepare(manifest,plan,artifacts);workspace.batch(manifest,plan,0);
            var metadata=fixture.mapper.readTree(Files.readString(workspace.root().resolve("input/manifest.json")));
            assertThat(metadata.path("indexFiles").size()).isGreaterThan(1);
            assertThat(metadata.path("sourceIndexFiles").size()).isGreaterThan(1);
            int count=0;
            for(var path:metadata.path("indexFiles")) {
                var page=workspace.root().resolve(path.asText());assertThat(Files.size(page)).isLessThanOrEqualTo(4096);
                for(String line:Files.readAllLines(page)) {
                    var row=fixture.mapper.readTree(line);count++;
                    assertThat(row.path("title").asText()).isEqualTo("😀".repeat(160)+"…");
                    assertThat(row.path("titleEn").isNull()).isTrue();
                }
            }
            assertThat(count).isEqualTo(items.size());
            for(var path:metadata.path("sourceIndexFiles"))assertThat(Files.size(workspace.root().resolve(path.asText()))).isLessThanOrEqualTo(4096);
            var full=fixture.mapper.readTree(Files.readString(workspace.root().resolve("input/objects/item-"+items.getFirst().id()+".json")));
            assertThat(full.path("title").asText()).isEqualTo("😀".repeat(200));
            Files.delete(workspace.root().resolve("input/findings.jsonl"));
            assertThatThrownBy(workspace::verify).hasMessage("REPORT_AI_INPUT_MODIFIED");
        }
    }

    private ReviewItemSnapshot location(int id,String path,String hash,Integer start,Integer end) {
        var item=fixture.item(id,"SCANNER",ReviewState.TO_FIX);
        return new ReviewItemSnapshot(item.id(),item.origin(),item.sourceType(),item.sourceRunId(),item.sourceRefId(),item.identityHash(),item.evidenceHash(),
                item.originalSnapshot(),item.title(),item.titleEn(),"key",path,start,1,end,1,hash,null,null,item.decision(),null,Map.of(),item.createdBy());
    }
    private ReportReviewManifest manifest(List<ReportSourceSnapshotService.File> files,List<ReviewItemSnapshot> items,ReportInputSelectionPolicy.Selection selection) {
        return new ReportReviewManifest(fixture.project,fixture.source,"ctx",ReportMode.AI_ENHANCED,selection,
                new ReportSourceSnapshotService.Manifest(fixture.source,"hash",files,null),items,null,null);
    }
    private void assertPreparationFailure(ReportReviewManifest manifest,String code) throws Exception {
        Path root;
        try(var workspace=new ReportAiWorkspace(fixture.mapper,fixture.limits(4,20),context)) {
            root=workspace.root();
            assertThatThrownBy(()->workspace.prepare(manifest,ReportAiBatchPlan.create(manifest,fixture.mapper),artifacts))
                    .isInstanceOf(ReportAiFailure.class).hasMessage(code);
        }
        assertThat(root).doesNotExist();
    }
}

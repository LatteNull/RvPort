package cn.rvport.backend.source.validation;

import cn.rvport.backend.common.error.ApiException;
import cn.rvport.backend.environment.EnvironmentRepository;
import cn.rvport.backend.project.runtime.ProjectRuntimeEnvironmentRepository;
import cn.rvport.backend.project.runtime.ProjectRuntimeEnvironmentView;
import cn.rvport.backend.source.SourceRepository;
import cn.rvport.backend.source.baseline.SourceWorkspace;
import cn.rvport.backend.source.baseline.SourceWorkspaceRepository;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class ValidationSourceResolver {
    private static final Set<String> REPAIRS = Set.of("AI_REPAIR", "MANUAL_REPAIR", "AI_REVERT", "VERIFY_REPAIR");
    private final SourceWorkspaceRepository workspaces;
    private final SourceRepository sources;
    private final ValidationSourceRepository publications;
    private final ProjectRuntimeEnvironmentRepository runtimes;
    private final EnvironmentRepository environments;

    public ValidationSourceResolver(SourceWorkspaceRepository workspaces, SourceRepository sources,
            ValidationSourceRepository publications, ProjectRuntimeEnvironmentRepository runtimes,
            EnvironmentRepository environments) {
        this.workspaces=workspaces; this.sources=sources; this.publications=publications;
        this.runtimes=runtimes; this.environments=environments;
    }

    public ValidationSourceContext current(UUID project) {
        var workspace=workspaces.find(project).orElse(null);
        if(workspace==null) return blocked(null,false,"SOURCE_WORKSPACE_UNINITIALIZED",
                "源码工作区尚未初始化","Source workspace is not initialized");
        ValidationSourceSnapshot source;
        try { source=snapshot(project,workspace.headRevisionId(),ValidationSourceSnapshot.Mode.CURRENT); }
        catch(ApiException e) { return blocked(null,workspace.hasPendingBaseline(),e.code(),e.getMessage(),
                Objects.toString(e.details().get("messageEn"),"Validation source is unavailable")); }
        if(workspace.state()==SourceWorkspace.State.RECOVERY_REQUIRED)
            return blocked(source,workspace.hasPendingBaseline(),"SOURCE_VALIDATION_PUBLICATION_INCOMPLETE",
                    "修复发布尚未完成，请等待恢复","Repair publication is incomplete; recovery is required");
        if(workspace.state()==SourceWorkspace.State.EDITING)
            return blocked(source,workspace.hasPendingBaseline(),"SOURCE_WORKSPACE_EDITING",
                    "源码正在编辑，暂不能新建验证","Source editing is in progress; new validation is blocked");
        if(!Objects.equals(source.commit(),workspace.headCommit()))
            return blocked(null,workspace.hasPendingBaseline(),"SOURCE_VALIDATION_PUBLICATION_INCOMPLETE",
                    "源码提交关联不完整，请恢复工作区","Source commit association is incomplete; recover the workspace");
        return new ValidationSourceContext(source,workspace.hasPendingBaseline(),true,"VALIDATION_SOURCE_READY",
                "可验证当前已发布源码；分析基线仍需手动确认",
                "The published source can be validated; analysis baseline confirmation remains manual");
    }

    public ValidationSourceSnapshot select(UUID project, UUID expected, ValidationSourceSnapshot.Mode mode, String identity) {
        workspaces.lockProject(project);
        ValidationSourceSnapshot selected;
        if(mode==ValidationSourceSnapshot.Mode.HISTORY) {
            if(expected==null) throw ValidationSourceErrors.unavailable();
            requireHistoryExecutionAllowed(project);
            selected=snapshot(project,expected,mode);
        } else {
            var current=current(project); current.requireBuild(); selected=current.source();
            if(expected!=null && !expected.equals(selected.sourceRevisionId()))
                throw ValidationSourceErrors.error("SOURCE_VALIDATION_SOURCE_MISMATCH",
                        "请求源码与当前修复验证版本不一致","Requested source does not match the current validation source");
        }
        if(identity!=null && !identity.equals(selected.sourceIdentity())) throw ValidationSourceErrors.superseded();
        return selected;
    }

    /** 冻结后的输入不能重选 HEAD；历史模式也校验发布关系和环境身份。 */
    public void requireUnchanged(ValidationSourceSnapshot frozen) {
        if(frozen==null || frozen.mode()==null) throw ValidationSourceErrors.unavailable();
        if(frozen.mode()==ValidationSourceSnapshot.Mode.HISTORY) requireHistoryExecutionAllowed(frozen.projectId());
        var actual=frozen.mode()==ValidationSourceSnapshot.Mode.CURRENT
                ? requireCurrent(frozen.projectId()) : snapshot(frozen.projectId(),frozen.sourceRevisionId(),frozen.mode());
        if(!actual.equals(frozen)) throw ValidationSourceErrors.superseded();
    }

    private ValidationSourceSnapshot requireCurrent(UUID project) {
        var context=current(project);context.requireBuild();return context.source();
    }

    private void requireHistoryExecutionAllowed(UUID project) {
        var workspace=workspaces.find(project).orElseThrow(ValidationSourceErrors::unavailable);
        if(workspace.state()==SourceWorkspace.State.EDITING)
            throw ValidationSourceErrors.error("SOURCE_WORKSPACE_EDITING","源码正在编辑，暂不能新建验证",
                    "Source editing is in progress; new validation is blocked");
        if(workspace.state()==SourceWorkspace.State.RECOVERY_REQUIRED) throw ValidationSourceErrors.incomplete();
    }

    private ValidationSourceSnapshot snapshot(UUID project, UUID revision, ValidationSourceSnapshot.Mode mode) {
        var source=sources.findById(revision).filter(s->project.equals(s.projectId()))
                .orElseThrow(ValidationSourceErrors::unavailable);
        var commit=workspaces.revision(project,revision).orElseThrow(ValidationSourceErrors::incomplete);
        if(!Objects.equals(commit.commit(),source.gitCommit()) || source.workingCopyPath()==null)
            throw ValidationSourceErrors.incomplete();
        String origin="BASELINE";UUID operation=null,run=null;Long result=null;
        if(REPAIRS.contains(commit.origin())) {
            var p=publications.publication(project,revision).orElseThrow(ValidationSourceErrors::incomplete);
            if(!"COMPLETED".equals(p.state()) || !"PUBLISHED".equals(p.sessionStatus())
                    || !commit.origin().equals(p.sessionKind()) || !revision.equals(p.revision())
                    || !commit.commit().equals(p.commit()) || !commit.tree().equals(p.tree()))
                throw ValidationSourceErrors.incomplete();
            origin=commit.origin();operation=p.operationId();
            if("VERIFY_REPAIR".equals(origin)) {
                if(!publications.verifyRepairMatches(project,operation)) throw ValidationSourceErrors.incomplete();
            } else if(!"MANUAL_REPAIR".equals(origin)) {
                if(!p.runMatches() || p.runId()==null || p.resultVersion()==null || p.resultVersion()<1
                        || !commit.commit().equals(p.mappedCommit()) || !commit.tree().equals(p.mappedTree()))
                    throw ValidationSourceErrors.incomplete();
                run=p.runId(); result=p.resultVersion();
            }
        } else if(!workspaces.confirmedForValidation(project,revision)) {
            throw ValidationSourceErrors.error("SOURCE_VALIDATION_BASELINE_REQUIRED",
                    "此源码尚未确认且不是可验证的修复发布",
                    "This source is neither a confirmed baseline nor an eligible repair publication");
        }
        var runtime=runtimes.find(project).orElse(ProjectRuntimeEnvironmentView.empty(project));
        var env=new ArrayList<ValidationSourceSnapshot.Environment>();
        environment(project,runtime.sourceEnvironmentId(),"SOURCE",env);
        environment(project,runtime.targetEnvironmentId(),"TARGET",env);
        String identity=sha256(project+"/"+revision+"/"+commit.commit()+"/"+commit.tree()+"/"+origin+"/"+operation+"/"+run+"/"+result);
        return new ValidationSourceSnapshot(project,revision,commit.commit(),commit.tree(),origin,operation,run,result,
                identity,mode,runtime.version(),env);
    }

    private void environment(UUID project, UUID id, String role, ArrayList<ValidationSourceSnapshot.Environment> result) {
        if(id!=null) environments.findById(id).filter(e->project.equals(e.projectId()))
                .ifPresent(e->result.add(new ValidationSourceSnapshot.Environment(id,role,e.configVersion())));
    }

    private static ValidationSourceContext blocked(ValidationSourceSnapshot source,boolean pending,String code,String zh,String en) {
        return new ValidationSourceContext(source,pending,false,code,zh,en);
    }
    private static String sha256(String value) {
        try { return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8))); }
        catch(NoSuchAlgorithmException e) { throw new IllegalStateException(e); }
    }
}

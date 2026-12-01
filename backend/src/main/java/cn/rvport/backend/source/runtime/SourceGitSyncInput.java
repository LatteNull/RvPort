package cn.rvport.backend.source.runtime;

import java.util.UUID;

public record SourceGitSyncInput(
        UUID projectId,
        UUID sourceImportId,
        String gitUrl,
        String gitBranch,
        String gitCommit,
        UUID credentialId,
        String versionLabel,
        String versionNote,
        boolean activate,
        String expectedHeadCommit,
        Long expectedWorkspaceVersion
) {
    public SourceGitSyncInput(UUID projectId,UUID sourceImportId,String gitUrl,String gitBranch,String gitCommit,UUID credentialId,
            String versionLabel,String versionNote,boolean activate) {
        this(projectId,sourceImportId,gitUrl,gitBranch,gitCommit,credentialId,versionLabel,versionNote,activate,null,null);
    }
}

package cn.rvport.backend.ai.migration;

import cn.rvport.backend.artifact.*;
import cn.rvport.backend.source.baseline.ManagedSourceGit;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.*;
import org.apache.commons.compress.archivers.tar.*;
import org.springframework.stereotype.Service;

/** 从固定运行提交派生制品，不读未提交现场；同一版本永不覆盖旧对象。 */
@Service
public class MigrationRunArtifacts {
    private final MigrationRepoService repo;
    private final ManagedSourceGit git;
    private final StoredArtifactService artifacts;
    public MigrationRunArtifacts(MigrationRepoService repo,ManagedSourceGit git,StoredArtifactService artifacts) {
        this.repo=repo;this.git=git;this.artifacts=artifacts;
    }
    public List<Map<String,Object>> rebuild(AiMigrationRunView run,Path workspace,String base,String commit,long version) throws IOException {
        if(version<1)throw new IllegalArgumentException("MIGRATION_ARTIFACT_VERSION_INVALID");
        String tree=git.runSourceTree(workspace.resolve(".git"),commit);
        byte[] diff=repo.gitRead(workspace,"diff","--binary","--no-ext-diff","--no-textconv",base,commit,"--","source").getBytes(StandardCharsets.UTF_8);
        byte[] series=repo.gitRead(workspace,"format-patch","--stdout","--binary","--zero-commit",base+".."+commit,"--","source").getBytes(StandardCharsets.UTF_8);
        byte[] source=snapshot(workspace.resolve(".git"),tree);
        var result=new ArrayList<Map<String,Object>>();
        result.add(store(run,version,commit,"MIGRATION_DIFF","text/x-diff","patch",diff));
        result.add(store(run,version,commit,"MIGRATION_SOURCE","application/gzip","tar.gz",source));
        result.add(store(run,version,commit,"MIGRATION_PATCH_SERIES","text/x-diff","patch",series));
        return List.copyOf(result);
    }
    private Map<String,Object> store(AiMigrationRunView run,long version,String commit,String type,String contentType,String ext,byte[] content) {
        var value=artifacts.storeImmutable(new StoredArtifactCreateCommand(run.projectId(),run.taskId(),StoredArtifactOwnerType.AI_MIGRATION,
                run.id(),type+"_V"+version,contentType,content,Map.of("artifactVersion",version,"runCommit",commit),ext),null);
        return Map.of("id",value.id().toString(),"type",type,"version",version,"sha256",value.sha256(),"sizeBytes",value.sizeBytes());
    }
    private byte[] snapshot(Path repository,String tree) throws IOException {
        var bytes=new ByteArrayOutputStream();
        try(var gzip=new java.util.zip.GZIPOutputStream(new FilterOutputStream(bytes) {
            @Override public void write(int value)throws IOException {check(1);out.write(value);}
            @Override public void write(byte[] value,int start,int size)throws IOException {check(size);out.write(value,start,size);}
            private void check(int size)throws IOException {if((long)bytes.size()+size>512L*1024*1024)throw new IOException("MIGRATION_ARTIFACT_TOO_LARGE");}
        });var archive=new TarArchiveOutputStream(gzip)) {
            archive.setLongFileMode(TarArchiveOutputStream.LONGFILE_POSIX);
            for(var entry:git.entries(repository,tree)) {
                byte[] content=git.blob(repository,entry.blob());
                var tar=new TarArchiveEntry(entry.path());tar.setSize(content.length);tar.setModTime(0L);
                tar.setMode(entry.mode().equals("100755")?0755:0644);
                archive.putArchiveEntry(tar);archive.write(content);archive.closeArchiveEntry();
            }
        }
        return bytes.toByteArray();
    }
}

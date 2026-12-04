package cn.rvport.backend.report.review;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** 只消费标量分组，每条路径只累加祖先一次，文件归属仍按 fileKey。 */
final class ReportFileCounts {
    private final Map<String,long[]> files=new HashMap<>(),directories=new HashMap<>();
    ReportFileCounts(List<Map<String,Object>> groups) {
        for(var group:groups) {
            String file=Objects.toString(group.get("fileKey"),"");
            long count=((Number)group.get("count")).longValue();
            int state=switch(Objects.toString(group.get("reviewState"),"")) {
                case "PENDING_REVIEW"->1;case "TO_FIX"->2;case "EXCLUDED"->3;default->0;
            };
            add(files,file,state,count);
            String path=Objects.toString(group.get("relativePath"),"");
            for(int slash=path.indexOf('/');slash>=0;slash=path.indexOf('/',slash+1))
                add(directories,path.substring(0,slash),state,count);
        }
    }
    private void add(Map<String,long[]> target,String key,int state,long count) {
        long[] values=target.computeIfAbsent(key,ignored->new long[4]);values[0]+=count;
        if(state!=0) values[state]+=count;
    }
    Map<String,Object> forNode(boolean directory,String path,String file) {
        long[] values=(directory?directories:files).getOrDefault(directory?path:file,new long[4]);
        return Map.of("findingCount",values[0],"pendingReviewCount",values[1],"toFixCount",values[2],"excludedCount",values[3]);
    }
}

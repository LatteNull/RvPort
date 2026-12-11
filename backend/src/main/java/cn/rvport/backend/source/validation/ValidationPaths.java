package cn.rvport.backend.source.validation;

import cn.rvport.backend.common.error.ApiException;
import java.util.ArrayDeque;
import java.util.Map;
import org.springframework.http.HttpStatus;

/** 按远端 POSIX 路径解释，不能使用宿主 OS 的 Path 语义。 */
public final class ValidationPaths {
    private ValidationPaths() { }
    public static String relative(String root,String requested) {
        if(root==null || !root.startsWith("/") || root.equals("/")) throw invalid();
        String base=normalize(root);
        String value=requested==null || requested.isBlank()?".":requested.trim();
        String target=normalize(value.startsWith("/")?value:base+"/"+value);
        if(target.equals(base)) return ".";
        if(!target.startsWith(base+"/")) throw invalid();
        return target.substring(base.length()+1);
    }
    private static String normalize(String value) {
        if(value.contains("\\") || value.contains(":") || value.chars().anyMatch(Character::isISOControl)) throw invalid();
        var parts=new ArrayDeque<String>();
        for(String part:value.split("/")) {
            if(part.isEmpty() || part.equals(".")) continue;
            if(part.equals("..")) { if(parts.isEmpty()) throw invalid();parts.removeLast(); }
            else parts.addLast(part);
        }
        return "/"+String.join("/",parts);
    }
    public static String guard(String root,String path) {
        String failure=" || { echo TEST_WORKING_DIRECTORY_INVALID >&2; exit 126; }\n";
        return "RVPORT_BUILD_ROOT=$(realpath -e -- "+quote(root)+")"+failure
                +"test \"$RVPORT_BUILD_ROOT\" = "+quote(root)+failure
                +"RVPORT_TEST_PATH=$(realpath -e -- "+quote(path)+")"+failure
                +"case \"$RVPORT_TEST_PATH\" in \"$RVPORT_BUILD_ROOT\"|\"$RVPORT_BUILD_ROOT\"/*) ;; *) echo TEST_WORKING_DIRECTORY_INVALID >&2; exit 126;; esac\n";
    }
    public static String quote(String value) { return "'"+value.replace("'","'\"'\"'")+"'"; }
    private static ApiException invalid() {
        return new ApiException(HttpStatus.BAD_REQUEST,"TEST_WORKING_DIRECTORY_INVALID","测试目录必须位于关联构建目录内",
                Map.of("messageEn","Test directory must remain within the associated build directory"));
    }
}

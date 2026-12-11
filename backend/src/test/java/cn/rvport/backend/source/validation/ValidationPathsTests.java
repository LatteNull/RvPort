package cn.rvport.backend.source.validation;

import static org.assertj.core.api.Assertions.*;
import org.junit.jupiter.api.Test;

class ValidationPathsTests {
    @Test void defaultsAndRelativeDirectoriesStayInBuildRoot() {
        for(String value:new String[]{null,""," ",".","/build/run"}) assertThat(ValidationPaths.relative("/build/run",value)).isEqualTo(".");
        assertThat(ValidationPaths.relative("/build/run","build/./tests")).isEqualTo("build/tests");
        assertThat(ValidationPaths.relative("/build/run","/build/run/build/../test")).isEqualTo("test");
    }
    @Test void escapeAndDifferentBuildAreRejected() {
        for(String value:new String[]{"../other","/build/run-other","/etc","a\nb","a\\b","C:/work","../../../a"})
            assertThatThrownBy(()->ValidationPaths.relative("/build/run",value)).isInstanceOf(cn.rvport.backend.common.error.ApiException.class);
        for(String root:new String[]{null,"/","relative"}) assertThatThrownBy(()->ValidationPaths.relative(root,".")).isInstanceOf(cn.rvport.backend.common.error.ApiException.class);
    }
    @Test void shellPathsAreQuotedAndRealpathGuardChecksBothRootAndDescendant() {
        var guard=ValidationPaths.guard("/build/run","/build/run/a'file");
        assertThat(guard).contains("realpath -e --", "case \"$RVPORT_TEST_PATH\"", "TEST_WORKING_DIRECTORY_INVALID", "a'\"'\"'file");
    }
}

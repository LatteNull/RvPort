package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.security.RvPortUserPrincipal;
import cn.rvport.backend.user.UserStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class SourceBaselineControllerTests {
    final UUID actor=UUID.randomUUID(),project=UUID.randomUUID(),chain=UUID.randomUUID();
    final RvPortUserPrincipal user=new RvPortUserPrincipal(actor,"u","User",null,false,false,UserStatus.ACTIVE);
    @Test void confirmationMapsOnlyClientOptionsAndUsesAuthenticatedActor() {
        var service=mock(SourceBaselineConfirmationService.class);var controller=new SourceBaselineController(service);
        var request=new MockHttpServletRequest();
        for(var mode:SourceBaselineConfirmationService.Mode.values()) {
            var options=mode==SourceBaselineConfirmationService.Mode.NONE?null:new SourceBaselineController.ScanOptions("v1","c","x86",null,List.of("build"));
            controller.confirm(user,project,"key",new SourceBaselineController.ConfirmRequest("a".repeat(40),"b".repeat(40),5,mode,options),request);
            verify(service).confirm(eq(project),eq(actor),eq(false),eq("key"),argThat(value->value.afterConfirm()==mode && value.expectedWorkspaceVersion()==5
                    && (options==null?value.scanOptions()==null:value.scanOptions().excludePaths().equals(List.of("build")))));
        }
    }
    @Test void chainQueryAndResumeCannotChooseAnotherActor() throws Exception {
        var service=mock(SourceAnalysisChainService.class);var controller=new SourceAnalysisChainController(service);var request=new MockHttpServletRequest();
        when(service.get(project,chain,actor,false)).thenReturn(Map.of("status","FAILED"));
        assertThat(controller.get(user,project,chain,request).data()).containsEntry("status","FAILED");
        controller.resume(user,project,chain,"resume",new SourceAnalysisChainController.ResumeRequest(9),request);
        verify(service).resume(project,chain,actor,false,9,"resume");
        var mapper=new ObjectMapper().disable(com.fasterxml.jackson.databind.DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);
        for(Class<?> type:List.of(SourceAnalysisChainController.ResumeRequest.class,SourceBaselineController.ConfirmRequest.class,SourceBaselineController.ScanOptions.class))
            assertThatThrownBy(()->mapper.readValue("{\"actorId\":\"forged\"}",type)).hasMessageContaining("SOURCE_REQUEST_INVALID");
    }
}

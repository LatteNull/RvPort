package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.security.RvPortUserPrincipal;
import cn.rvport.backend.user.UserStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class SourceWorkspaceControllerTests {
    @Test void delegatesServerAuthenticatedActorAndKeepsResponseEnvelope() throws Exception {
        var queries=mock(SourceWorkspaceQueryService.class);var initialize=mock(SourceInitializationService.class);
        var controller=new SourceWorkspaceController(queries,initialize);var request=new MockHttpServletRequest();
        UUID actor=UUID.randomUUID(),project=UUID.randomUUID(),revision=UUID.randomUUID();
        var principal=new RvPortUserPrincipal(actor,"u","User",null,false,false,UserStatus.ACTIVE);
        when(queries.summary(project,actor,false)).thenReturn(Map.of("state","READY"));
        assertThat(controller.summary(principal,project,request).data()).containsEntry("state","READY");
        controller.commits(principal,project,"cursor",20,request);
        verify(queries).commits(project,actor,false,"cursor",20);
        when(initialize.initialize(project,revision,"key",actor,false)).thenReturn(Map.of("baselineCommit","a".repeat(40)));
        assertThat(controller.initialize(principal,project,new SourceWorkspaceController.InitializeRequest(revision),"key",request).data()).containsKey("baselineCommit");
        verify(initialize).initialize(project,revision,"key",actor,false);
    }
    @Test void rejectsActorAndOtherUnknownFieldsAtBindingBoundaryAndReturnsBilingualErrors() throws Exception {
        var mapper=new ObjectMapper();
        assertThatThrownBy(()->mapper.readValue("{\"expectedSourceRevisionId\":\""+UUID.randomUUID()+"\",\"actorId\":\"forged\"}",SourceWorkspaceController.InitializeRequest.class))
                .hasMessageContaining("SOURCE_REQUEST_INVALID");
        var handler=new SourceRequestExceptionHandler();var request=new MockHttpServletRequest();
        assertThat(handler.invalid(request).getStatusCode().value()).isEqualTo(400);
        assertThat(handler.invalid(request).getBody().code()).isEqualTo("SOURCE_REQUEST_INVALID");
        assertThat(handler.invalid(request).getBody().details()).containsKey("messageEn");
        assertThat(handler.unavailable(request).getStatusCode().value()).isEqualTo(409);
        assertThat(handler.unavailable(request).getBody().code()).isEqualTo("SOURCE_CONTEXT_UNAVAILABLE");
    }
}

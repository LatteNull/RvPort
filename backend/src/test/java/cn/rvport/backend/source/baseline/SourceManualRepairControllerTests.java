package cn.rvport.backend.source.baseline;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.security.RvPortUserPrincipal;
import cn.rvport.backend.user.UserStatus;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class SourceManualRepairControllerTests {
    @Test void propagatesAuthenticatedActorAndMapsPublishedAndUnchangedStatuses() throws Exception {
        var service=mock(SourceManualRepairService.class);var controller=new SourceManualRepairController(service);
        UUID actor=UUID.randomUUID(),project=UUID.randomUUID(),session=UUID.randomUUID();String head="a".repeat(40);
        var principal=new RvPortUserPrincipal(actor,"u","User",null,false,false,UserStatus.ACTIVE);var request=new MockHttpServletRequest();
        var begin=new SourceManualRepairController.BeginRequest(head,1,null);
        when(service.begin(project,actor,false,"key",new SourceManualRepairService.Begin(head,1,null))).thenReturn(Map.of("sessionId",session));
        assertThat(controller.begin(principal,project,"key",begin,request).getStatusCode().value()).isEqualTo(201);
        var body=new SourceManualRepairController.SaveRequest(head,2,"修复",null,
                List.of(new SourceManualRepairController.EditRequest(SourceManualEdits.Action.UPSERT,"a.c","new",null,true)));
        var converted=new SourceManualRepairService.Save(head,2,"修复",null,List.of(new SourceManualEdits.Edit(SourceManualEdits.Action.UPSERT,"a.c","new",null,true)));
        when(service.save(project,actor,false,session,"save",converted)).thenReturn(Map.of("status","PUBLISHED"),Map.of("status","NO_CHANGES"));
        assertThat(controller.save(principal,project,session,"save",body,request).getStatusCode().value()).isEqualTo(201);
        assertThat(controller.save(principal,project,session,"save",body,request).getStatusCode().value()).isEqualTo(200);
        when(service.abort(project,actor,false,session,"abort")).thenReturn(Map.of("status","ABORTED"));
        assertThat(controller.abort(principal,project,session,"abort",request).data()).containsEntry("status","ABORTED");
    }
    @Test void unknownFieldsAndActorForgeryAreRejectedAtEveryRequestLevel() {
        var mapper=new ObjectMapper();
        for(Class<?> type:List.of(SourceManualRepairController.BeginRequest.class,SourceManualRepairController.SaveRequest.class,SourceManualRepairController.EditRequest.class))
            assertThatThrownBy(()->mapper.readValue("{\"actorId\":\"forged\"}",type)).hasMessageContaining("SOURCE_REQUEST_INVALID");
    }
}

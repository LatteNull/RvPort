package cn.rvport.backend.report.review;

import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import cn.rvport.backend.security.RvPortUserPrincipal;
import cn.rvport.backend.user.UserStatus;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ReportEditingReadContractTests {
    @Test void reportFactsAndConfirmationAreReadInTheSameSnapshot() {
        for(var method:ReportReviewGenerationController.class.getDeclaredMethods()) {
            if(!Set.of("readiness","latest").contains(method.getName()))continue;
            var transaction=method.getAnnotation(org.springframework.transaction.annotation.Transactional.class);
            assertThat(transaction).isNotNull();assertThat(transaction.readOnly()).isTrue();
            assertThat(transaction.isolation()).isEqualTo(org.springframework.transaction.annotation.Isolation.REPEATABLE_READ);
        }
    }
    @Test void readinessAndLatestKeepConfirmationDuringEditingButRevokeItForPublishedCandidates() {
        UUID project=UUID.randomUUID(),actor=UUID.randomUUID(),report=UUID.randomUUID();
        var service=mock(ReportReviewGenerationService.class);var lists=mock(CurrentFixListResolver.class);
        var controller=new ReportReviewGenerationController(service,lists);
        var user=new RvPortUserPrincipal(actor,"reader","Reader",null,false,false,UserStatus.ACTIVE);
        var request=new MockHttpServletRequest();
        var confirmed=new CurrentFixListResolver.Current(true,report,UUID.randomUUID(),4L,8,"CONFIRMED_WITH_ITEMS");
        when(lists.current(project)).thenReturn(confirmed);
        var scenarios=List.of(Map.of("state","READY"),Map.of("state","EDITING","headCommit","a","baselineCommit","a"),
                Map.of("state","EDITING","headCommit","b","baselineCommit","a"),Map.of("state","BASELINE_PENDING"),
                Map.of("state","RECOVERY_REQUIRED"),Map.of("state","UNINITIALIZED"));
        for(int index=0;index<scenarios.size();index++) {
            var value=Map.<String,Object>of("sourceWorkspace",scenarios.get(index));
            when(service.readiness(project,null,actor,false)).thenReturn(value);
            when(service.latest(project,null,actor,false)).thenReturn(value);
            var ready=controller.readiness(user,project,null,request).getBody().data();
            var latest=controller.latest(user,project,null,request).getBody().data();
            var list=(CurrentFixListResolver.Current)ready.get("currentFixList");
            assertThat(latest.get("currentFixList")).isEqualTo(list);
            if(index<2)assertThat(list).isSameAs(confirmed);
            else {
                assertThat(list.available()).isFalse();assertThat(list.confirmationId()).isNull();
                assertThat(list.itemCount()).isZero();assertThat(list.reportId()).isEqualTo(report);
                assertThat(list.draftVersion()).isEqualTo(4L);assertThat(list.reasonCode()).isEqualTo("REPORT_CONTEXT_CHANGED");
            }
        }
        assertThat(CurrentFixListResolver.forWorkspace(null,null)).isNull();
        assertThat(CurrentFixListResolver.forWorkspace(confirmed,null).available()).isFalse();
        var stale=new CurrentFixListResolver.Current(false,report,null,4L,0,"NEEDS_CONFIRMATION");
        assertThat(CurrentFixListResolver.forWorkspace(stale,scenarios.get(1))).isSameAs(stale);
    }
}

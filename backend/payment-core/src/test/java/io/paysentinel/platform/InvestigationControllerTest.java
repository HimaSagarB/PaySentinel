package io.paysentinel.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.paysentinel.identity.MerchantPrincipal;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import java.util.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

class InvestigationControllerTest {
    final JdbcTemplate db=mock(JdbcTemplate.class);
    final LlmAssistant llm=mock(LlmAssistant.class);
    final Audit audit=mock(Audit.class);
    final InvestigationController controller=new InvestigationController(db,llm,new ObjectMapper(),audit);
    @Test void rejectsMerchantAndApiKeyBeforeReadingEvidence() {
        for(var p:List.of(new MerchantPrincipal(UUID.randomUUID(),UUID.randomUUID(),Set.of("MERCHANT"),false),
                new MerchantPrincipal(UUID.randomUUID(),UUID.randomUUID(),Set.of("FINANCE"),true)))
            assertThatThrownBy(()->controller.investigate(p,UUID.randomUUID(),new InvestigationController.Request("test"))).isInstanceOf(ApiException.class);
        verifyNoInteractions(db,llm,audit);
    }
    @Test void missingOrForeignCaseNeverReachesProvider() {
        var p=new MerchantPrincipal(UUID.randomUUID(),UUID.randomUUID(),Set.of("FINANCE"),false);
        var id=UUID.randomUUID();
        when(db.queryForList(anyString(),eq(id),eq(p.merchantId()))).thenReturn(List.of());
        assertThatThrownBy(()->controller.investigate(p,id,new InvestigationController.Request("test"))).isInstanceOf(ApiException.class);
        verify(db).queryForList(contains("id=? AND merchant_id=?"),eq(id),eq(p.merchantId()));
        verifyNoInteractions(llm,audit);
    }
}

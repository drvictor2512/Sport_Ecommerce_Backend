package backend.controller;

import backend.configure.*;
import backend.exception.*;
import backend.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties = {"app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "app.jwt.expiration-ms=60000",
        "app.jwt.refresh-expiration-ms=3600000", "debug=false", "logging.level.root=WARN"})
@ContextConfiguration(classes = {AdminDashboardController.class, SecurityConfig.class, SecurityErrorHandler.class,
        JwtAuthenticationFilter.class, JwtService.class, GlobalExceptionHandler.class})
class AdminDashboardControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean DashboardService dashboard;
    @MockitoBean TokenSessionService sessions;
    @Test void dashboardIsAdminOnly() throws Exception {
        mvc.perform(get("/api/admin/dashboard")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/dashboard").with(user("customer").roles("USER"))).andExpect(status().isForbidden());
        verifyNoInteractions(dashboard);
    }
    @Test void validRangeBindsOnlyDatesNotClientRevenueOrOwnerFilter() throws Exception {
        mvc.perform(get("/api/admin/dashboard?from=2026-10-01&to=2026-10-06&userId=victim&status=PENDING&collectedTotal=999")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        verify(dashboard).get(argThat(request -> request.getFrom().equals(java.time.LocalDate.of(2026, 10, 1))
                && request.getTo().equals(java.time.LocalDate.of(2026, 10, 6))));
    }
    @ParameterizedTest @ValueSource(strings = {"from=2026-10-01", "to=2026-10-06", "from=2026-10-01&to=2026-10-01", "from=2026-10-02&to=2026-10-01",
            "from=2026-01-01&to=2027-01-03", "from=not-a-date&to=2026-10-06", "from=2026-02-30&to=2026-03-01", "from=2026-10-01T00:00:00Z&to=2026-10-06"})
    void malformedRangeIs400BeforeService(String query) throws Exception {
        mvc.perform(get("/api/admin/dashboard?" + query).with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest()); verifyNoInteractions(dashboard);
    }
    @Test void defaultRangeCanBeRequestedWithoutDates() throws Exception {
        mvc.perform(get("/api/admin/dashboard").with(user("admin").roles("ADMIN"))).andExpect(status().isOk()); verify(dashboard).get(any());
    }
    @Test void allTimeBindsAndRejectsConflictingDates() throws Exception {
        mvc.perform(get("/api/admin/dashboard?allTime=true").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        verify(dashboard).get(argThat(request -> request.isAllTime() && request.getFrom() == null && request.getTo() == null));
        clearInvocations(dashboard);
        mvc.perform(get("/api/admin/dashboard?allTime=true&from=2026-01-01&to=2026-02-01")
                .with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest());
        verifyNoInteractions(dashboard);
    }
    @Test void dataConflictAndDbFailureAreSafeResponses() throws Exception {
        when(dashboard.get(any())).thenThrow(new ResourceConflictException("Dữ liệu cần đối soát"));
        mvc.perform(get("/api/admin/dashboard").with(user("admin").roles("ADMIN"))).andExpect(status().isConflict());
        doThrow(new org.springframework.dao.DataAccessResourceFailureException("Internal DB credentials")).when(dashboard).get(any());
        mvc.perform(get("/api/admin/dashboard").with(user("admin").roles("ADMIN"))).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Internal DB credentials"))));
    }
}

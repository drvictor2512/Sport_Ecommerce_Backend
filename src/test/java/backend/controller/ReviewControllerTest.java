package backend.controller;

import backend.configure.*;
import backend.dto.review.*;
import backend.exception.*;
import backend.model.ReviewStatus;
import backend.service.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;

import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@WebMvcTest(properties = {"app.jwt.secret=test-signing-key-with-at-least-32-bytes-for-hs256", "app.jwt.expiration-ms=60000",
        "app.jwt.refresh-expiration-ms=3600000", "debug=false", "logging.level.root=WARN"})
@ContextConfiguration(classes = {ReviewController.class, AdminReviewController.class, SecurityConfig.class, SecurityErrorHandler.class,
        JwtAuthenticationFilter.class, JwtService.class, GlobalExceptionHandler.class})
class ReviewControllerTest {
    @Autowired MockMvc mvc;
    @MockitoBean ReviewService reviews;
    @MockitoBean TokenSessionService sessions;

    @Test void publicReadsAllowAnonymousAndAdminButDoNotAcceptVisibilityOverride() throws Exception {
        mvc.perform(get("/api/products/p/reviews?status=HIDDEN&includeDeleted=true&userId=victim")).andExpect(status().isOk());
        mvc.perform(get("/api/products/p/reviews/summary").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        verify(reviews).publicList(eq("p"), any(ReviewSearchRequest.class)); verify(reviews).summary("p");
    }

    @Test void privateWritesAndReadsRequireJwt() throws Exception {
        mvc.perform(get("/api/reviews/me")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/reviews/r")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/orders/o/products/p/review").contentType(MediaType.APPLICATION_JSON).content("{\"rating\":5}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(put("/api/reviews/r").contentType(MediaType.APPLICATION_JSON).content("{\"rating\":5,\"version\":0}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/reviews/r?version=0")).andExpect(status().isUnauthorized());
        verifyNoInteractions(reviews);
    }

    @Test void adminModerationCannotBeCalledByUserOrAnonymous() throws Exception {
        mvc.perform(get("/api/admin/reviews")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/admin/reviews/r/hide").contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Spam\",\"version\":0}"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/reviews").with(user("u").roles("USER"))).andExpect(status().isForbidden());
        mvc.perform(post("/api/admin/reviews/r/hide").with(user("u").roles("USER")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"reason\":\"Spam\",\"version\":0}")).andExpect(status().isForbidden());
        verifyNoInteractions(reviews);
    }

    @Test void writesUsePrincipalNotForgedOwnershipStatusOrAudit() throws Exception {
        when(reviews.create(eq("owner"), eq("o"), eq("p"), any())).thenReturn(dto());
        mvc.perform(post("/api/orders/o/products/p/review").with(user("owner").roles("USER")).contentType(MediaType.APPLICATION_JSON)
                        .content("{\"rating\":5,\"userId\":\"victim\",\"orderId\":\"fake\",\"productId\":\"fake\",\"status\":\"HIDDEN\",\"version\":100}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.statusCode").value(201)).andExpect(jsonPath("$.data.userId").value("owner"));
        verify(reviews).create("owner", "o", "p", new CreateReviewRequest(5, null));
        mvc.perform(put("/api/reviews/r").with(user("owner")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":4,\"version\":0,\"status\":\"VISIBLE\",\"lastHiddenBy\":\"forged\"}")).andExpect(status().isOk());
        verify(reviews).update("owner", "r", new UpdateReviewRequest(4, null, 0L));
        mvc.perform(delete("/api/reviews/r?version=0&userId=victim").with(user("owner"))).andExpect(status().isOk());
        verify(reviews).delete("owner", "r", 0L);
        mvc.perform(post("/api/admin/reviews/r/hide").with(user("real-admin").roles("ADMIN")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"version\":0,\"reason\":\"Spam\",\"actor\":\"forged\",\"rating\":1}")).andExpect(status().isOk());
        verify(reviews).hide("real-admin", "r", new HideReviewRequest(0L, "Spam"));
    }

    @ParameterizedTest @ValueSource(strings = {"{}", "{\"rating\":0}", "{\"rating\":6}", "{\"rating\":null}", "{\"rating\":\"bad\"}"})
    void malformedCreateIs400(String body) throws Exception {
        mvc.perform(post("/api/orders/o/products/p/review").with(user("owner")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()); verifyNoInteractions(reviews);
    }

    @ParameterizedTest @ValueSource(strings = {"{}", "{\"rating\":5}", "{\"rating\":5,\"version\":-1}", "{\"rating\":6,\"version\":0}"})
    void malformedEditIs400(String body) throws Exception {
        mvc.perform(put("/api/reviews/r").with(user("owner")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()); verifyNoInteractions(reviews);
    }

    @ParameterizedTest @ValueSource(strings = {"{}", "{\"version\":0}", "{\"version\":0,\"reason\":\" \"}", "{\"version\":-1,\"reason\":\"Spam\"}"})
    void malformedModerationIs400(String body) throws Exception {
        mvc.perform(post("/api/admin/reviews/r/hide").with(user("admin").roles("ADMIN")).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isBadRequest()); verifyNoInteractions(reviews);
    }

    @ParameterizedTest @ValueSource(strings = {"page=-1", "page=10001", "size=0", "size=101", "rating=0", "rating=6", "rating=bad"})
    void pagingAndRatingValidationAppliesToPublicAndPrivateLists(String query) throws Exception {
        mvc.perform(get("/api/products/p/reviews?" + query)).andExpect(status().isBadRequest());
        mvc.perform(get("/api/reviews/me?" + query).with(user("owner"))).andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/reviews?" + query).with(user("admin").roles("ADMIN"))).andExpect(status().isBadRequest());
        verifyNoInteractions(reviews);
    }

    @Test void privateListNeverEscalatesOwnershipEvenForAdmin() throws Exception {
        mvc.perform(get("/api/reviews/me?userId=victim").with(user("admin").roles("ADMIN"))).andExpect(status().isOk());
        verify(reviews).mine(eq("admin"), any());
        when(reviews.getMine("other", "r")).thenThrow(new ResourceNotFoundException("Missing"));
        mvc.perform(get("/api/reviews/r").with(user("other"))).andExpect(status().isNotFound());
    }

    @Test void missingVersionAndServiceFailuresHaveCorrectHttpStatus() throws Exception {
        mvc.perform(delete("/api/reviews/r").with(user("owner"))).andExpect(status().isBadRequest());
        when(reviews.update(eq("owner"), eq("r"), any())).thenThrow(new ResourceConflictException("Stale"));
        mvc.perform(put("/api/reviews/r").with(user("owner")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":4,\"version\":0}")).andExpect(status().isConflict());
        when(reviews.create(eq("owner"), eq("o"), eq("p"), any()))
                .thenThrow(new org.springframework.dao.DataAccessResourceFailureException("Internal address"));
        mvc.perform(post("/api/orders/o/products/p/review").with(user("owner")).contentType(MediaType.APPLICATION_JSON)
                .content("{\"rating\":5}")).andExpect(status().isServiceUnavailable())
                .andExpect(content().string(org.hamcrest.Matchers.not(org.hamcrest.Matchers.containsString("Internal address"))));
    }

    private ReviewDTO dto() {
        return new ReviewDTO("r", "o", "p", "owner", 5, null, ReviewStatus.VISIBLE, 0L, Instant.EPOCH, Instant.EPOCH,
                null, null, null, null, null, null, null, null);
    }
}

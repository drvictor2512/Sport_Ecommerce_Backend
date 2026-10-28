package backend.configure;

import backend.controller.ProductChatController;
import backend.controller.AccountAccessController;
import backend.dto.common.PageResponse;
import backend.dto.user.AdminAccountDTO;
import backend.service.AdminAccountQueryService;
import backend.service.AccountAccessService;
import backend.dto.chat.ProductChatResponse;
import backend.service.JwtService;
import backend.service.ProductChatConversationService;
import backend.service.ChatHistoryService;
import backend.service.TokenSessionService;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ProductChatSecurityTest {
    private AnnotationConfigWebApplicationContext context;
    private MockMvc mvc;
    private ProductChatConversationService chat;

    @BeforeEach
    void setUp() {
        context = new AnnotationConfigWebApplicationContext();
        context.setEnvironment(new org.springframework.mock.env.MockEnvironment()
                .withProperty("app.jwt.secret", "test-secret-with-at-least-32-bytes")
                .withProperty("app.jwt.expiration-ms", "60000")
                .withProperty("app.jwt.refresh-expiration-ms", "3600000"));
        context.setServletContext(new MockServletContext());
        context.register(TestConfig.class);
        context.refresh();
        chat = context.getBean(ProductChatConversationService.class);
        when(chat.chat(any(), nullable(String.class))).thenReturn(new ProductChatResponse("Hello", List.of()));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void tearDown() { context.close(); }

    @Test
    void guestCanChatWithoutJwt() throws Exception {
        mvc.perform(post("/api/chatbot/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello\",\"history\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reply").value("Hello"));
        verify(chat).chat(any(), isNull());
    }

    @Test
    void authenticatedUserCanStillChat() throws Exception {
        mvc.perform(post("/api/chatbot/messages").with(user("buyer").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hello\"}"))
                .andExpect(status().isOk());
        verify(chat).chat(any(), eq("buyer"));
    }

    @Test
    void cartStillRequiresLogin() throws Exception {
        mvc.perform(get("/api/cart")).andExpect(status().isUnauthorized());
        verifyNoInteractions(chat);
    }

    @Test
    void publicAccessOnlyAppliesToMessagePost() throws Exception {
        mvc.perform(get("/api/chatbot/messages")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/chatbot/history")).andExpect(status().isUnauthorized());
        verifyNoInteractions(chat);
    }

    @Test
    void accountCanOnlyReadItsOwnHistoryEvenWithAnotherUserIdInQuery() throws Exception {
        var history = context.getBean(ChatHistoryService.class);
        when(history.list(eq("buyer"), any())).thenReturn(new PageResponse<>(List.of(), 0, 20, 0, 0, true, true));
        mvc.perform(get("/api/chatbot/history").with(user("buyer").roles("USER")).param("userId", "someone-else"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").isArray());
        verify(history).list(eq("buyer"), any());
    }

    @Test
    void invalidBearerDoesNotSilentlyBecomeGuestChat() throws Exception {
        when(context.getBean(JwtService.class).parseAccessToken("expired"))
                .thenThrow(new io.jsonwebtoken.MalformedJwtException("Invalid token"));
        mvc.perform(post("/api/chatbot/messages").header("Authorization", "Bearer expired")
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hello\"}"))
                .andExpect(status().isUnauthorized());
        verifyNoInteractions(chat);
    }

    @Test
    void guestCannotListAccounts() throws Exception {
        mvc.perform(get("/api/admin/users")).andExpect(status().isUnauthorized());
        verifyNoInteractions(context.getBean(AdminAccountQueryService.class));
    }

    @Test
    void ordinaryUserCannotListAccounts() throws Exception {
        mvc.perform(get("/api/admin/users").with(user("buyer").roles("USER")))
                .andExpect(status().isForbidden());
        verifyNoInteractions(context.getBean(AdminAccountQueryService.class));
    }

    @Test
    void adminCanListAccountsAndFiltersAreBound() throws Exception {
        var accounts = context.getBean(AdminAccountQueryService.class);
        when(accounts.list(any())).thenReturn(new PageResponse<AdminAccountDTO>(List.of(), 0, 20, 0, 0, true, true));
        mvc.perform(get("/api/admin/users").with(user("admin").roles("ADMIN"))
                        .param("keyword", "nguyen").param("role", "USER").param("locked", "false"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.content").isArray());
        verify(accounts).list(argThat(r -> "nguyen".equals(r.getKeyword())
                && r.getRole() == backend.model.UserEnum.USER && Boolean.FALSE.equals(r.getLocked())));
    }

    @Test
    void adminListRejectsInvalidQueryParameters() throws Exception {
        mvc.perform(get("/api/admin/users").with(user("admin").roles("ADMIN")).param("size", "101"))
                .andExpect(status().isBadRequest());
        mvc.perform(get("/api/admin/users").with(user("admin").roles("ADMIN")).param("role", "UNKNOWN"))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(context.getBean(AdminAccountQueryService.class));
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebMvc
    @EnableWebSecurity
    @Import({SecurityConfig.class, ProductChatController.class, AccountAccessController.class, backend.exception.GlobalExceptionHandler.class})
    static class TestConfig {
        @Bean
        ProductChatConversationService chat() { return mock(ProductChatConversationService.class); }

        @Bean
        ChatHistoryService history() { return mock(ChatHistoryService.class); }

        @Bean
        AdminAccountQueryService accounts() { return mock(AdminAccountQueryService.class); }

        @Bean
        AccountAccessService access() { return mock(AccountAccessService.class); }

        @Bean
        SecurityErrorHandler errors() { return new SecurityErrorHandler(JsonMapper.builder().build()); }

        @Bean
        JwtService jwtService() { return mock(JwtService.class); }

        @Bean
        JwtAuthenticationFilter jwt(SecurityErrorHandler errors, JwtService jwtService) {
            return new JwtAuthenticationFilter(jwtService, mock(TokenSessionService.class), errors);
        }
    }
}

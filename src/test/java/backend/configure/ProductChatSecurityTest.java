package backend.configure;

import backend.controller.ProductChatController;
import backend.controller.AccountAccessController;
import backend.dto.common.PageResponse;
import backend.dto.user.AdminAccountDTO;
import backend.service.AdminAccountQueryService;
import backend.service.AccountAccessService;
import backend.dto.chat.ProductChatResponse;
import backend.service.JwtService;
import backend.service.ProductChatService;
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
    private ProductChatService chat;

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
        chat = context.getBean(ProductChatService.class);
        when(chat.chat(any())).thenReturn(new ProductChatResponse("Hello", List.of()));
        mvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    }

    @AfterEach
    void tearDown() { context.close(); }

    @Test
    void guestCanChatWithoutJwt() throws Exception {
        mvc.perform(post("/api/chatbot/messages").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"Hello\",\"history\":[]}"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.reply").value("Hello"));
        verify(chat).chat(any());
    }

    @Test
    void authenticatedUserCanStillChat() throws Exception {
        mvc.perform(post("/api/chatbot/messages").with(user("buyer").roles("USER"))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"message\":\"Hello\"}"))
                .andExpect(status().isOk());
        verify(chat).chat(any());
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
    @Import({SecurityConfig.class, ProductChatController.class, AccountAccessController.class})
    static class TestConfig {
        @Bean
        ProductChatService chat() { return mock(ProductChatService.class); }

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

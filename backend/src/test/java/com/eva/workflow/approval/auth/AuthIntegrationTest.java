package com.eva.workflow.approval.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.cookie;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;

import com.eva.workflow.approval.TestcontainersConfiguration;
import com.eva.workflow.approval.application.auth.RefreshTokenService;
import com.eva.workflow.approval.application.auth.SeedAccountPasswordInitializer;
import com.eva.workflow.approval.application.auth.SeedAccountProperties;
import com.eva.workflow.approval.infrastructure.persistence.jpa.repository.EmployeeRepository;

import jakarta.persistence.EntityManager;
import jakarta.servlet.http.Cookie;

@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
class AuthIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private EmployeeRepository employeeRepository;

    @Autowired
    private RefreshTokenService refreshTokenService;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private EntityManager entityManager;

    @Test
    @Transactional
    void changingTheSeedPasswordEndsOldSessionsButSparesAccountsWithTheirOwnPassword() throws Exception {
        MvcResult oldSession = login("huang.yating@example.com", "password123");
        Cookie oldAccessToken = oldSession.getResponse().getCookie("workflow-token");
        Cookie oldRefreshToken = oldSession.getResponse().getCookie("workflow-refresh-token");
        jdbcTemplate.update("UPDATE employees SET password_hash = ? WHERE email = 'li.jianguo@example.com'",
                passwordEncoder.encode("my own password"));

        new SeedAccountPasswordInitializer(
                employeeRepository, refreshTokenService, passwordEncoder, new SeedAccountProperties("rotated password")
        ).run(new DefaultApplicationArguments());

        mockMvc.perform(loginRequest("huang.yating@example.com", "password123")).andExpect(status().isUnauthorized());
        mockMvc.perform(loginRequest("huang.yating@example.com", "rotated password")).andExpect(status().isOk());
        mockMvc.perform(get("/api/auth/me").cookie(oldAccessToken)).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").cookie(oldRefreshToken)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/auth/me").cookie(loginAndGetCookie("huang.yating@example.com", "rotated password")))
                .andExpect(status().isOk());
        mockMvc.perform(loginRequest("li.jianguo@example.com", "my own password")).andExpect(status().isOk());
    }

    @Test
    @Transactional
    void deactivatingAnEmployeeEndsTheirSessions() throws Exception {
        MvcResult session = login("huang.yating@example.com", "password123");
        entityManager.flush();
        entityManager.clear();

        jdbcTemplate.update("UPDATE employees SET active = FALSE WHERE email = 'huang.yating@example.com'");

        mockMvc.perform(get("/api/auth/me").cookie(session.getResponse().getCookie("workflow-token")))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/auth/refresh").cookie(session.getResponse().getCookie("workflow-refresh-token")))
                .andExpect(status().isUnauthorized());
    }

    private MockHttpServletRequestBuilder loginRequest(String email, String password) {
        return post("/api/auth/login")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\": \"%s\", \"password\": \"%s\"}".formatted(email, password));
    }

    @Test
    void loginSetsHttpOnlyCookieAndReturnsEmployeeSummary() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "huang.yating@example.com",
                                  "password": "password123"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("workflow-token"))
                .andExpect(cookie().exists("workflow-refresh-token"))
                .andExpect(cookie().httpOnly("workflow-token", true))
                .andExpect(cookie().httpOnly("workflow-refresh-token", true))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("SameSite=Lax")))
                .andExpect(jsonPath("$.token").doesNotExist())
                .andExpect(jsonPath("$.employeeId").value(7))
                .andExpect(jsonPath("$.name").value("黃雅婷"))
                .andExpect(jsonPath("$.role").value("EMPLOYEE"));
    }

    @Test
    void meReturnsCurrentEmployeeWhenJwtCookieIsValid() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(get("/api/auth/me")
                        .cookie(tokenCookie))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(7))
                .andExpect(jsonPath("$.employeeNo").value("EMP007"))
                .andExpect(jsonPath("$.name").value("黃雅婷"))
                .andExpect(jsonPath("$.email").value("huang.yating@example.com"))
                .andExpect(jsonPath("$.role").value("EMPLOYEE"))
                .andExpect(jsonPath("$.departmentId").value(5))
                .andExpect(jsonPath("$.managerId").value(5));
    }

    @Test
    void meReturnsCurrentEmployeeWhenAuthorizationHeaderIsValid() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(get("/api/auth/me")
                        .header("Authorization", "Bearer " + tokenCookie.getValue()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("黃雅婷"));
    }

    @Test
    void loginRejectsInvalidPassword() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "huang.yating@example.com",
                                  "password": "wrong-password"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("Invalid email or password"))
                .andExpect(jsonPath("$.requestId").isString());
    }

    @Test
    void loginRejectsInvalidPasswordInTraditionalChineseWhenAcceptLanguageIsZhTw() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .header("Accept-Language", "zh-TW")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "huang.yating@example.com",
                                  "password": "wrong-password"
                                }
                                """))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("INVALID_CREDENTIALS"))
                .andExpect(jsonPath("$.message").value("帳號或密碼錯誤"));
    }

    @Test
    void meRejectsRequestWithoutJwt() throws Exception {
        mockMvc.perform(get("/api/auth/me"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
                .andExpect(jsonPath("$.message").value("Authentication is required"))
                .andExpect(jsonPath("$.requestId").isString());
    }

    @Test
    void returns400WhenRequestBodyIsMalformed() throws Exception {
        mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ invalid json }"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST_BODY"));
    }

    @Test
    void returns405WhenMethodNotSupported() throws Exception {
        mockMvc.perform(get("/api/auth/login"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"));
    }

    @Test
    void returns400WhenRequiredParameterIsMissing() throws Exception {
        Cookie tokenCookie = loginAndGetCookie("huang.yating@example.com", "password123");

        mockMvc.perform(get("/api/employees/available-deputies")
                        .cookie(tokenCookie))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("MISSING_PARAMETER"));
    }

    @Test
    void sessionCookiesAreOnlySentOverHttps() throws Exception {
        MvcResult loginResult = login("huang.yating@example.com", "password123");
        Cookie refreshCookie = loginResult.getResponse().getCookie("workflow-refresh-token");

        assertThat(loginResult.getResponse().getCookie("workflow-token").getSecure()).isTrue();
        assertThat(refreshCookie.getSecure()).isTrue();
        mockMvc.perform(post("/api/auth/refresh").cookie(refreshCookie))
                .andExpect(cookie().secure("workflow-token", true))
                .andExpect(cookie().secure("workflow-refresh-token", true));
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(cookie().secure("workflow-token", true))
                .andExpect(cookie().secure("workflow-refresh-token", true));
    }

    @Test
    void logoutClearsCookie() throws Exception {
        mockMvc.perform(post("/api/auth/logout"))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("workflow-token"))
                .andExpect(cookie().exists("workflow-refresh-token"))
                .andExpect(header().string("Set-Cookie", org.hamcrest.Matchers.containsString("SameSite=Lax")))
                .andExpect(cookie().maxAge("workflow-token", 0))
                .andExpect(cookie().maxAge("workflow-refresh-token", 0));
    }

    @Test
    void refreshRotatesRefreshCookieAndReturnsNewAccessCookie() throws Exception {
        MvcResult loginResult = login("huang.yating@example.com", "password123");
        Cookie refreshCookie = loginResult.getResponse().getCookie("workflow-refresh-token");
        Cookie accessCookie = loginResult.getResponse().getCookie("workflow-token");

        mockMvc.perform(post("/api/auth/refresh")
                        .cookie(refreshCookie))
                .andExpect(status().isOk())
                .andExpect(cookie().exists("workflow-token"))
                .andExpect(cookie().exists("workflow-refresh-token"))
                .andExpect(cookie().value("workflow-token", org.hamcrest.Matchers.not(accessCookie.getValue())))
                .andExpect(cookie().value("workflow-refresh-token", org.hamcrest.Matchers.not(refreshCookie.getValue())));
    }

    @Test
    void replayingAUsedRefreshTokenRevokesTheTokensIssuedAfterIt() throws Exception {
        Cookie firstToken = login("huang.yating@example.com", "password123").getResponse().getCookie("workflow-refresh-token");
        Cookie secondToken = mockMvc.perform(post("/api/auth/refresh").cookie(firstToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("workflow-refresh-token");

        mockMvc.perform(post("/api/auth/refresh").cookie(firstToken))
                .andExpect(status().isUnauthorized());

        mockMvc.perform(post("/api/auth/refresh").cookie(secondToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loggingOutAlsoEndsTheTokensIssuedAfterTheOneTheBrowserStillHas() throws Exception {
        Cookie firstToken = login("huang.yating@example.com", "password123").getResponse().getCookie("workflow-refresh-token");
        Cookie secondToken = refresh(firstToken);

        mockMvc.perform(post("/api/auth/logout").cookie(firstToken))
                .andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/refresh").cookie(secondToken))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void loggingOutKeepsTheSessionsOnOtherDevices() throws Exception {
        Cookie laptop = login("huang.yating@example.com", "password123").getResponse().getCookie("workflow-refresh-token");
        Cookie phone = login("huang.yating@example.com", "password123").getResponse().getCookie("workflow-refresh-token");

        mockMvc.perform(post("/api/auth/logout").cookie(laptop))
                .andExpect(status().isOk());

        refresh(phone);
    }

    private Cookie refresh(Cookie refreshToken) throws Exception {
        return mockMvc.perform(post("/api/auth/refresh").cookie(refreshToken))
                .andExpect(status().isOk())
                .andReturn().getResponse().getCookie("workflow-refresh-token");
    }

    private Cookie loginAndGetCookie(String email, String password) throws Exception {
        MvcResult result = login(email, password);
        return result.getResponse().getCookie("workflow-token");
    }

    private MvcResult login(String email, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "email": "%s",
                                  "password": "%s"
                                }
                                """.formatted(email, password)))
                .andExpect(status().isOk())
                .andReturn();
    }
}

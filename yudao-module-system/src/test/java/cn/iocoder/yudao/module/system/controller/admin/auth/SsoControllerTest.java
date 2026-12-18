package cn.iocoder.yudao.module.system.controller.admin.auth;

import cn.hutool.core.codec.Base64;
import cn.hutool.json.JSONObject;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import cn.iocoder.yudao.module.system.util.AESUtils;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.MockedStatic;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.test.util.ReflectionTestUtils;

import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
public class SsoControllerTest {

    @InjectMocks
    private SsoController ssoController;

    @Mock
    private AdminUserService adminUserService;

    @Mock
    private StringRedisTemplate stringRedisTemplate;

    @Mock
    private ValueOperations<String, String> valueOperations;

    @Mock
    private HttpServletResponse response;

    private static final String MOBILE = "test-mobile";
    private static final String FRONTEND_URL = "http://localhost:80";

    @BeforeEach
    void setUp() {
        // 注入 @Value 属性
        ReflectionTestUtils.setField(ssoController, "frontendUrl", FRONTEND_URL);
        TenantContextHolder.clear();
        TenantContextHolder.setIgnore(true);
    }

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
    }

    /**
     * 辅助方法：生成模拟的 JWT Token
     */
    private String generateMockToken(JSONObject payloadJson) {
        String base64Payload = Base64.encode(payloadJson.toString());
        return "header." + base64Payload + ".signature";
    }

    private JSONObject getBasePayload() {
        return new JSONObject().set("encrypt_str", "mock-encrypted")
                .set("user_name", "existing-username").set("ding_id", "ding-current");
    }

    @Test
    void testSsoLogin_TokenIsEmpty() throws IOException {
        Map<String, String> params = new HashMap<>();
        ssoController.ssoLogin(params, response);
        verify(response).sendRedirect(FRONTEND_URL + "/sso-error?error=token_is_empty");
    }

    @Test
    void testSsoLogin_TokenFormatError() throws IOException {
        Map<String, String> params = new HashMap<>();
        params.put("token", "invalid_token_without_dot");

        ssoController.ssoLogin(params, response);
        verify(response).sendRedirect(FRONTEND_URL + "/sso-error?error=token_format_error");
    }

    @Test
    void testSsoLogin_TokenDecodeError() throws IOException {
        Map<String, String> params = new HashMap<>();
        params.put("token", "header.!!!invalid_base64!!!.sig");

        ssoController.ssoLogin(params, response);
        verify(response).sendRedirect(FRONTEND_URL + "/sso-error?error=token_decode_error");
    }

    @Test
    void testSsoLogin_PhoneNumberNotFound() throws IOException {
        JSONObject payload = getBasePayload();
        payload.set("encrypt_str", ""); // 置空加密字符串

        Map<String, String> params = new HashMap<>();
        params.put("token", generateMockToken(payload));

        ssoController.ssoLogin(params, response);
        verify(response).sendRedirect(FRONTEND_URL + "/sso-error?error=phone_number_not_found");
        verifyNoInteractions(adminUserService, stringRedisTemplate, valueOperations);
    }

    @Test
    void testSsoLogin_UnknownMobileDoesNotFallBackToUsername() throws IOException {
        mockSsoUsers();

        loginWithMobile(getBasePayload());

        verifyRejected("user_not_found");
    }

    @Test
    void testSsoLogin_ConcurrentUnknownMobile() throws Exception {
        CyclicBarrier bothLookingUp = new CyclicBarrier(2);
        when(adminUserService.getSsoUsersByMobile(MOBILE)).thenAnswer(invocation -> {
            bothLookingUp.await(5, TimeUnit.SECONDS);
            return Collections.emptyList();
        });
        Callable<HttpServletResponse> login = () -> {
            HttpServletResponse attempt = mock(HttpServletResponse.class);
            try {
                loginWithMobile(getBasePayload(), attempt);
                return attempt;
            } finally {
                TenantContextHolder.clear();
            }
        };
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            for (Future<HttpServletResponse> result : pool.invokeAll(Arrays.asList(login, login), 10, TimeUnit.SECONDS)) {
                verify(result.get()).sendRedirect(FRONTEND_URL + "/sso-error?error=user_not_found");
            }
        } finally {
            pool.shutdownNow();
        }
        verify(adminUserService, times(2)).getSsoUsersByMobile(MOBILE);
        verifyNoMoreInteractions(adminUserService);
        verifyNoInteractions(stringRedisTemplate, valueOperations);
    }

    @ParameterizedTest
    @EnumSource(CommonStatusEnum.class)
    void testSsoLogin_DuplicateMobileRejectsEvenIfOneIsDisabled(CommonStatusEnum secondStatus) throws IOException {
        mockSsoUsers(new AdminUserDO().setId(100L).setStatus(CommonStatusEnum.ENABLE.getStatus()),
                new AdminUserDO().setId(101L).setStatus(secondStatus.getStatus()));

        loginWithMobile(getBasePayload());

        verifyRejected("user_mobile_conflict");
    }

    @Test
    void testSsoLogin_ExistingUser_Disabled() throws IOException {
        mockSsoUsers(new AdminUserDO().setId(300L).setStatus(CommonStatusEnum.DISABLE.getStatus()));

        loginWithMobile(getBasePayload());

        verifyRejected("user_disabled");
    }

    @Test
    void testSsoLogin_QueryFailed() throws IOException {
        when(adminUserService.getSsoUsersByMobile(MOBILE)).thenThrow(new IllegalStateException("query failed"));

        loginWithMobile(getBasePayload());

        verifyRejected("sso_exception");
    }

    @Test
    void testSsoLogin_ExistingUser_UpdateDingId() throws IOException {
        mockSsoUsers(new AdminUserDO().setId(200L).setStatus(CommonStatusEnum.ENABLE.getStatus()).setDingId("ding-old"));
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);

        loginWithMobile(getBasePayload());

        verify(adminUserService).updateUserDingId(200L, "ding-current");
        verifyLoginSuccess();
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {" ", "ding-current"})
    void testSsoLogin_ExistingUser_KeepDingId(String dingId) throws IOException {
        mockSsoUsers(new AdminUserDO().setId(200L).setStatus(CommonStatusEnum.ENABLE.getStatus()).setDingId("ding-current"));
        when(stringRedisTemplate.opsForValue()).thenReturn(valueOperations);

        loginWithMobile(getBasePayload().set("ding_id", dingId));

        verifyLoginSuccess();
    }

    private void mockSsoUsers(AdminUserDO... users) {
        when(adminUserService.getSsoUsersByMobile(MOBILE)).thenAnswer(invocation -> {
            assertEquals(1L, TenantContextHolder.getTenantId());
            assertFalse(TenantContextHolder.isIgnore());
            return Arrays.asList(users);
        });
    }

    private void loginWithMobile(JSONObject payload) throws IOException {
        loginWithMobile(payload, response);
    }

    private void loginWithMobile(JSONObject payload, HttpServletResponse response) throws IOException {
        try (MockedStatic<AESUtils> aes = mockStatic(AESUtils.class)) {
            aes.when(() -> AESUtils.decrypt(eq("mock-encrypted"), anyString())).thenReturn(MOBILE + "_mock");
            ssoController.ssoLogin(Collections.singletonMap("token", generateMockToken(payload)), response);
        }
    }

    private void verifyRejected(String error) throws IOException {
        verify(response).sendRedirect(FRONTEND_URL + "/sso-error?error=" + error);
        verify(adminUserService).getSsoUsersByMobile(MOBILE);
        verifyNoMoreInteractions(adminUserService);
        verifyNoInteractions(stringRedisTemplate, valueOperations);
    }

    private void verifyLoginSuccess() throws IOException {
        verify(adminUserService).getSsoUsersByMobile(MOBILE);
        verifyNoMoreInteractions(adminUserService);
        ArgumentCaptor<String> redirect = ArgumentCaptor.forClass(String.class);
        verify(response).sendRedirect(redirect.capture());
        String prefix = FRONTEND_URL + "/sso-redirect?ticket=";
        assertTrue(redirect.getValue().startsWith(prefix));
        String ticket = redirect.getValue().substring(prefix.length());
        assertFalse(ticket.isEmpty());
        verify(valueOperations).set("sso:ticket:" + ticket, "200", 60L, TimeUnit.SECONDS);
    }

}

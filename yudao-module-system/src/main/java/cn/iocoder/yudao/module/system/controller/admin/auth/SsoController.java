package cn.iocoder.yudao.module.system.controller.admin.auth;

import cn.hutool.core.codec.Base64;
import cn.hutool.core.util.IdUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.json.JSONObject;
import cn.hutool.json.JSONUtil;
import cn.iocoder.yudao.framework.common.enums.CommonStatusEnum;
import cn.iocoder.yudao.framework.tenant.core.context.TenantContextHolder;
import cn.iocoder.yudao.module.system.dal.dataobject.user.AdminUserDO;
import cn.iocoder.yudao.module.system.service.user.AdminUserService;
import cn.iocoder.yudao.module.system.util.AESUtils;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

import javax.annotation.Resource;
import javax.annotation.security.PermitAll;
import javax.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.TimeUnit;

@Tag(name = "单点登录")
@RestController
@RequestMapping("/system/sso")
@Validated
@Slf4j
public class SsoController {

    @Resource
    private AdminUserService adminUserService;

    @Resource
    private StringRedisTemplate stringRedisTemplate;

    @Value("${oa.sso.frontend-url:http://localhost:8081}")
    private String frontendUrl;;

    private static final String TICKET_REDIS_KEY_PREFIX = "sso:ticket:";
    private static final String DECRYPT_KEY = "gisq39561c9fe068";

    @GetMapping("/sso-login")
    @PermitAll
    @Operation(summary = "单点登录换区票据")
    public void ssoLogin(@RequestParam Map<String, String> params, HttpServletResponse response) throws IOException {
        String token = params.get("token");
        if (StrUtil.isBlank(token)) {
            token = params.get("Token"); // 兼容大小写
        }

        try {
            // 1. 基础校验 Token
            if (StrUtil.isBlank(token)) {
                throw new IllegalArgumentException("token_is_empty");
            }

            String[] tokenParts = token.split("\\.");
            if (tokenParts.length < 2) {
                throw new IllegalArgumentException("token_format_error");
            }
//            String jsonStr;
//            try {
//                String payload = tokenParts[1];
//                jsonStr = Base64.decodeStr(payload, StandardCharsets.UTF_8);
//            } catch (Exception e) {
//                throw new IllegalArgumentException("token_decode_error");
//            }
//
//            JSONObject userInfoJson = JSONUtil.parseObj(jsonStr);
            JSONObject userInfoJson;
            try {
                String payload = tokenParts[1];
                String jsonStr = Base64.decodeStr(payload, StandardCharsets.UTF_8);
                // 把 JSON 解析也包进来，任何解析失败都算 token_decode_error
                userInfoJson = JSONUtil.parseObj(jsonStr);
            } catch (Exception e) {
                throw new IllegalArgumentException("token_decode_error");
            }

            // SSO 只使用解密后的手机号匹配本地账号。
            String encryptStr = userInfoJson.getStr("encrypt_str");
            String userPhone = null;
            if (StrUtil.isNotBlank(encryptStr)) {
                try {
                    String decryptStr = AESUtils.decrypt(encryptStr, DECRYPT_KEY);
                    String[] telAndIdNum = decryptStr.split("_");
                    userPhone = telAndIdNum.length > 0 ? telAndIdNum[0] : null;
                } catch (Exception e) {
                    log.error("AES解密手机号失败", e);
                }
            }
            // 【拦截点】：如果解析不出手机号，直接报错中断，返回前端错误页
            if (StrUtil.isBlank(userPhone)) {
                log.error("SSO解析手机号失败，token内容中缺少有效的手机号信息");
                throw new IllegalArgumentException("phone_number_not_found");
            }

            // 只匹配租户 1 的已有账号，不按用户名兜底或创建用户。
            TenantContextHolder.setTenantId(1L);
            TenantContextHolder.setIgnore(false);
            List<AdminUserDO> users = adminUserService.getSsoUsersByMobile(userPhone);
            if (users.isEmpty()) {
                throw new SecurityException("user_not_found");
            }
            if (users.size() > 1) {
                throw new SecurityException("user_mobile_conflict");
            }
            AdminUserDO user = users.get(0);
            if (CommonStatusEnum.DISABLE.getStatus().equals(user.getStatus())) {
                throw new SecurityException("user_disabled");
            }

            String dingId = userInfoJson.getStr("ding_id");
            if (StrUtil.isNotBlank(dingId) && !Objects.equals(dingId, user.getDingId())) {
                adminUserService.updateUserDingId(user.getId(), dingId);
            }

            String ticket = IdUtil.fastSimpleUUID();
            String redisKey = TICKET_REDIS_KEY_PREFIX + ticket;
            stringRedisTemplate.opsForValue().set(redisKey, String.valueOf(user.getId()), 60, TimeUnit.SECONDS);

            String redirectUrl = StrUtil.format("{}/sso-redirect?ticket={}", frontendUrl, ticket);
            response.sendRedirect(redirectUrl);

        } catch (Exception e) {
            // ================== 异常统一处理并重定向到前端错误页 ==================
            log.error("SSO登录异常", e);
            String errorCode = "sso_exception"; // 默认错误码

            // 提取具体的错误标识
            if (e instanceof IllegalArgumentException || e instanceof SecurityException) {
                errorCode = e.getMessage();
            }

            // 对错误信息进行编码，防止 URL 格式非法
            String encodedError = URLEncoder.encode(errorCode, StandardCharsets.UTF_8.name());
            response.sendRedirect(frontendUrl + "/sso-error?error=" + encodedError);
        }
    }

}

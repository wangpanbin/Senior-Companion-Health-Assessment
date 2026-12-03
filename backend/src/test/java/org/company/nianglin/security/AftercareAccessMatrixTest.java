package org.company.nianglin.security;

import org.company.nianglin.common.ResultCode;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.support.TestTokens;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 诊后清单越权矩阵：4 角色 × 读 / 写两类接口（ADR-0027）。
 *
 * <h3>为什么这张矩阵比别的模块更要盯 ADMIN</h3>
 *
 * <p>其它模块的 ADMIN 是「管理方」，越权矩阵通常只断言他不能替用户做业务操作。
 * 诊后清单不一样：清单里是检查报告原件与医嘱转述，属医疗信息，
 * <b>管理员连读都不允许</b> —— 这条口径比 ADR-0011 的「聊天仲裁只读」更严。
 * 因此本类对 ADMIN 的每一条断言都是 403（HTTP 层），不是 200 + 业务码。</p>
 *
 * <h3>依赖的种子数据（V2，与 OrderAccessMatrixTest / OrderFeeItemTest 同源）</h3>
 * <ul>
 *   <li>订单 <b>1025</b>：COMPLETED，下单家属 <b>125</b>、就诊老人档案 <b>425</b>（用户 <b>225</b>）、
 *       接单陪诊员 <b>301</b>；</li>
 *   <li>订单 <b>1001</b>：PENDING，下单家属 <b>101</b> —— 用于验证状态门禁；</li>
 *   <li>家属 <b>101</b> / 陪诊员 <b>307</b>：与 1025 无关，用于验证归属校验。</li>
 * </ul>
 *
 * <p>写用例全部包在测试事务里回滚，不污染共享开发库。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@SpringBootTest
@AutoConfigureMockMvc
@DisplayName("诊后清单越权矩阵：4 角色 × 读 / 写")
class AftercareAccessMatrixTest {

    private static final String AUTH_HEADER = "Authorization";
    private static final String JSON = MediaType.APPLICATION_JSON_VALUE;

    /** 靶子订单：COMPLETED，家属 125 / 老人档案 425（用户 225）/ 陪诊员 301 */
    private static final long COMPLETED_ORDER = 1025L;
    /** 状态门禁靶子：PENDING，家属 101 */
    private static final long PENDING_ORDER = 1001L;

    private static final long FAMILY_OWNER = 125L;
    private static final long FAMILY_OTHER = 101L;
    private static final long COMPANION_OWNER = 301L;
    private static final long COMPANION_OTHER = 307L;
    private static final long ELDER_USER = 225L;
    private static final long ADMIN_ID = 1L;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider tokenProvider;

    @Autowired
    private TokenStore tokenStore;

    /** 只用于「把靶子订单恢复到无清单状态」，见 clearAftercareOfTargetOrder 的注释 */
    @Autowired
    private JdbcTemplate jdbcTemplate;

    /* ================================================================== */
    /* 1 · 读：家属 / 陪诊员 / 老人可读，无关方 13004，ADMIN 403           */
    /* ================================================================== */

    @ParameterizedTest(name = "读 · {0} → 200")
    @ValueSource(strings = {RoleConstants.FAMILY, RoleConstants.COMPANION, RoleConstants.ELDER})
    @DisplayName("读 · 本单三方（家属 / 陪诊员 / 老人本人）都能读")
    void involvedPartiesShouldRead(String role) throws Exception {
        mockMvc.perform(get("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(userIdOf(role), role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200));
    }

    @Test
    @DisplayName("读 · 另一个家属（角色对、账号真实）→ 13004")
    void otherFamilyShouldNotRead() throws Exception {
        mockMvc.perform(get("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(FAMILY_OTHER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    @Test
    @DisplayName("读 · 另一个陪诊员 → 13004")
    void otherCompanionShouldNotRead() throws Exception {
        mockMvc.perform(get("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(COMPANION_OTHER, RoleConstants.COMPANION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    @Test
    @DisplayName("读 · ADMIN → 403（读也不允许，与 ADR-0011 的仲裁只读不同）")
    void adminShouldNotRead() throws Exception {
        mockMvc.perform(get("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(ADMIN_ID, RoleConstants.ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("读 · 未登录 → 401")
    void anonymousShouldGet401OnRead() throws Exception {
        mockMvc.perform(get("/api/aftercare/order/{orderId}", COMPLETED_ORDER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    /* ================================================================== */
    /* 2 · 写：家属 / 陪诊员可写，老人 403，ADMIN 403，无关方 13004         */
    /* ================================================================== */

    @ParameterizedTest(name = "写 · {0} → 200")
    @ValueSource(strings = {RoleConstants.FAMILY, RoleConstants.COMPANION})
    @Transactional
    @DisplayName("写 · 下单家属与本单陪诊员都能创建清单")
    void writersShouldCreateChecklist(String role) throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(userIdOf(role), role)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andExpect(jsonPath("$.data.orderId").value(COMPLETED_ORDER));
    }

    @Test
    @DisplayName("写 · 老人本人 → 403 只读（必须由家属或陪诊员代做）")
    void elderShouldNotWrite() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(ELDER_USER, RoleConstants.ELDER)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403))
                .andExpect(jsonPath("$.message").value(containsString("只读")));
    }

    @Test
    @DisplayName("写 · ADMIN → 403（不做业务数据的代操作）")
    void adminShouldNotWrite() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(ADMIN_ID, RoleConstants.ADMIN)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @DisplayName("写 · 另一个家属 → 13004（写路径同样要过归属）")
    void otherFamilyShouldNotWrite() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(FAMILY_OTHER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    @Test
    @DisplayName("写 · 另一个陪诊员 → 13004")
    void otherCompanionShouldNotWrite() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(COMPANION_OTHER, RoleConstants.COMPANION)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    @Test
    @DisplayName("写 · 未登录 → 401")
    void anonymousShouldGet401OnWrite() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", COMPLETED_ORDER))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value(401));
    }

    /* ================================================================== */
    /* 3 · 状态门禁：PENDING 单不许建清单                                   */
    /* ================================================================== */

    @Test
    @DisplayName("状态门禁 · 本单家属对 PENDING 订单建清单 → 13002")
    void pendingOrderShouldRejectChecklist() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", PENDING_ORDER)
                        .header(AUTH_HEADER, bearer(FAMILY_OTHER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_ORDER_STATUS_ILLEGAL.getCode()));
    }

    @Test
    @DisplayName("状态门禁 · 归属先于状态：外人对 PENDING 订单 → 13004 而不是 13002")
    void unrelatedPartyOnPendingOrderShouldGet13004() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", PENDING_ORDER)
                        .header(AUTH_HEADER, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    /* ================================================================== */
    /* 4 · 条目级越权：条目 → 清单 → 订单 → 归属                           */
    /* ================================================================== */

    @Test
    @Transactional
    @DisplayName("条目级 · 家属建清单并录一条报告后，另一个家属改它 → 13004")
    void otherFamilyShouldNotEditItem() throws Exception {
        long reportId = createChecklistAndReport();

        mockMvc.perform(put("/api/aftercare/report/{id}", reportId)
                        .header(AUTH_HEADER, bearer(FAMILY_OTHER, RoleConstants.FAMILY))
                        .contentType(JSON)
                        .content(reportBody("血常规")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    @Test
    @Transactional
    @DisplayName("条目级 · 老人改条目 → 403 只读")
    void elderShouldNotEditItem() throws Exception {
        long reportId = createChecklistAndReport();

        mockMvc.perform(put("/api/aftercare/report/{id}", reportId)
                        .header(AUTH_HEADER, bearer(ELDER_USER, RoleConstants.ELDER))
                        .contentType(JSON)
                        .content(reportBody("血常规")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @Transactional
    @DisplayName("条目级 · ADMIN 改条目 → 403")
    void adminShouldNotEditItem() throws Exception {
        long reportId = createChecklistAndReport();

        mockMvc.perform(put("/api/aftercare/report/{id}", reportId)
                        .header(AUTH_HEADER, bearer(ADMIN_ID, RoleConstants.ADMIN))
                        .contentType(JSON)
                        .content(reportBody("血常规")))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(403));
    }

    @Test
    @Transactional
    @DisplayName("条目级 · 条目不存在 → 13003（与越权码分开，便于排查）")
    void missingItemShouldReturn13003() throws Exception {
        mockMvc.perform(put("/api/aftercare/report/{id}", 999999L)
                        .header(AUTH_HEADER, bearer(FAMILY_OWNER, RoleConstants.FAMILY))
                        .contentType(JSON)
                        .content(reportBody("血常规")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_ITEM_NOT_FOUND.getCode()));
    }

    @Test
    @Transactional
    @DisplayName("条目级 · 未建清单就录报告 → 13001（不自动建容器）")
    void reportWithoutChecklistShouldReturn13001() throws Exception {
        clearAftercareOfTargetOrder();
        mockMvc.perform(post("/api/aftercare/order/{orderId}/report", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(FAMILY_OWNER, RoleConstants.FAMILY))
                        .contentType(JSON)
                        .content(reportBody("血常规")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NOT_FOUND.getCode()));
    }

    /* ================================================================== */

    /**
     * 把靶子订单恢复成「没有诊后清单」。
     *
     * <p>诊后清单**没有种子数据**，理论上这张表对 1025 是空的；但联调 / e2e 脚本手工造过数之后
     * 可能留下残留，那会让「未建清单 → 13001」这条断言变成假红。物理删除放在测试事务里，
     * 用例结束自动回滚，不会真的动开发库。</p>
     *
     * <p>用物理删除而不是逻辑删除：容器表的唯一键 {@code uk_aftercare_order} 不带 deleted，
     * 逻辑删除的行仍会挡住重新创建。</p>
     */
    private void clearAftercareOfTargetOrder() {
        jdbcTemplate.update("DELETE FROM aftercare_report WHERE order_id = ?", COMPLETED_ORDER);
        jdbcTemplate.update("DELETE FROM aftercare_advice WHERE order_id = ?", COMPLETED_ORDER);
        jdbcTemplate.update("DELETE FROM aftercare_followup WHERE order_id = ?", COMPLETED_ORDER);
        jdbcTemplate.update("DELETE FROM aftercare_checklist WHERE order_id = ?", COMPLETED_ORDER);
    }

    /** 建清单 + 录一条报告，返回报告条目 ID（调用方必须已在测试事务里） */
    private long createChecklistAndReport() throws Exception {
        mockMvc.perform(post("/api/aftercare/order/{orderId}", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(jsonPath("$.code").value(200));
        String body = mockMvc.perform(post("/api/aftercare/order/{orderId}/report", COMPLETED_ORDER)
                        .header(AUTH_HEADER, bearer(FAMILY_OWNER, RoleConstants.FAMILY))
                        .contentType(JSON)
                        .content(reportBody("血常规")))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn().getResponse().getContentAsString();
        return readId(body);
    }

    /** 从响应里取 data.id（不引 JSON 库：只需要一个数字，Jackson 的 readTree 更重） */
    private static long readId(String body) {
        int index = body.indexOf("\"id\":");
        if (index < 0) {
            throw new IllegalStateException("响应里没有 data.id：" + body);
        }
        int start = index + 5;
        int end = start;
        while (end < body.length() && (Character.isDigit(body.charAt(end)) || body.charAt(end) == ' ')) {
            end++;
        }
        return Long.parseLong(body.substring(start, end).trim());
    }

    private static String reportBody(String itemName) {
        return "{\"itemName\":\"" + itemName + "\"}";
    }

    private long userIdOf(String role) {
        return switch (role) {
            case RoleConstants.FAMILY -> FAMILY_OWNER;
            case RoleConstants.COMPANION -> COMPANION_OWNER;
            case RoleConstants.ELDER -> ELDER_USER;
            default -> ADMIN_ID;
        };
    }

    private String bearer(long userId, String role) {
        return TestTokens.bearer(tokenProvider, tokenStore, userId, role, "aftercare");
    }
}

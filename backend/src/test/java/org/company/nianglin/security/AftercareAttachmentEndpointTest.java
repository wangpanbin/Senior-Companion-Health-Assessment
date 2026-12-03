package org.company.nianglin.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.company.nianglin.common.ResultCode;
import org.company.nianglin.constant.RoleConstants;
import org.company.nianglin.support.TestTokens;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 诊后检查报告附件：专属上传 / 受控读取 / 直连被拦（ADR-0027）。
 *
 * <h3>为什么这个类必须存在</h3>
 *
 * <p>「ADMIN 不可见」这条决策在附件上有两个独立的落点，缺一个就形同虚设：</p>
 * <ol>
 *   <li>{@code UploadAccessGuardFilter} 必须把 {@code AFTERCARE_REPORT} 放进受控名单 ——
 *       否则报告原件的原始 URL 免登录可直连；</li>
 *   <li>读取只能走带鉴权的业务端点，且该端点对 ADMIN 403。</li>
 * </ol>
 *
 * <p>这两条都是「配错了不会报错、只会安静地放开」的类型，所以用真实请求各打一遍。</p>
 *
 * <p>数据库改动由测试事务回滚；上传产生的磁盘文件在 {@link #deleteCreatedFiles()} 里删掉，
 * 不给开发库留垃圾。</p>
 *
 * @author 银龄伴诊团队
 * @since ADR-0027 · 诊后清单
 */
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
@DisplayName("诊后检查报告附件：专属上传 / 受控读取 / 直连被拦")
class AftercareAttachmentEndpointTest {

    private static final String AUTH = "Authorization";

    /** 靶子订单 1025：COMPLETED，家属 125 / 老人档案 425（用户 225）/ 陪诊员 301 */
    private static final long ORDER_ID = 1025L;
    private static final long FAMILY_OWNER = 125L;
    private static final long FAMILY_OTHER = 101L;
    private static final long COMPANION_OWNER = 301L;
    private static final long ELDER_USER = 225L;
    private static final long ADMIN_ID = 1L;

    /** 最小合法 PNG（16 字节，够 12 字节判型窗口） */
    private static final byte[] PNG_BYTES = {
            (byte) 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A,
            0x00, 0x00, 0x00, 0x00, 0x49, 0x45, 0x4E, 0x44
    };

    /** 最小合法 mp4 头（offset 4 起为 ftyp）—— 诊后附件不收视频 */
    private static final byte[] MP4_BYTES = {
            0x00, 0x00, 0x00, 0x18, 'f', 't', 'y', 'p', 'i', 's', 'o', 'm',
            0x00, 0x00, 0x02, 0x00
    };

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JwtTokenProvider tokenProvider;
    @Autowired
    private TokenStore tokenStore;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${nianglin.file.upload-dir:./uploads}")
    private String uploadDir;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final List<String> createdFiles = new ArrayList<>();
    private long reportId;

    @BeforeEach
    void prepare() throws Exception {
        clearAftercareOfTargetOrder();
        mockMvc.perform(post("/api/aftercare/order/{orderId}", ORDER_ID)
                        .header(AUTH, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(jsonPath("$.code").value(200));
        MvcResult result = mockMvc.perform(post("/api/aftercare/order/{orderId}/report", ORDER_ID)
                        .header(AUTH, bearer(FAMILY_OWNER, RoleConstants.FAMILY))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"itemName\":\"血常规\"}"))
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        reportId = objectMapper.readTree(result.getResponse().getContentAsString())
                .path("data").path("id").asLong();
        assertTrue(reportId > 0, "前置：检查报告条目必须建出来");
    }

    @AfterEach
    void deleteCreatedFiles() throws Exception {
        for (String relative : createdFiles) {
            Files.deleteIfExists(Paths.get(uploadDir).resolve(relative));
        }
        createdFiles.clear();
    }

    /* ================================================================== */

    @Test
    @DisplayName("上传后经受控端点可读：家属 / 陪诊员 / 老人都拿得到原字节，且带 nosniff")
    void involvedPartiesShouldReadAttachment() throws Exception {
        String fileId = uploadPng().path("fileId").asText();

        for (String role : new String[]{RoleConstants.FAMILY, RoleConstants.COMPANION, RoleConstants.ELDER}) {
            MvcResult read = mockMvc.perform(get("/api/aftercare/report/{id}/attachment/{fileId}", reportId, fileId)
                            .header(AUTH, bearer(userIdOf(role), role)))
                    .andExpect(status().isOk())
                    .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                    .andReturn();
            assertArrayEquals(PNG_BYTES, read.getResponse().getContentAsByteArray(),
                    role + " 读到的字节必须与上传一致");
        }
    }

    @Test
    @DisplayName("安全关键 · /uploads/** 直连报告附件 → 403（漏了这条，ADMIN 不可见形同虚设）")
    void directUploadUrlShouldBe403() throws Exception {
        String url = uploadPng().path("url").asText();

        mockMvc.perform(get(url))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("读附件 · ADMIN → 403")
    void adminShouldNotReadAttachment() throws Exception {
        String fileId = uploadPng().path("fileId").asText();

        mockMvc.perform(get("/api/aftercare/report/{id}/attachment/{fileId}", reportId, fileId)
                        .header(AUTH, bearer(ADMIN_ID, RoleConstants.ADMIN)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("读附件 · 另一个家属 → 13004")
    void otherFamilyShouldNotReadAttachment() throws Exception {
        String fileId = uploadPng().path("fileId").asText();

        mockMvc.perform(get("/api/aftercare/report/{id}/attachment/{fileId}", reportId, fileId)
                        .header(AUTH, bearer(FAMILY_OTHER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    @Test
    @DisplayName("读附件 · fileId 不属于该条目 → 13007")
    void foreignFileIdShouldBe13007() throws Exception {
        uploadPng();

        mockMvc.perform(get("/api/aftercare/report/{id}/attachment/{fileId}", reportId, "f_not_mine")
                        .header(AUTH, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode()));
    }

    @Test
    @DisplayName("上传 · mp4 → 13007（按文件头判型，不信任 Content-Type）")
    void mp4ShouldBeRejected() throws Exception {
        mockMvc.perform(multipart("/api/aftercare/report/{id}/attachment", reportId)
                        .file(new MockMultipartFile("file", "a.mp4", "video/mp4", MP4_BYTES))
                        .header(AUTH, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode()));
    }

    @Test
    @DisplayName("上传 · 第 4 个 → 13007（每条报告最多 3 个）")
    void fourthAttachmentShouldBeRejected() throws Exception {
        uploadPng();
        uploadPng();
        uploadPng();

        mockMvc.perform(multipart("/api/aftercare/report/{id}/attachment", reportId)
                        .file(new MockMultipartFile("file", "4.png", "image/png", PNG_BYTES))
                        .header(AUTH, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_ATTACHMENT_ILLEGAL.getCode()));
    }

    @Test
    @DisplayName("上传 · 老人本人 → 403 只读")
    void elderShouldNotUpload() throws Exception {
        mockMvc.perform(multipart("/api/aftercare/report/{id}/attachment", reportId)
                        .file(new MockMultipartFile("file", "a.png", "image/png", PNG_BYTES))
                        .header(AUTH, bearer(ELDER_USER, RoleConstants.ELDER)))
                .andExpect(status().isForbidden());
    }

    @Test
    @DisplayName("上传 · 另一个家属 → 13004")
    void otherFamilyShouldNotUpload() throws Exception {
        mockMvc.perform(multipart("/api/aftercare/report/{id}/attachment", reportId)
                        .file(new MockMultipartFile("file", "a.png", "image/png", PNG_BYTES))
                        .header(AUTH, bearer(FAMILY_OTHER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.AFTERCARE_NO_PERMISSION.getCode()));
    }

    @Test
    @DisplayName("通用上传端点不收 AFTERCARE_REPORT（专属入口是唯一入口）")
    void genericUploadShouldRejectAftercareBizType() throws Exception {
        mockMvc.perform(multipart("/api/file/upload")
                        .file(new MockMultipartFile("file", "a.png", "image/png", PNG_BYTES))
                        .param("bizType", "AFTERCARE_REPORT")
                        .header(AUTH, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(ResultCode.PARAM_ERROR.getCode()));
    }

    /* ================================================================== */

    /** 上传一个 PNG，返回响应的 data 节点，并把落盘文件记下来待清理 */
    private JsonNode uploadPng() throws Exception {
        MvcResult result = mockMvc.perform(multipart("/api/aftercare/report/{id}/attachment", reportId)
                        .file(new MockMultipartFile("file", "report.png", "image/png", PNG_BYTES))
                        .header(AUTH, bearer(FAMILY_OWNER, RoleConstants.FAMILY)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value(200))
                .andReturn();
        JsonNode data = objectMapper.readTree(result.getResponse().getContentAsString()).path("data");
        String url = data.path("url").asText();
        assertTrue(url.startsWith("/uploads/"), "上传响应必须给出 /uploads/ 形状的标识 URL");
        createdFiles.add(url.substring("/uploads/".length()));
        return data;
    }

    /**
     * 把靶子订单恢复成「没有诊后清单」。
     *
     * <p>用物理删除：容器表唯一键不带 deleted，逻辑删除的行仍会挡住重新创建。
     * 整个方法跑在测试事务里，结束自动回滚。</p>
     */
    private void clearAftercareOfTargetOrder() {
        jdbcTemplate.update("DELETE FROM aftercare_report WHERE order_id = ?", ORDER_ID);
        jdbcTemplate.update("DELETE FROM aftercare_advice WHERE order_id = ?", ORDER_ID);
        jdbcTemplate.update("DELETE FROM aftercare_followup WHERE order_id = ?", ORDER_ID);
        jdbcTemplate.update("DELETE FROM aftercare_checklist WHERE order_id = ?", ORDER_ID);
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
        return TestTokens.bearer(tokenProvider, tokenStore, userId, role, "aftercare-att");
    }
}

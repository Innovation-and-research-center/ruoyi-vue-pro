package cn.iocoder.yudao.module.bpm.service.process;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.bpm.controller.admin.historyworkflow.HistoryWorkflowController;
import cn.iocoder.yudao.module.bpm.framework.print.BpmProcessPrintDataFactory;
import cn.iocoder.yudao.module.bpm.framework.print.BpmProcessPrintDataHandler;
import cn.iocoder.yudao.module.bpm.service.historyworkflow.HistoryWorkflowService;
import cn.iocoder.yudao.module.infra.api.file.FileApi;
import com.aspose.words.Cell;
import com.aspose.words.Document;
import com.aspose.words.HeightRule;
import com.aspose.words.Node;
import com.aspose.words.NodeType;
import com.aspose.words.RowFormat;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class HistoryWorkflowWordTest {

    private final BpmProcessWordServiceImpl service = new BpmProcessWordServiceImpl();
    private final BpmProcessPrintDataFactory handlers = mock(BpmProcessPrintDataFactory.class);

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "processPrintDataFactory", handlers);
    }

    @Test
    void receivePrintKeepsHistoricalOpinionsInTheirOriginalColumns() throws Exception {
        Map<String, Object> form = new HashMap<>();
        form.put("subject", "合成收文标题");
        form.put("receiveTime", LocalDateTime.of(2025, 7, 2, 9, 0));
        businessHandler("receice_doc_v2_copy_copy", form);
        Document doc = generate("receive_doc", Arrays.asList(
                comment("FUGLE", "历史局长批示", "测试甲", "2025-07-03 08:30:00"),
                comment("DealInfo", "历史分管领导意见", "测试乙", "2025-07-04 09:00:00"),
                comment("DealInfo", "历史第二位分管意见", "测试丙", "2025-07-05 11:00:00"),
                comment("Comment", "", "空意见签名", null)));

        assertTrue(doc.getText().contains("合成收文标题"));
        assertTrue(doc.getText().contains("2025年07月02日"));
        assertBookmarkCellContains(doc, "批示意见", "历史局长批示");
        assertTrue(doc.getText().contains("测试甲"));
        assertTrue(doc.getText().contains("2025年07月03日"));
        assertSignedRow(doc, "历史分管领导意见", "测试乙", "2025年07月04日");
        assertSignedRow(doc, "历史第二位分管意见", "测试丙", "2025年07月05日");
        assertFalse(doc.getText().contains("空意见签名"));
    }

    @Test
    void receiveTitleCanGrowBeyondTheOriginalTemplateHeight() throws Exception {
        String subject = "关于开展年度综合业务系统收文阅办单打印测试并做好多部门协同审核、"
                + "业务资料归档和意见反馈工作的通知（含工作时间安排和具体实施细则）";
        businessHandler("receice_doc_v2_copy_copy", Collections.singletonMap("subject", subject));
        Cell title = bookmarkCell(generate("receive_doc", Collections.emptyList()), "bt");
        RowFormat row = title.getParentRow().getRowFormat();

        assertTrue(title.getText().contains(subject));
        assertTrue(title.getCellFormat().getWrapText());
        assertFalse(title.getParentRow().getParentTable().getAllowAutoFit());
        assertEquals(HeightRule.AT_LEAST, row.getHeightRule());
        try (InputStream input = getClass().getResourceAsStream("/templates/YW收文.docx")) {
            Cell original = bookmarkCell(new Document(input), "bt");
            double printHeight = row.getHeight() + title.getCellFormat().getBorders().getTop().getLineWidth();
            assertEquals(original.getParentRow().getRowFormat().getHeight(), printHeight, 0.01);
        }
    }

    @Test
    void leavePrintUsesArchivedApplicantAndDepartment() throws Exception {
        Map<String, Object> form = new HashMap<>();
        form.put("sjReason", "合成请假事由");
        form.put("applyDeptName", "历史申请科室");
        businessHandler("oa_leave", form);
        Document doc = generate("leave", Collections.singletonList(
                comment("unitOpinion", "同意历史请假", "测试丁", "2025-07-06 10:00:00")));

        assertTrue(doc.getText().contains("合成请假事由"));
        assertTrue(doc.getText().contains("历史发起人"));
        assertTrue(doc.getText().contains("历史申请科室"));
        assertTrue(doc.getText().contains("同意历史请假"));
        assertTrue(doc.getText().contains("测试丁"));
        assertTrue(doc.getText().contains("2025年07月06日"));
    }

    @Test
    void outingPrintKeepsDestinationAndArchivedDepartment() throws Exception {
        Map<String, Object> form = new HashMap<>();
        form.put("endPlace", "合成目的地");
        form.put("userName", "历史公出人");
        form.put("deptment", "公出申请科室");
        businessHandler("oa_out", form);
        Document doc = generate("time_explain", Arrays.asList(
                comment("juzDirectorIdea", "同意历史公出", "测试戊", "2025-07-07 13:00:00"),
                comment("JUB_DIRECTOR", "公出补充说明", "测试辛", "2025-07-04 08:00:00")));

        assertTrue(doc.getText().contains("合成目的地"));
        assertTrue(doc.getText().contains("历史公出人"));
        assertTrue(doc.getText().contains("公出申请科室"));
        assertBookmarkCellContains(doc, "zyld_idea", "同意历史公出");
        assertBookmarkCellContains(doc, "zyld_user", "测试戊");
        assertBookmarkCellContains(doc, "zyld_date", "2025年07月07日");
        assertFalse(doc.getText().contains("办公室意见"));
        assertFalse(doc.getText().contains("公出补充说明"));
        assertFalse(doc.getText().contains("测试辛"));
        assertFalse(doc.getText().contains("2025年07月04日"));
    }

    @Test
    void conferencePrintUsesBusinessTitleAndKeepsBothLeadSignatures() throws Exception {
        Map<String, Object> form = new HashMap<>();
        form.put("title", "合成会议标题");
        form.put("startDate", LocalDateTime.of(2025, 7, 9, 14, 30));
        businessHandler("conference_report", form);
        Document doc = generate("confflow", Arrays.asList(
                comment("fgld", "第一条会议意见", "测试己", "2025-07-07 10:00:00"),
                comment("FUGLE", "第二条会议意见", "测试庚", "2025-07-08 10:00:00"),
                comment("Comment", "会议阅办情况", "测试壬", "2025-07-10 10:00:00")));

        assertTrue(doc.getText().contains("合成会议标题"));
        assertTrue(doc.getText().contains("2025年07月09日 14:30"));
        assertSignedRow(doc, "第一条会议意见", "测试己", "2025年07月07日");
        assertSignedRow(doc, "第二条会议意见", "测试庚", "2025年07月08日");
        assertFalse(doc.getText().contains("阅办者"));
        assertFalse(doc.getText().contains("会议阅办情况"));
        assertFalse(doc.getText().contains("测试壬"));
        assertFalse(doc.getText().contains("2025年07月10日"));
    }

    @Test
    void missingBusinessAndUnsupportedTypesDoNotGenerateDocuments() {
        Map<String, Object> missing = detail("leave", Collections.emptyList());
        missing.remove("business");
        assertThrows(ServiceException.class, () -> service.generateHistoryWord(missing));
        assertThrows(ServiceException.class, () -> service.generateHistoryWord(detail("xzfy", Collections.emptyList())));
        businessHandler("oa_leave", null);
        assertThrows(ServiceException.class, () -> service.generateHistoryWord(detail("leave", Collections.emptyList())));
    }

    @Test
    void printEndpointChecksInstanceBeforePublishingTheDocument() throws Exception {
        HistoryWorkflowController controller = new HistoryWorkflowController();
        HistoryWorkflowService history = mock(HistoryWorkflowService.class);
        BpmProcessWordService word = mock(BpmProcessWordService.class);
        FileApi files = mock(FileApi.class);
        ReflectionTestUtils.setField(controller, "historyWorkflowService", history);
        ReflectionTestUtils.setField(controller, "processWordService", word);
        ReflectionTestUtils.setField(controller, "fileApi", files);
        Map<String, Object> selected = detail("leave", Collections.emptyList());
        when(history.getHistoryWorkflowDetail("900", "test-project")).thenReturn(selected);
        assertThrows(ServiceException.class, () -> controller.getPrintWordFile("900", "test-project"));
        verifyNoInteractions(word, files);

        byte[] bytes = {1, 2, 3};
        String url = "https://files.example.test/history/document.docx";
        when(history.getHistoryWorkflowDetail("901", "test-project")).thenReturn(selected);
        when(word.generateHistoryWord(selected)).thenReturn(bytes);
        when(files.createFile(same(bytes), endsWith(".docx"), eq("bpm/history-workflow"),
                eq("application/vnd.openxmlformats-officedocument.wordprocessingml.document"))).thenReturn(url);
        assertEquals(url, controller.getPrintWordFile("901", "test-project").getCheckedData());
    }

    @Test
    void downloadUsesTheSameTemplateAndValidatesTheSelectedInstanceWithoutUploading() throws Exception {
        HistoryWorkflowController controller = new HistoryWorkflowController();
        HistoryWorkflowService history = mock(HistoryWorkflowService.class);
        FileApi files = mock(FileApi.class);
        ReflectionTestUtils.setField(controller, "historyWorkflowService", history);
        ReflectionTestUtils.setField(controller, "processWordService", service);
        ReflectionTestUtils.setField(controller, "fileApi", files);
        Map<String, Object> selected = detail("receive_doc", Collections.singletonList(
                comment("FUGLE", "下载审批意见", "测试甲", "2025-07-03 08:30:00")));
        when(history.getHistoryWorkflowDetail(nullable(String.class), eq("test-project"))).thenReturn(selected);
        businessHandler("receice_doc_v2_copy_copy", Collections.singletonMap("subject", "下载收文标题"));

        MockHttpServletResponse response = new MockHttpServletResponse();
        assertThrows(ServiceException.class, () -> controller.downloadPrintWord("900", "test-project", response));
        assertEquals(0, response.getContentAsByteArray().length);
        verifyNoInteractions(handlers);

        controller.downloadPrintWord(null, "test-project", response);
        assertEquals("application/vnd.openxmlformats-officedocument.wordprocessingml.document", response.getContentType());
        assertTrue(response.getHeader("Content-Disposition").startsWith("attachment; filename*=UTF-8''"));
        Document document = new Document(new ByteArrayInputStream(response.getContentAsByteArray()));
        assertBookmarkCellContains(document, "bt", "下载收文标题");
        assertBookmarkCellContains(document, "批示意见", "下载审批意见");
        verifyNoInteractions(files);
    }

    private void businessHandler(String templateKey, Map<String, Object> fields) {
        BpmProcessPrintDataHandler handler = mock(BpmProcessPrintDataHandler.class);
        when(handlers.getHandler(templateKey)).thenReturn(handler);
        when(handler.getPrintData("901", "701")).thenReturn(fields);
    }

    private static Map<String, Object> detail(String type, List<Map<String, Object>> comments) {
        Map<String, Object> process = new HashMap<>();
        process.put("proinstId", "901");
        process.put("projectId", "test-project");
        process.put("startUserName", "历史发起人");
        Map<String, Object> business = new HashMap<>();
        business.put("type", type);
        business.put("id", 701L);
        Map<String, Object> detail = new HashMap<>();
        detail.put("processInstance", process);
        detail.put("business", business);
        detail.put("comments", comments);
        return detail;
    }

    private Document generate(String type, List<Map<String, Object>> comments) throws Exception {
        byte[] bytes = service.generateHistoryWord(detail(type, comments));
        assertEquals('P', bytes[0]);
        assertEquals('K', bytes[1]);
        return new Document(new ByteArrayInputStream(bytes));
    }

    private static Map<String, Object> comment(String column, String content, String user, String date) {
        Map<String, Object> comment = new HashMap<>();
        comment.put("formMultiRecordName", column);
        comment.put("commentDetail", content);
        comment.put("userName", user);
        comment.put("commentDate", date);
        return comment;
    }

    private static void assertBookmarkCellContains(Document doc, String bookmarkName, String value) throws Exception {
        assertTrue(bookmarkCell(doc, bookmarkName).getText().contains(value), bookmarkName);
    }

    private static Cell bookmarkCell(Document doc, String bookmarkName) throws Exception {
        return (Cell) doc.getRange().getBookmarks().get(bookmarkName).getBookmarkStart().getAncestor(NodeType.CELL);
    }

    private static void assertSignedRow(Document doc, String content, String signer, String date) throws Exception {
        for (Node row : (Iterable<Node>) doc.getChildNodes(NodeType.ROW, true)) {
            String text = row.getText();
            if (text.contains(content)) {
                assertTrue(text.contains(signer));
                assertTrue(text.contains(date));
                return;
            }
        }
        fail("打印件缺少意见行 " + content);
    }
}

package cn.iocoder.yudao.module.bpm.job;

import cn.iocoder.yudao.module.bpm.controller.admin.receivedoc.vo.ReceiveDocSaveReqVO;
import cn.iocoder.yudao.module.bpm.service.receivedoc.ReceiveDocService;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ReceiveDocNumberingTest {

    @Test
    void usesReceiptYearAcrossMidnightAndKeepsOriginalDocumentDetails() {
        ReceiveDocService service = mock(ReceiveDocService.class);
        when(service.generateDocumentSequence("7", "2026")).thenReturn(10000L);
        when(service.generateDocumentSequence("7", "2027")).thenReturn(1L);
        LocalDateTime yearEnd = LocalDateTime.of(2026, 12, 31, 23, 59, 59);
        LocalDateTime newYear = yearEnd.plusSeconds(1);

        ReceiveDocSaveReqVO last = new ReceiveDocSaveReqVO();
        last.setDocClass("7");
        ReceiveDocNumbering.assign(last, yearEnd, service);
        assertEquals("2026-7-10000", last.getReceiveDocNumber());

        ReceiveDocSaveReqVO first = new ReceiveDocSaveReqVO();
        first.setDocClass("7");
        first.setSendTime(yearEnd);
        first.setSendDocNumber("通知[2026]");
        ReceiveDocNumbering.assign(first, newYear, service);

        assertEquals(newYear, first.getReceiveTime());
        assertEquals("2027", first.getYear());
        assertEquals(1L, first.getDocSequence());
        assertEquals("2027-7-0001", first.getReceiveDocNumber());
        assertEquals(yearEnd, first.getSendTime());
        assertEquals("通知[2026]", first.getSendDocNumber());
    }
}

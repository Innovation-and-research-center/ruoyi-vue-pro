package cn.iocoder.yudao.module.bpm.job;

import cn.iocoder.yudao.module.bpm.controller.admin.receivedoc.vo.ReceiveDocSaveReqVO;
import cn.iocoder.yudao.module.bpm.service.receivedoc.ReceiveDocService;

import java.time.LocalDateTime;

final class ReceiveDocNumbering {

    private ReceiveDocNumbering() {
    }

    // 跨年接收时，取号、编号前缀和入库年份都以本局收文时间为准。
    static void assign(ReceiveDocSaveReqVO doc, LocalDateTime receiveTime, ReceiveDocService service) {
        String year = String.valueOf(receiveTime.getYear());
        String docClass = doc.getDocClass();
        Long sequence = service.generateDocumentSequence(docClass, year);
        doc.setReceiveTime(receiveTime);
        doc.setYear(year);
        doc.setDocSequence(sequence);
        doc.setReceiveDocNumber(String.format("%s-%s-%04d", year, docClass, sequence));
    }
}

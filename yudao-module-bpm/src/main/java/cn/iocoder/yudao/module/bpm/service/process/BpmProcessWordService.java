package cn.iocoder.yudao.module.bpm.service.process;

import java.util.Map;

public interface BpmProcessWordService {

    /**
     * 根据流程实例 ID 生成阅办单 Word 文档
     *
     * @param processInstanceId 流程实例编号
     * @return Word 文档字节数组
     */
    byte[] generateWord(String processInstanceId) throws Exception;

    /** 使用已查明来源的旧系统流程详情生成同版阅办单。 */
    byte[] generateHistoryWord(Map<String, Object> detail) throws Exception;

    /**
     * 根据流程实例 ID 生成阅办单 HTML（用于前端预览/编辑/打印）
     *
     * @param processInstanceId 流程实例编号
     * @return HTML 字符串
     */
    String generateHtml(String processInstanceId) throws Exception;
}

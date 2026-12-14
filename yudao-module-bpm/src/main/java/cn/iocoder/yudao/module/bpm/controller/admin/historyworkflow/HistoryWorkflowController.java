package cn.iocoder.yudao.module.bpm.controller.admin.historyworkflow;

import cn.iocoder.yudao.framework.common.pojo.CommonResult;
import cn.iocoder.yudao.module.bpm.service.historyworkflow.HistoryWorkflowService;
import cn.iocoder.yudao.module.bpm.service.process.BpmProcessWordService;
import cn.iocoder.yudao.module.infra.api.file.FileApi;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import javax.annotation.Resource;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.invalidParamException;
import static cn.iocoder.yudao.framework.common.pojo.CommonResult.success;
import static cn.iocoder.yudao.module.bpm.enums.ErrorCodeConstants.PROCESS_INSTANCE_NOT_EXISTS;
import static org.springframework.util.StringUtils.hasText;

@Tag(name = "管理后台 - 历史流程")
@RestController
@RequestMapping("/bpm/history-workflow")
@Validated
public class HistoryWorkflowController {

    @Resource
    private HistoryWorkflowService historyWorkflowService;
    @Resource
    private BpmProcessWordService processWordService;
    @Resource
    private FileApi fileApi;

    @GetMapping("/detail")
    @Operation(summary = "获得历史流程详情")
    public CommonResult<Map<String, Object>> getHistoryWorkflowDetail(
            @RequestParam(value = "processInstanceId", required = false) String processInstanceId,
            @RequestParam(value = "projectId", required = false) String projectId) {
        return success(historyWorkflowService.getHistoryWorkflowDetail(processInstanceId, projectId));
    }

    @GetMapping("/get-print-word-file")
    @Operation(summary = "生成历史办理单 Word 文件，供 OnlyOffice 打开")
    public CommonResult<String> getPrintWordFile(
            @RequestParam(value = "processInstanceId", required = false) String processInstanceId,
            @RequestParam(value = "projectId", required = false) String projectId) throws Exception {
        if (!hasText(processInstanceId) && !hasText(projectId)) {
            throw invalidParamException("请提供历史流程实例编号或项目编号");
        }
        Map<String, Object> detail = historyWorkflowService.getHistoryWorkflowDetail(processInstanceId, projectId);
        if (detail == null) {
            throw exception(PROCESS_INSTANCE_NOT_EXISTS);
        }
        // 历史详情优先按项目取最近实例。两项都传时，确保生成的是用户刚打开的那一份。
        Map<?, ?> instance = (Map<?, ?>) detail.get("processInstance");
        if (hasText(processInstanceId) && hasText(projectId)
                && !processInstanceId.equals(Objects.toString(instance.get("proinstId"), null))) {
            throw invalidParamException("历史流程实例与项目不匹配，请刷新详情后重试");
        }
        byte[] document = processWordService.generateHistoryWord(detail);
        return success(fileApi.createFile(document, "历史办理单_" + UUID.randomUUID() + ".docx",
                "bpm/history-workflow", "application/vnd.openxmlformats-officedocument.wordprocessingml.document"));
    }

}

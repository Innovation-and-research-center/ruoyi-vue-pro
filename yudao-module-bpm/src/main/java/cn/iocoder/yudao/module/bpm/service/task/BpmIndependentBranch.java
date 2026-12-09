package cn.iocoder.yudao.module.bpm.service.task;

import cn.iocoder.yudao.module.bpm.framework.flowable.core.enums.BpmnVariableConstants;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.*;
import org.flowable.bpmn.model.*;
import org.flowable.engine.RuntimeService;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.flowable.engine.impl.persistence.entity.ExecutionEntityManager;
import org.flowable.engine.impl.util.CommandContextUtil;
import java.util.*;
import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.module.bpm.enums.ErrorCodeConstants.TASK_APPEND_INVALID;

final class BpmIndependentBranch {
    static final List<String> CONTEXT_KEYS = Collections.unmodifiableList(Arrays.asList(
            "RETURN_BRANCH_CONTEXT", "RETURNABLE_TASK_PATH", BpmTaskReturnService.SCOPE, BpmTaskReturnService.RETAINED_ROOTS));

    static void create(RuntimeService runtimeService, ExecutionEntity process, BpmnModel model, UserTask node,
                       Set<Long> requested, Map<String, Map<String, Object>> sources, Boolean sendSms, boolean immediate) {
        if (sources.isEmpty()) throw exception(TASK_APPEND_INVALID, "独立分支缺少来源");
        Map<String, Object> merged = null;
        for (Map<String, Object> variables : sources.values()) {
            Map<String, Object> snapshot = new LinkedHashMap<>();
            for (String key : CONTEXT_KEYS) {
                Object value = variables.get(key);
                if (value != null) snapshot.put(key, value);
            }
            if (merged != null && !merged.equals(snapshot))
                throw exception(TASK_APPEND_INVALID, "来源退回上下文不一致");
            merged = snapshot;
        }
        ExecutionEntityManager manager = CommandContextUtil.getExecutionEntityManager();
        ExecutionEntity branch = manager.createChildExecution(process);
        branch.setActive(false); branch.setScope(false);
        // Flowable 包容网关会检查每个执行流的 activityId。隔离容器停在结束节点，
        // 不能留空，也不能伪装成仍可到达汇合点的原节点；实际办理路径由其子执行流承担。
        org.flowable.bpmn.model.EndEvent end = BpmnModelUtils.getEndEvent(model);
        if (end == null) throw exception(TASK_APPEND_INVALID, "模型缺少结束节点，无法创建独立追加分支");
        branch.setCurrentFlowElement(end);
        branch.setVariableLocal(BpmDispatchSources.BRANCH, true);
        branch.setVariablesLocal(merged);
        if (immediate) branch.setVariableLocal("bpm_dispatch_immediate_" + node.getId(), true);
        branch.setVariableLocal(BpmnVariableConstants.PROCESS_INSTANCE_VARIABLE_LAST_NODE_SELECT_ASSIGNEES, new LinkedHashMap<>());
        branch.setVariableLocal(BpmnVariableConstants.PROCESS_INSTANCE_VARIABLE_LAST_UPDATE_TIME, new LinkedHashMap<>());
        // 仅遮蔽人工路由变量，不拷贝旧任务的业务表单、返回路径、短信或会签计数。
        java.util.regex.Pattern routeKey = java.util.regex.Pattern.compile("\\b(?:select_node_\\d+|next_node\\d+)\\b");
        for (org.flowable.bpmn.model.SequenceFlow flow : model.getMainProcess().findFlowElementsOfType(org.flowable.bpmn.model.SequenceFlow.class, true)) {
            if (flow.getConditionExpression() == null) continue;
            java.util.regex.Matcher matcher = routeKey.matcher(flow.getConditionExpression());
            while (matcher.find()) branch.setVariableLocal(matcher.group(), null);
        }
        if (requested != null) {
            branch.setVariableLocal(BpmDispatchSources.NEW_MEMBERS, Collections.singletonMap(node.getId(), requested));
            BpmTaskSmsPolicy.prepare(runtimeService, branch.getId(), Collections.singletonMap(node.getId(), requested), sendSms);
        }
        BpmTaskSmsPolicy.prepareDefault(runtimeService, branch.getId(), node.getId(), sendSms);
        for (String sourceId : sources.keySet()) {
            if (immediate && Boolean.TRUE.equals(sendSms) && BpmnModelUtils.sharesManualMembers(model, node)) {
                BpmTaskSmsPolicy.requestSharedReminder(runtimeService, branch.getId(), node.getId(), sourceId);
            }
            BpmDispatchSources.prepareDefault(runtimeService, branch.getId(), sourceId, node.getId());
            if (requested != null) {
                BpmDispatchSources.prepare(runtimeService, branch.getId(), sourceId, Collections.singletonMap(node.getId(), requested));
            }
        }
        ExecutionEntity entry = manager.createChildExecution(branch);
        entry.setCurrentFlowElement(node);
        CommandContextUtil.getAgenda().planContinueProcessOperation(entry);
    }
}

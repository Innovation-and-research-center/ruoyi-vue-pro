package cn.iocoder.yudao.module.bpm.framework.flowable.core.behavior;

import cn.iocoder.yudao.module.bpm.service.message.BpmMessageService;
import cn.hutool.core.collection.CollUtil;
import cn.iocoder.yudao.framework.common.util.collection.SetUtils;
import cn.iocoder.yudao.module.bpm.enums.definition.BpmChildProcessMultiInstanceSourceTypeEnum;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.candidate.BpmTaskCandidateInvoker;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmRegisterTaskUtils;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmTaskSmsPolicy;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmDispatchSources;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmnModelUtils;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.FlowableUtils;
import lombok.Setter;
import org.flowable.bpmn.model.*;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.impl.bpmn.behavior.AbstractBpmnActivityBehavior;
import org.flowable.engine.impl.bpmn.behavior.SequentialMultiInstanceBehavior;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.flowable.engine.impl.util.ProcessDefinitionUtil;
import org.flowable.engine.impl.util.CommandContextUtil;
import cn.iocoder.yudao.module.bpm.service.task.BpmIndependentDispatchService;

import java.util.List;
import java.util.Set;

/**
 * 自定义的【串行】的【多个】流程任务的 assignee 负责人的分配
 *
 * 本质上，实现和 {@link BpmParallelMultiInstanceBehavior} 一样，只是继承的类不一样
 *
 * @author 芋道源码
 */
@Setter
public class BpmSequentialMultiInstanceBehavior extends SequentialMultiInstanceBehavior {

    private BpmTaskCandidateInvoker taskCandidateInvoker;
    private BpmMessageService messageService;

    public BpmSequentialMultiInstanceBehavior(Activity activity, AbstractBpmnActivityBehavior innerActivityBehavior) {
        super(activity, innerActivityBehavior);
    }

    /**
     * 逻辑和 {@link BpmParallelMultiInstanceBehavior#resolveNrOfInstances(DelegateExecution)} 类似
     *
     * 差异的点：是在【第二步】的时候，需要返回 LinkedHashSet 集合！因为它需要有序！
     */
    @Override
    protected int resolveNrOfInstances(DelegateExecution execution) {
        // 情况一：UserTask 节点
        if (execution.getCurrentFlowElement() instanceof UserTask) {
            // 第一步，设置 collectionVariable 和 CollectionVariable
            // 从  execution.getVariable() 读取所有任务处理人的 key
            super.collectionExpression = null; // collectionExpression 和 collectionVariable 是互斥的
            super.collectionVariable = FlowableUtils.formatExecutionCollectionVariable(execution.getCurrentActivityId());
            // 从 execution.getVariable() 读取当前所有任务处理的人的 key
            super.collectionElementVariable = FlowableUtils.formatExecutionCollectionElementVariable(execution.getCurrentActivityId());

            if (BpmRegisterTaskUtils.isRegisterTask(execution)) {
                // 登记仍只生成一份共享候选任务，但串行行为执行前必须能解析集合。
                // 实际候选人由 BpmUserTaskActivityBehavior 计算，此处仅提供一个实例占位。
                execution.setVariableLocal(super.collectionVariable, SetUtils.asSet((Long) null));
                return 1;
            }

            // 第二步，获取任务的所有处理人
            // 不使用 execution.getVariable 原因：目前依次审批任务回退后 collectionVariable 变量没有清理， 如果重新进入该任务不会重新分配审批人
            @SuppressWarnings("unchecked")
            Set<Long> assigneeUserIds = BpmDispatchSources.takeNewMembers(execution);
            boolean delayed = execution.isMultiInstanceRoot() && BpmnModelUtils.independentDelayedTargets(
                    ProcessDefinitionUtil.getBpmnModel(execution.getProcessDefinitionId())).contains(activity.getId());
            if (delayed) {
                Set<Long> active = BpmIndependentDispatchService.activeRoundMembers((ExecutionEntity) execution);
                if (!active.isEmpty()) assigneeUserIds = active;
            }
            if (assigneeUserIds == null) {
                assigneeUserIds = (Set<Long>) execution.getVariableLocal(super.collectionVariable, Set.class);
            }
            if (assigneeUserIds == null) {
                assigneeUserIds = taskCandidateInvoker.calculateUsersByTask(execution);
                if (CollUtil.isEmpty(assigneeUserIds)) {
                    // 特殊：如果没有处理人的情况下，至少有一个 null 空元素，避免自动通过！
                    // 这样，保证在 BpmUserTaskActivityBehavior 至少创建出一个 Task 任务
                    // 用途：1）审批人为空时；2）审批类型为自动通过、自动拒绝时
                    assigneeUserIds = SetUtils.asSet((Long) null);
                }
                execution.setVariableLocal(super.collectionVariable, assigneeUserIds);
            }
            execution.setVariableLocal(super.collectionVariable, assigneeUserIds);
            return BpmIndependentDispatchService.captureMembers(execution, assigneeUserIds, delayed, super.collectionVariable, messageService);
        }

        // 情况二：CallActivity 节点
        if (execution.getCurrentFlowElement() instanceof CallActivity) {
            FlowElement flowElement = execution.getCurrentFlowElement();
            Integer sourceType = BpmnModelUtils.parseMultiInstanceSourceType(flowElement);
            if (sourceType.equals(BpmChildProcessMultiInstanceSourceTypeEnum.NUMBER_FORM.getType())) {
                return execution.getVariable(super.collectionExpression.getExpressionText(), Integer.class);
            }
            if (sourceType.equals(BpmChildProcessMultiInstanceSourceTypeEnum.MULTIPLE_FORM.getType())) {
                return execution.getVariable(super.collectionExpression.getExpressionText(), List.class).size();
            }
        }

        return super.resolveNrOfInstances(execution);
    }

    @Override
    protected void executeOriginalBehavior(DelegateExecution execution, ExecutionEntity multiInstanceRootExecution, int loopCounter) {
        // 参见 https://t.zsxq.com/53Meo 情况
        if (execution.getCurrentFlowElement() instanceof CallActivity
            || execution.getCurrentFlowElement() instanceof SubProcess) {
            super.executeOriginalBehavior(execution, multiInstanceRootExecution, loopCounter);
            return;
        }
        // 参见 https://gitee.com/zhijiantianya/yudao-cloud/issues/IC239F
        super.collectionExpression = null;
        super.collectionVariable = FlowableUtils.formatExecutionCollectionVariable(execution.getCurrentActivityId());
        super.collectionElementVariable = FlowableUtils.formatExecutionCollectionElementVariable(execution.getCurrentActivityId());
        super.executeOriginalBehavior(execution, multiInstanceRootExecution, loopCounter);
    }

    @Override
    public boolean completionConditionSatisfied(org.flowable.engine.delegate.DelegateExecution execution) {
        if (Boolean.TRUE.equals(execution.getVariableLocal(BpmIndependentDispatchService.TRACKED))) {
            ((ExecutionEntity) execution).forceUpdate();
            CommandContextUtil.getExecutionEntityManager().findById(execution.getProcessInstanceId()).forceUpdate();
        }
        String pending = cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmInternalDispatch.PENDING;
        if (Boolean.TRUE.equals(execution.getVariableLocal(pending))) {
            execution.removeVariableLocal(pending);
            return false; // 内循环交接本身不能使或签通过、取消刚派出的任务。
        }
        return super.completionConditionSatisfied(execution);
    }

    @Override
    protected void cleanupMiRoot(DelegateExecution execution) {
        ExecutionEntity root = (ExecutionEntity) getMultiInstanceRootExecution(execution);
        if (!Boolean.TRUE.equals(root.getVariableLocal(BpmIndependentDispatchService.SUPPRESSED))) {
            super.cleanupMiRoot(execution);
            return;
        }
        if (hasVariableAggregationDefinitions(execution)) aggregateVariablesOfAllInstances(root);
        BpmIndependentDispatchService.endBranch(execution, root, ProcessDefinitionUtil.getBpmnModel(root.getProcessDefinitionId()), DELETE_REASON_END);
    }

    /** 撤回不计为通过；仅在服务已确认剩余已办满足条件后结束会签。 */
    public void completeAfterWithdrawal(org.flowable.engine.impl.persistence.entity.ExecutionEntity root) {
        org.flowable.engine.impl.util.CommandContextUtil.getActivityInstanceEntityManager().recordActivityEnd(root, null);
        sendCompletedEvent(root);
        cleanupMiRoot(root);
    }

}

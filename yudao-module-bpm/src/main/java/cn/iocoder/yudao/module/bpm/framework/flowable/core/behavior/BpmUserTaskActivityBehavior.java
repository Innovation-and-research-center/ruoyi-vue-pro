package cn.iocoder.yudao.module.bpm.framework.flowable.core.behavior;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.RandomUtil;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.candidate.BpmTaskCandidateInvoker;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmRegisterTaskUtils;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmTaskSmsPolicy;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmDispatchSources;
import lombok.Setter;
import lombok.extern.slf4j.Slf4j;
import org.flowable.bpmn.model.UserTask;
import org.flowable.common.engine.impl.el.ExpressionManager;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.impl.bpmn.behavior.UserTaskActivityBehavior;
import org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.flowable.engine.impl.persistence.entity.ProcessDefinitionEntity;
import org.flowable.engine.impl.util.CommandContextUtil;
import org.flowable.engine.impl.util.TaskHelper;
import org.flowable.engine.interceptor.CreateUserTaskBeforeContext;
import org.flowable.task.service.TaskService;
import org.flowable.task.service.impl.persistence.entity.TaskEntity;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * 自定义的【单个】流程任务的 assignee 负责人的分配
 * 第一步，基于分配规则，计算出分配任务的【单个】候选人。如果找不到，则直接报业务异常，不继续执行后续的流程；
 * 第二步，随机选择一个候选人，则选择作为 assignee 负责人。
 *
 * @author 芋道源码
 */
@Slf4j
public class BpmUserTaskActivityBehavior extends UserTaskActivityBehavior {

    @Setter
    private BpmTaskCandidateInvoker taskCandidateInvoker;

    public BpmUserTaskActivityBehavior(UserTask userTask) {
        super(userTask);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    protected void handleAssignments(TaskService taskService, String assignee, String owner,
        List<String> candidateUsers, List<String> candidateGroups, TaskEntity task, ExpressionManager expressionManager,
        DelegateExecution execution, ProcessEngineConfigurationImpl processEngineConfiguration) {
        if (execution.getCurrentActivityId().equals(execution.getVariable("bpm_dispatch_return_target"))) {
            execution.setVariableLocal(String.format(cn.iocoder.yudao.module.bpm.framework.flowable.core.enums.BpmnVariableConstants.PROCESS_INSTANCE_VARIABLE_RETURN_FLAG, execution.getCurrentActivityId()), true);
        }
        Object returnSources = execution.getVariable("bpm_dispatch_return_sources");
        if (returnSources instanceof java.util.Map) task.setVariableLocal("bpm_dispatch_return_sources", new java.util.LinkedHashMap<>((java.util.Map<?, ?>) returnSources));
        Object retainedRoots = execution.getVariable("bpm_dispatch_return_retained_roots");
        if (retainedRoots instanceof java.util.Map) task.setVariableLocal("bpm_dispatch_return_retained_roots", new java.util.LinkedHashMap<>((java.util.Map<?, ?>) retainedRoots));
        Object returnScope = execution.getVariable("bpm_dispatch_return_scope");
        if (returnScope instanceof java.util.Map) task.setVariableLocal("bpm_dispatch_return_scope", new java.util.LinkedHashMap<>((java.util.Map<?, ?>) returnScope));
        Set<String> restoredSources = BpmDispatchSources.restoredSources(
                execution.getVariable(BpmDispatchSources.RESTORED_FROM), execution.getCurrentActivityId());
        if (!restoredSources.isEmpty()) task.setVariableLocal(BpmDispatchSources.RESTORED_FROM, restoredSources);
        if (BpmRegisterTaskUtils.isRegisterTask(execution)) {
            Set<Long> returnedUsers = BpmDispatchSources.takeNewMembers(execution);
            if (returnedUsers != null && returnedUsers.size() == 1) {
                Long user = returnedUsers.iterator().next();
                task.setVariableLocal(BpmTaskSmsPolicy.TASK_SEND_SMS, BpmTaskSmsPolicy.forMember(execution, user));
                TaskHelper.changeTaskAssignee(task, user.toString());
                cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmRestoredOpinion.capture(execution, task);
                return;
            }

            Set<Long> candidateUserIds = BpmRegisterTaskUtils.calculateCandidateUserIds(execution, taskCandidateInvoker);
            if (CollUtil.isNotEmpty(candidateUserIds)) {
                task.setAssignee(null);
                task.addCandidateUsers(candidateUserIds.stream().map(String::valueOf).collect(Collectors.toList()));
            }
            return;
        }
        // 第一步，获得任务的候选用户
        Long assigneeUserId = calculateTaskCandidateUsers(execution);
        cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmInternalDispatch.capture(execution, task, assigneeUserId);
        // 在分配事件触发前固定到任务，异步通知不再依赖可变的执行流上下文。
        task.setVariableLocal(BpmTaskSmsPolicy.TASK_SEND_SMS, BpmTaskSmsPolicy.forMember(execution, assigneeUserId));
        // 第二步，设置作为负责人
        if (assigneeUserId != null) {
            java.util.Collection<?> origins = BpmDispatchSources.memberOrigins(
                    (org.flowable.engine.impl.persistence.entity.ExecutionEntity) execution,
                    execution.getCurrentActivityId(), assigneeUserId.toString());
            if (origins != null) task.setVariableLocal(BpmDispatchSources.TASK_ORIGINS, new java.util.LinkedHashSet<>(origins));
            TaskHelper.changeTaskAssignee(task, String.valueOf(assigneeUserId));
            cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmRestoredOpinion.capture(execution, task);
        }
    }

    private Long calculateTaskCandidateUsers(DelegateExecution execution) {
        // 情况一，如果是多实例的任务，例如说会签、或签等情况，则从 Variable 中获取。
        // 顺序审批可见 BpmSequentialMultiInstanceBehavior，并发审批可见 BpmSequentialMultiInstanceBehavior
        if (super.multiInstanceActivityBehavior != null) {
            // 动态成员直接执行内部 UserTask 行为，不经过多实例初始化。
            // 部署/缓存重载后行为对象仍可能保留 XML 原变量名，优先读取本任务实际写入的节点专属人员变量。
            String memberVariable = cn.iocoder.yudao.module.bpm.framework.flowable.core.util.FlowableUtils
                    .formatExecutionCollectionElementVariable(execution.getCurrentActivityId());
            if (execution.hasVariableLocal(memberVariable)) {
                return execution.getVariableLocal(memberVariable, Long.class);
            }
            return execution.getVariable(super.multiInstanceActivityBehavior.getCollectionElementVariable(), Long.class);
        }

        // 情况二，如果非多实例的任务，则计算任务处理人
        // 第一步，先计算可处理该任务的处理人们
        Set<Long> candidateUserIds = cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmDispatchSources.takeNewMembers(execution);
        if (candidateUserIds == null) candidateUserIds = taskCandidateInvoker.calculateUsersByTask(execution);
        if (CollUtil.isEmpty(candidateUserIds)) {
            return null;
        }
        // 第二步，后随机选择一个任务的处理人
        // 疑问：为什么一定要选择一个任务处理人？
        // 解答：项目对 bpm 的任务是责任到人，所以每个任务有且仅有一个处理人。
        //      如果希望一个任务可以同时被多个人处理，可以考虑使用 BpmParallelMultiInstanceBehavior 实现的会签 or 或签。
        int index = RandomUtil.randomInt(candidateUserIds.size());
        return CollUtil.get(candidateUserIds, index);
    }

    @Override
    protected void handleCategory(CreateUserTaskBeforeContext beforeContext, ExpressionManager expressionManager,
                                  TaskEntity task, DelegateExecution execution) {
        ProcessDefinitionEntity processDefinitionEntity = CommandContextUtil.getProcessDefinitionEntityManager().findById(execution.getProcessDefinitionId());
        if (processDefinitionEntity == null) {
            log.warn("[handleCategory][任务编号({}) 找不到流程定义({})]", task.getId(), execution.getProcessDefinitionId());
            return;
        }
        task.setCategory(processDefinitionEntity.getCategory());
    }

}

package cn.iocoder.yudao.module.bpm.service.task;

import cn.iocoder.yudao.framework.common.util.number.NumberUtils;
import cn.iocoder.yudao.module.bpm.service.message.dto.BpmMessageSendWhenTaskCreatedReqDTO;
import org.flowable.common.engine.impl.context.Context;
import org.flowable.common.engine.impl.cfg.TransactionState;
import cn.iocoder.yudao.module.bpm.service.message.BpmMessageService;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.*;
import org.flowable.bpmn.model.*;
import org.flowable.engine.impl.cfg.ProcessEngineConfigurationImpl;
import org.flowable.common.engine.api.FlowableOptimisticLockingException;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.flowable.engine.delegate.DelegateExecution;
import org.flowable.engine.impl.persistence.entity.ExecutionEntityManager;
import org.flowable.engine.impl.persistence.entity.ExecutionEntity;
import org.flowable.engine.impl.util.CommandContextUtil;
import org.flowable.engine.impl.util.ProcessDefinitionUtil;
import org.flowable.task.api.Task;
import java.util.*;

/** 各方法在当前引擎命令内执行，意愿随源多实例根销毁。 */
public final class BpmIndependentDispatchService {
    private static final String INTENTS = "bpm_dispatch_delayed_";
    public static final String REQUEST_ATTRIBUTE = BpmIndependentDispatchService.class.getName();
    public static final String CONFLICT_MESSAGE = "任务状态已变化，请刷新后重试";

    static void markRequest(BpmnModel model) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null && BpmnModelUtils.hasIndependentSource(model)) {
            request.setAttribute(REQUEST_ATTRIBUTE, Boolean.TRUE, RequestAttributes.SCOPE_REQUEST);
        }
    }

    public static final String TRACKED = "bpm_dispatch_locked_round";
    public static final String SUPPRESSED = "bpm_dispatch_shared_target";

    private static ProcessEngineConfigurationImpl config() {
        return CommandContextUtil.getProcessEngineConfiguration();
    }

    private static ExecutionEntity lockProcess(ExecutionEntity execution) {
        RequestAttributes request = RequestContextHolder.getRequestAttributes();
        if (request != null) request.setAttribute(REQUEST_ATTRIBUTE, Boolean.TRUE, RequestAttributes.SCOPE_REQUEST);
        ExecutionEntity process = CommandContextUtil.getExecutionEntityManager().findById(execution.getProcessInstanceId());
        if (process == null || process.isEnded() || process.isSuspended()) {
            throw new FlowableOptimisticLockingException(CONFLICT_MESSAGE);
        }
        process.forceUpdate();
        return process;
    }

    public static void submit(ExecutionEntity child, BpmnModel model, Task source, Set<String> targets,
                              Map<String, List<Long>> selections, Boolean sms, Map<String, Object> context) {
        Set<String> delayed = BpmnModelUtils.independentDelayedTargets(model);
        if (child == null || child.getParent() == null || !child.isActive())
            throw new FlowableOptimisticLockingException(CONFLICT_MESSAGE);
        ExecutionEntity root = child.getParent();
        ExecutionEntity process = lockProcess(child);
        root.forceUpdate();
        for (String id : targets) {
            if (delayed.contains(id)) {
                Map<String, Map<String, Object>> intents = intents(root, id);
                Map<String, Object> intent = new LinkedHashMap<>();
                intent.put("sms", sms);
                intent.put("context", context);
                intent.put("users", selections.get(id));
                intents.put(source.getId(), intent);
                root.setVariableLocal(INTENTS + id, intents);
            } else {
                List<Long> users = selections.get(id);
                BpmIndependentBranch.create(config().getRuntimeService(), process, model, (UserTask) model.getFlowElement(id),
                        users == null ? null : new LinkedHashSet<>(users), Collections.singletonMap(source.getId(), context), sms, true);
            }
        }
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Map<String, Object>> intents(ExecutionEntity root, String target) {
        Object value = root.getVariableLocal(INTENTS + target);
        return value == null ? new LinkedHashMap<>() : new LinkedHashMap<>((Map<String, Map<String, Object>>) value);
    }

    public static void withdraw(ExecutionEntity root, String source) {
        for (String key : new ArrayList<>(root.getVariableNamesLocal())) {
            if (!key.startsWith(INTENTS)) continue;
            Map<String, Map<String, Object>> records = intents(root, key.substring(INTENTS.length()));
            if (records.remove(source) == null) continue;
            if (records.isEmpty()) root.removeVariableLocal(key);
            else root.setVariableLocal(key, records);
        }
    }

    @SuppressWarnings("unchecked")
    public static void finish(ExecutionEntity root, BpmnModel model) {
        ExecutionEntity process = CommandContextUtil.getExecutionEntityManager().findById(root.getProcessInstanceId());
        for (String id : BpmnModelUtils.independentDelayedTargets(model)) {
            Map<String, Map<String, Object>> records = intents(root, id);
            if (records.isEmpty()) continue;
            Map<String, Map<String, Object>> contexts = new LinkedHashMap<>();
            Set<Long> users = new LinkedHashSet<>();
            boolean sms = false;
            for (Map.Entry<String, Map<String, Object>> record : records.entrySet()) {
                Map<String, Object> values = record.getValue();
                contexts.put(record.getKey(), (Map<String, Object>) values.get("context"));
                if (values.get("users") != null) users.addAll((Collection<Long>) values.get("users"));
                sms |= !Boolean.FALSE.equals(values.get("sms"));
            }
            BpmIndependentBranch.create(config().getRuntimeService(), process, model, (UserTask) model.getFlowElement(id),
                    users.isEmpty() ? null : users, contexts, sms, false);
        }
    }

    public static int captureMembers(DelegateExecution execution, Set<Long> users, boolean delayed, String collection, BpmMessageService messageService) {
        String key = "bpm_dispatch_immediate_" + execution.getCurrentActivityId();
        boolean immediate = execution.isMultiInstanceRoot() && Boolean.TRUE.equals(execution.getVariable(key));
        if (execution.isMultiInstanceRoot() && ((UserTask) execution.getCurrentFlowElement()).getIncomingFlows().stream()
                .anyMatch(flow -> BpmnModelUtils.isIndependent(flow.getSourceFlowElement()))) {
            execution.setVariableLocal(TRACKED, true);
            CommandContextUtil.getExecutionEntityManager().findById(execution.getProcessInstanceId()).forceUpdate();
        }
        // 旧实例即使后续产生了来源记录，也不能在会签初始化时重新进入人工共享逻辑。
        boolean manual = execution.isMultiInstanceRoot() && !delayed && !immediate
                && BpmnModelUtils.sharesManualMembers(ProcessDefinitionUtil.getBpmnModel(execution.getProcessDefinitionId()), execution.getCurrentFlowElement())
                && BpmProcessOperationVersion.isCurrent(((ExecutionEntity) execution).getProcessInstance()
                        .getVariableLocal(BpmProcessOperationVersion.KEY));
        if (delayed || immediate || manual) {
            if (immediate) execution.removeVariable(key);
            BpmDispatchSources.capture(execution, users, false);
            Set<String> reminders = BpmTaskSmsPolicy.takeSharedReminders(execution);
            Map<?, ?> sources = (Map<?, ?>) execution.getVariableLocal(BpmDispatchSources.SOURCES);
            if (manual && !sources.isEmpty()) {
                // 并行分支可能仍读到上一轮已消费的选人名单。本轮只创建有待派发来源的成员，
                // 同批其他提交仍待消费的成员也在 sources 中，已办后重新明确选中也会有新来源。
                users = new LinkedHashSet<>(users);
                users.removeIf(user -> !sources.containsKey(String.valueOf(user)));
            }
            BpmTaskSmsPolicy.captureMembers(execution, users);
            if (!manual || !sources.isEmpty()) {
                users = share((ExecutionEntity) execution, users, delayed, reminders, messageService);
            }
            execution.setVariableLocal(collection, users);
            BpmDispatchSources.recordCaptured(execution, users);
        } else {
            BpmTaskSmsPolicy.captureMembers(execution, users);
            BpmDispatchSources.capture(execution, users);
        }
        return users.size();
    }

    public static void endBranch(DelegateExecution execution, ExecutionEntity root, BpmnModel model, String reason) {
        ExecutionEntity parent = root.getParent();
        ExecutionEntityManager manager = CommandContextUtil.getExecutionEntityManager();
        Collection<String> completed = execution.isMultiInstanceRoot() ? null : Collections.singletonList(execution.getId());
        manager.deleteChildExecutions(root, null, completed, reason, true, root.getCurrentFlowElement());
        manager.deleteRelatedDataForExecution(root, reason, false);
        manager.delete(root);
        ExecutionEntity continuation = manager.createChildExecution(parent);
        continuation.setCurrentFlowElement(BpmnModelUtils.getEndEvent(model));
        CommandContextUtil.getAgenda().planContinueProcessOperation(continuation);
    }

    private static void remindAfterCommit(ExecutionEntity process, Task task, BpmMessageService messages) {
        BpmMessageSendWhenTaskCreatedReqDTO dto = new BpmMessageSendWhenTaskCreatedReqDTO();
        dto.setTaskId(task.getId()).setTaskName(task.getName()).setDueDate(task.getDueDate())
                .setProcessInstanceId(process.getId()).setProcessInstanceName(process.getName())
                .setStartUserId(NumberUtils.parseLong(process.getStartUserId()))
                .setAssigneeUserId(Long.valueOf(task.getAssignee()));
        Long tenant = cn.hutool.core.util.NumberUtil.parseLong(task.getTenantId(), 1L);
        Context.getTransactionContext().addTransactionListener(TransactionState.COMMITTED,
                ctx -> messages.sendSharedTaskSms(tenant, dto));
    }

    /** 整轮共享只需要未完成成员；在候选策略求值前复核，避免重算已有轮次。 */
    public static Set<Long> activeRoundMembers(ExecutionEntity root) {
        lockProcess(root);
        Set<Long> users = new LinkedHashSet<>();
        for (Task task : config().getTaskService().createTaskQuery().processInstanceId(root.getProcessInstanceId())
                .taskDefinitionKey(root.getCurrentActivityId()).active().list()) {
            users.add(task.getAssignee() == null ? null : Long.valueOf(task.getAssignee()));
        }
        return users;
    }

    /** 在目标多实例创建成员前执行，包括从原生连线进入的轮次。 */
    @SuppressWarnings("unchecked")
    private static Set<Long> share(ExecutionEntity root, Set<Long> users, boolean wholeRound,
                                   Set<String> reminders, BpmMessageService messageService) {
        ExecutionEntity process = lockProcess(root);
        root.setVariableLocal(TRACKED, true);
        String node = root.getCurrentActivityId();
        Set<Long> remaining = new LinkedHashSet<>(users);
        Map<String, Set<String>> incoming = (Map<String, Set<String>>) root.getVariableLocal(BpmDispatchSources.SOURCES);
        Set<String> all = new LinkedHashSet<>();
        incoming.values().forEach(all::addAll);
        if (all.isEmpty()) throw new IllegalStateException("进入受控派发目标缺少可追溯的审批来源：" + node);
        List<Task> active = config().getTaskService().createTaskQuery()
                .processInstanceId(process.getId()).taskDefinitionKey(node).active().list();
        for (Task task : active) {
            ExecutionEntity child = CommandContextUtil.getExecutionEntityManager().findById(task.getExecutionId());
            ExecutionEntity target = child == null ? null : child.getParent();
            if (target == null || !target.isMultiInstanceRoot() || !child.isActive() || child.isEnded()) {
                throw new FlowableOptimisticLockingException(CONFLICT_MESSAGE);
            }
            target.forceUpdate();
            Collection<Long> unfinished = Collections.singleton(task.getAssignee() == null ? null : Long.valueOf(task.getAssignee()));
            if (((UserTask) target.getCurrentFlowElement()).getLoopCharacteristics().isSequential()) {
                Collection<Long> ordered = (Collection<Long>) target.getVariableLocal(FlowableUtils.formatExecutionCollectionVariable(node));
                Object count = target.getVariableLocal("nrOfCompletedInstances");
                if (ordered == null || !(count instanceof Number)) throw new FlowableOptimisticLockingException(CONFLICT_MESSAGE);
                List<Long> queue = new ArrayList<>(ordered);
                int completed = ((Number) count).intValue();
                if (completed < 0 || completed >= queue.size()) throw new FlowableOptimisticLockingException(CONFLICT_MESSAGE);
                unfinished = queue.subList(completed, queue.size());
            }
            Object tracked = target.getVariableLocal(BpmDispatchSources.SOURCES);
            if (!(tracked instanceof Map)) throw new FlowableOptimisticLockingException(CONFLICT_MESSAGE);
            Map<String, Set<String>> origins = new LinkedHashMap<>((Map<String, Set<String>>) tracked);
            for (Long user : unfinished) {
                if (!wholeRound && (!remaining.contains(user) || !incoming.containsKey(String.valueOf(user)))) continue;
                target.setVariableLocal(TRACKED, true);
                remaining.remove(user);
                Set<String> sources = new LinkedHashSet<>(origins.getOrDefault(String.valueOf(user), Collections.emptySet()));
                Set<String> added = wholeRound ? all : incoming.getOrDefault(String.valueOf(user), Collections.emptySet());
                for (String source : added) {
                    if (reminders.contains(source) && !sources.contains(source) && user != null
                            && user.toString().equals(task.getAssignee())) {
                        remindAfterCommit(process, task, messageService);
                    }
                }
                sources.addAll(added);
                origins.put(String.valueOf(user), sources);
                if (user != null && user.toString().equals(task.getAssignee())) {
                    config().getTaskService().setVariableLocal(task.getId(), BpmDispatchSources.TASK_ORIGINS, sources);
                }
                if (user != null) for (String source : added) BpmDispatchSources.remember(target, source, node, Collections.singleton(user));
            }
            target.setVariableLocal(BpmDispatchSources.SOURCES, origins);
        }
        if (wholeRound && !active.isEmpty()) remaining.clear();
        if (remaining.isEmpty()) root.setVariableLocal(SUPPRESSED, true);
        return remaining;
    }
}

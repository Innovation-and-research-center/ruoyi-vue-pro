package cn.iocoder.yudao.module.bpm.service.task;

import cn.iocoder.yudao.framework.common.exception.ServiceException;
import cn.iocoder.yudao.module.bpm.enums.task.BpmTaskStatusEnum;
import cn.iocoder.yudao.module.bpm.service.message.BpmMessageService;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.behavior.BpmActivityBehaviorFactory;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.candidate.BpmTaskCandidateInvoker;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmDispatchSources;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmProcessOperationVersion;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmRestoredOpinion;
import cn.iocoder.yudao.module.bpm.framework.flowable.core.enums.BpmnVariableConstants;
import org.flowable.bpmn.model.BpmnModel;
import cn.iocoder.yudao.module.bpm.service.definition.BpmModelService;
import cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskApproveReqVO;
import cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskReturnReqVO;
import org.flowable.engine.*;
import org.flowable.engine.impl.cfg.StandaloneInMemProcessEngineConfiguration;
import org.flowable.task.api.Task;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import java.util.*;
import cn.hutool.extra.spring.SpringUtil;
import cn.iocoder.yudao.module.bpm.dal.dataobject.definition.BpmUserGroupDO;
import cn.iocoder.yudao.module.bpm.service.definition.BpmUserGroupService;
import org.mockito.MockedStatic;
import static cn.iocoder.yudao.module.bpm.enums.ErrorCodeConstants.PROCESS_INSTANCE_APPROVE_USER_SELECT_ASSIGNEES_IS_HAVE;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;

class BpmIndependentFlowTest {
    private final BpmMessageService messages = mock(BpmMessageService.class);
    private ProcessEngine engine;
    private final BpmTaskServiceImpl service = new BpmTaskServiceImpl();
    private final List<String> committedAssignments = new java.util.concurrent.CopyOnWriteArrayList<>();
    private String instance;
    private boolean nativeEntry;
    private boolean sharedDirectEntry, legacyDirectEntry;
    private boolean automaticDirect;
    private Set<Long> computedUsers;
    private boolean forwardDirect;
    private boolean sequentialDirect;
    private boolean extraNative;
    private boolean sequentialDelayed;
    private BpmProcessInstanceService instances;
    private String source = "review";
    private String mi = "<multiInstanceLoopCharacteristics flowable:collection='${users}'/>";

    private void start(String sourceId) {
        start(sourceId, currentVersion());
    }

    // 与正式发起入口一致。旧模型也可以新发起，只有历史实例没有操作版本。
    private static Map<String, Object> currentVersion() {
        return Collections.singletonMap(BpmProcessOperationVersion.KEY, BpmProcessOperationVersion.CURRENT);
    }

    private void start(String sourceId, Map<String, Object> variables) {
        source = sourceId;
        buildEngine(false);
        deploySynthetic();
        instance = engine.getRuntimeService().startProcessInstanceByKey("test", variables).getId();
        wireService(tasks(source).get(0).getProcessDefinitionId());
    }

    private void buildEngine(boolean singleCandidate) {
        BpmActivityBehaviorFactory factory = new BpmActivityBehaviorFactory();
        BpmTaskCandidateInvoker candidates = mock(BpmTaskCandidateInvoker.class);
        when(candidates.calculateUsersByTask(any())).thenAnswer(call -> {
            org.flowable.engine.delegate.DelegateExecution e = call.getArgument(0);
            if (sharedDirectEntry && ("director".equals(e.getCurrentActivityId()) || source.equals(e.getCurrentActivityId()))) {
                return Collections.singleton(7L);
            }
            if (automaticDirect && "direct".equals(e.getCurrentActivityId())) return new LinkedHashSet<>(computedUsers);
            Object selected = e.getVariable(cn.iocoder.yudao.module.bpm.framework.flowable.core.enums.BpmnVariableConstants.PROCESS_INSTANCE_VARIABLE_LAST_NODE_SELECT_ASSIGNEES);
            if (selected instanceof Map && ((Map<?,?>) selected).get(e.getCurrentActivityId()) instanceof Collection)
                return new LinkedHashSet<>((Collection<?>) ((Map<?,?>) selected).get(e.getCurrentActivityId()));
            return singleCandidate ? Collections.singleton(7L) : new LinkedHashSet<>(Arrays.asList(7L,8L,9L));
        });
        factory.setTaskCandidateInvoker(candidates);
        factory.setMessageService(messages);
        StandaloneInMemProcessEngineConfiguration config = new StandaloneInMemProcessEngineConfiguration();
        config.setDisableEventRegistry(true);
        config.setJdbcUrl("jdbc:h2:mem:dispatch" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1");
        config.setDatabaseSchemaUpdate("true");
        config.setAsyncExecutorActivate(false);
        config.setActivityBehaviorFactory(factory);
        config.setEventListeners(Collections.singletonList(new org.flowable.engine.delegate.event.AbstractFlowableEngineEventListener() {
            @Override protected void taskCreated(org.flowable.common.engine.api.delegate.event.FlowableEngineEntityEvent event) {
                if (singleCandidate && instances != null) service.processTaskCreated((Task) event.getEntity());
            }
            @Override protected void taskAssigned(org.flowable.common.engine.api.delegate.event.FlowableEngineEntityEvent event) {
                Task assigned = (Task) event.getEntity();
                String node = assigned.getTaskDefinitionKey();
                org.flowable.common.engine.impl.context.Context.getTransactionContext().addTransactionListener(
                        org.flowable.common.engine.impl.cfg.TransactionState.COMMITTED, ctx -> committedAssignments.add(node));
            }
        }));
        engine = config.buildProcessEngine();
    }

    private void deploySynthetic() {
        String xml = "<definitions xmlns='http://www.omg.org/spec/BPMN/20100524/MODEL' xmlns:flowable='http://flowable.org/bpmn' targetNamespace='demo'><process id='test' isExecutable='true'>"
                + "<startEvent id='start'/>" + flow("start", source, "") + "<userTask id='" + source
                + "'><extensionElements><flowable:properties><flowable:property name='dispatch_mode' value='independent'/></flowable:properties></extensionElements>"
                + mi + "</userTask><endEvent id='finish'/>" + flow(source,"finish","${select_node_4 == 'yes'}");
        if (nativeEntry) {
            xml += flow("start", "normal", "") + "<userTask id='normal'>" + mi + "</userTask>"
                    + flow("normal","later","") + flow("normal","other","");
        }
        if (extraNative) {
            xml += flow("start","third","") + "<userTask id='third'>" + mi + "</userTask>"
                    + flow("third","vialater","") + flow("third","viaother","");
        }
        int index = 0;
        for (String target : Arrays.asList("direct", "later", "other")) {
            String dest = target.equals("direct") ? target : "via" + target;
            xml += flow(source, dest, "${select_node_" + (++index) + " == 'yes'}");
            if (!dest.equals(target)) xml += "<inclusiveGateway id='" + dest + "'/>" + flow(dest, target, "");
            xml += "<userTask id='" + target + "'><extensionElements><flowable:candidateStrategy>"
                    + (automaticDirect && target.equals("direct") ? "20" : "55")
                    + "</flowable:candidateStrategy></extensionElements>"
                    + ((sequentialDirect && target.equals("direct") || sequentialDelayed && target.equals("later")) ? mi.replace("flowable:collection","isSequential='true' flowable:collection") : mi)
                    + "</userTask>" + flow(target, forwardDirect && target.equals("direct") ? "vialater" : "finish", "");
        }
        if (sharedDirectEntry) {
            String leaderConfig = legacyDirectEntry ? "" : "<extensionElements><flowable:properties>"
                    + "<flowable:property name='dispatch_mode' value='independent'/></flowable:properties></extensionElements>";
            xml = "<definitions xmlns='http://www.omg.org/spec/BPMN/20100524/MODEL' xmlns:flowable='http://flowable.org/bpmn' targetNamespace='demo'><process id='test' isExecutable='true'>"
                    + "<startEvent id='start'/>" + flow("start", source, "") + flow("start","director","")
                    + "<userTask id='" + source + "'>" + leaderConfig + mi + "</userTask>"
                    + "<userTask id='director'>" + mi + "</userTask>" + flow(source,"direct","") + flow("director","direct","")
                    + "<userTask id='direct'><extensionElements><flowable:candidateStrategy>55</flowable:candidateStrategy></extensionElements>"
                    + mi + "</userTask>" + flow("direct","finish","") + "<endEvent id='finish'/>";
        }
        engine.getRepositoryService().createDeployment().addString("test.bpmn20.xml", xml + "</process></definitions>").deploy();
    }

    private void wireService(String definition) {
        ReflectionTestUtils.setField(service,"adminUserApi",userDirectory());
        ReflectionTestUtils.setField(service,"bpmProcessDefinitionService",mock(
                cn.iocoder.yudao.module.bpm.service.definition.BpmProcessDefinitionService.class));
        BpmModelService models = mock(BpmModelService.class);
        when(models.getBpmnModelByDefinitionId(definition)).thenReturn(engine.getRepositoryService().getBpmnModel(definition));
        instances = mock(BpmProcessInstanceService.class);
        when(instances.getProcessInstance(instance)).thenReturn(engine.getRuntimeService().createProcessInstanceQuery().singleResult());
        ReflectionTestUtils.setField(service, "processInstanceService", instances);
        ReflectionTestUtils.setField(service, "modelService", models);
        ReflectionTestUtils.setField(service, "runtimeService", engine.getRuntimeService());
        ReflectionTestUtils.setField(service, "taskService", engine.getTaskService());
        ReflectionTestUtils.setField(service, "managementService", engine.getManagementService());
        ReflectionTestUtils.setField(service, "historyService", engine.getHistoryService());
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} 后派短信={1}")
    @org.junit.jupiter.params.provider.CsvSource({"收文,true","收文,false","行政复议,true","行政复议,false",
            "行政诉讼,true","行政诉讼,false","会议报告单,true","会议报告单,false"})
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.model.dir", matches = ".+")
    void exportedLegacyModelSharesActiveTask(String name, boolean repeatSms) throws Exception {
        runExportedModel(name,repeatSms,"complete",false);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0} {1}")
    @org.junit.jupiter.params.provider.CsvSource({"收文,withdraw","收文,return","行政复议,withdraw","行政复议,return",
            "行政诉讼,withdraw","行政诉讼,return","会议报告单,withdraw","会议报告单,return"})
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.model.dir", matches = ".+")
    void exportedModelSharedTaskRecovery(String name,String action) throws Exception {
        runExportedModel(name,false,action,false);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "独立版 {0} {1}")
    @org.junit.jupiter.params.provider.CsvSource({"收文,withdraw","收文,return","行政复议,withdraw","行政复议,return",
            "行政诉讼,withdraw","行政诉讼,return","会议报告单,withdraw","会议报告单,return"})
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.release.zip", matches = ".+")
    void independentExportSharedTaskRecovery(String name,String action) throws Exception {
        runExportedModel(name,false,action,true);
    }

    private BpmnModel startExportedModel(String name, boolean independent) throws Exception {
        buildEngine(true);
        if (independent) {
            try (java.util.zip.ZipFile bundle = new java.util.zip.ZipFile(System.getProperty("bpm.release.zip"));
                 java.io.InputStream xml = bundle.getInputStream(bundle.getEntry(name + ".XML"))) {
                engine.getRepositoryService().createDeployment().addInputStream("export.bpmn20.xml", xml).deploy();
            }
        } else try (java.io.InputStream xml = java.nio.file.Files.newInputStream(java.nio.file.Paths.get(
                System.getProperty("bpm.model.dir"), name + ".XML"))) {
            engine.getRepositoryService().createDeployment().addInputStream("export.bpmn20.xml", xml).deploy();
        }
        String definition = engine.getRepositoryService().createProcessDefinitionQuery().singleResult().getId();
        org.flowable.bpmn.model.BpmnModel model = engine.getRepositoryService().getBpmnModel(definition);
        assertEquals(independent,cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmnModelUtils.hasIndependentSource(model));
        if ("收文".equals(name)) {
            BpmUserGroupService groups = mock(BpmUserGroupService.class);
            BpmUserGroupDO group = new BpmUserGroupDO();
            group.setStatus(0);
            group.setUserIds(Collections.singleton(7L));
            when(groups.getUserGroupListByName(anyString())).thenReturn(Collections.singletonList(group));
            when(groups.getUserGroupList(any())).thenReturn(Collections.singletonList(group));
            try (MockedStatic<SpringUtil> spring = mockStatic(SpringUtil.class)) {
                spring.when(() -> SpringUtil.getBean(BpmUserGroupService.class)).thenReturn(groups);
                instance = engine.getRuntimeService().startProcessInstanceById(definition, currentVersion()).getId();
            }
        } else {
            instance = engine.getRuntimeService().startProcessInstanceById(definition, currentVersion()).getId();
        }
        wireService(definition);
        ReflectionTestUtils.setField(service,"deptMemberCandidateService",mock(BpmDeptMemberCandidateService.class));
        Task registration = engine.getTaskService().createTaskQuery().processInstanceId(instance).singleResult();
        engine.getTaskService().complete(registration.getId());
        return model;
    }

    private void runExportedModel(String name, boolean repeatSms,String action, boolean independent) throws Exception {
        BpmnModel model = startExportedModel(name, independent);
        Task first = engine.getTaskService().createTaskQuery().processInstanceId(instance).singleResult();
        boolean receipt = name.equals("收文");
        boolean meeting = name.equals("会议报告单");
        String leaderName = receipt ? "局领导批示" : meeting ? "科室分管领导阅签" : "分管局长";
        String targetName = receipt ? "主办科室" : meeting ? "相关科室阅办" : "相关单位";
        Map<String,String> ids = new HashMap<>();
        model.getMainProcess().findFlowElementsOfType(org.flowable.bpmn.model.UserTask.class)
                .forEach(t -> ids.put(t.getName(),t.getId()));
        Map<String,Object> routes = new HashMap<>();
        if (receipt) {
            routes.put("select_node_115","head");
            routes.put("select_node_112","leader");
        } else if (meeting) {
            routes.put("next_node11","brach_leader");
            routes.put("next_node12","brach_dept");
        } else {
            routes.put("select_node_2","assist_head");
            routes.put(name.equals("行政复议") ? "select_node_3" : "select_node_1","about_dept");
        }
        Map<String,List<Long>> selections = new HashMap<>();
        String target = ids.get(targetName);
        selections.put(target, Collections.singletonList(20L));
        selections.put(ids.get(leaderName),Collections.singletonList(8L));
        exportApprove(first,routes,selections,true);
        Task original = tasks(target).get(0);
        assertEquals("20",original.getAssignee());
        assertTrue(sms(original));
        if (!independent && !repeatSms) {
            // 模拟升级前已创建的在办待办，它只有会签根的来源账本。
            engine.getTaskService().removeVariableLocal(original.getId(),BpmDispatchSources.TASK_ORIGINS);
            assertIncoming(original,first.getId());
        }
        Task leader = tasks(ids.get(leaderName)).get(0);
        assertEquals(1L,outgoingCount(first.getId(),leader.getId()));
        routes.clear();
        if (receipt) routes.put("select_node_134","head");
        if (meeting) routes.put("next_node24","office");
        exportApprove(leader,routes,Collections.singletonMap(target,Collections.singletonList(20L)),repeatSms);
        assertEquals(1,tasks(target).size());
        assertEquals(original.getId(),tasks(target).get(0).getId());
        Object origins = engine.getRuntimeService().getVariable(original.getExecutionId(),BpmDispatchSources.SOURCES);
        assertTrue(BpmDispatchSources.contains(origins,first.getId()));
        assertTrue(BpmDispatchSources.contains(origins,leader.getId()));
        assertIncoming(original,first.getId(),leader.getId());
        verify(messages,times(repeatSms ? 1 : 0)).sendSharedTaskSms(anyLong(),argThat(dto ->
                original.getId().equals(dto.getTaskId()) && Long.valueOf(20).equals(dto.getAssigneeUserId())));
        verifyNoMoreInteractions(messages);
        assertEquals(1,Collections.frequency(committedAssignments,target));
        if ("append".equals(action)) {
            checkDirectorAppend(first.getId(),Long.valueOf(first.getAssignee()),target);
            return;
        }
        if ("withdraw".equals(action)) {
            BpmTaskWithdrawService withdrawal = withdrawals();
            wireOperations(withdrawal);
            withdrawal.withdrawAll(8L,leader.getId());
            assertEquals(original.getId(),tasks(target).get(0).getId());
            assertIncoming(original,first.getId());
            assertEquals(0L,outgoingCount(leader.getId(),original.getId()));
            Task restored = tasks(leader.getTaskDefinitionKey()).get(0);
            assertEquals("8",restored.getAssignee());
            exportApprove(restored,routes,Collections.singletonMap(target,Collections.singletonList(20L)),false);
            assertIncoming(original,first.getId(),restored.getId());
            return;
        }
        if ("return".equals(action)) {
            BpmTaskReturnService returns = new BpmTaskReturnService();
            wireOperations(returns);
            assertTrue(returns.targets(20L,original.getId()).stream().anyMatch(row ->
                    row.getTaskDefinitionKey().equals(first.getTaskDefinitionKey())));
            cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskReturnReqVO req =
                    new cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskReturnReqVO();
            req.setId(original.getId());
            req.setTargetTaskDefinitionKey(first.getTaskDefinitionKey());
            req.setTargetTaskId(first.getId());
            req.setReturnAssignees(Collections.singletonList(Long.valueOf(first.getAssignee())));
            req.setReason("退回核对来源");
            returns.returnTask(20L,req);
            assertTrue(tasks(target).isEmpty());
            assertEquals(first.getAssignee(),tasks(first.getTaskDefinitionKey()).get(0).getAssignee());
            assertIncoming(original,first.getId(),leader.getId());
            return;
        }
        Map<String,Object> finish = new HashMap<>();
        finish.put("select_node_176","end");
        finish.put("select_node_8","end");
        engine.getTaskService().complete(original.getId(),finish);
        if (!receipt && !meeting) {
            for (String step : Arrays.asList("法规科办理",name.equals("行政复议") ? "法规科(结果录入)" : "法规科录入结果")) {
                Task remaining = engine.getTaskService().createTaskQuery().processInstanceId(instance).singleResult();
                assertEquals(step,remaining.getName());
                engine.getTaskService().complete(remaining.getId(),finish);
            }
        }
        assertEquals(0,engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
        assertIncoming(original,first.getId(),leader.getId());
    }

    private Map<String, String> startReceipt(boolean independent) throws Exception {
        BpmnModel model = startExportedModel("收文", independent);
        loadCurrentVariables();
        Map<String, String> nodes = new HashMap<>();
        model.getMainProcess().findFlowElementsOfType(org.flowable.bpmn.model.UserTask.class)
                .forEach(t -> nodes.put(t.getName(), t.getId()));
        return nodes;
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "{0}直接办结，独立模型={1}，领导派发={2}，恢复后退回={3}")
    @org.junit.jupiter.params.provider.CsvSource({"主办科室,true,false,false", "协办科室,true,false,false",
            "主办科室,true,true,false", "协办科室,true,true,false", "主办科室,false,false,false", "协办科室,false,false,false",
            "主办科室,true,false,true", "协办科室,true,false,true", "主办科室,true,true,true", "协办科室,true,true,true"})
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.model.dir", matches = ".+")
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.release.zip", matches = ".+")
    void receiptWithdrawDirectCompletion(String nodeName, boolean independent, boolean leaderFirst, boolean sendBack) throws Exception {
        Map<String, String> nodes = startReceipt(independent);
        String target = nodes.get(nodeName), leader = nodes.get("局领导批示");
        boolean main = "主办科室".equals(nodeName);
        Task director = tasks(nodes.get("主任拟办")).get(0);
        Map<String, Object> routes = new HashMap<>();
        Map<String, List<Long>> selected = new HashMap<>();
        routes.put("select_node_112", "leader");
        selected.put(leader, Arrays.asList(8L, 9L));
        if (!leaderFirst) {
            routes.put(main ? "select_node_115" : "select_node_114", main ? "head" : "assist");
            selected.put(target, Collections.singletonList(20L));
        }
        submitApproval(director, routes, selected, false);
        Task sender = director;
        if (leaderFirst) {
            sender = tasks(leader).get(0);
            submitApproval(sender, Collections.singletonMap(main ? "select_node_134" : "select_node_133", main ? "head" : "assist"),
                    Collections.singletonMap(target, Collections.singletonList(20L)), false);
        }
        Task original = tasks(target).get(0);
        String senderNode = sender.getTaskDefinitionKey();
        Long senderUser = Long.valueOf(sender.getAssignee());
        Set<String> peers = new HashSet<>();
        tasks(leader).forEach(peer -> peers.add(peer.getId()));
        Map<String, Object> done = Collections.singletonMap(main ? "select_node_176" : "select_node_156", "end");
        submitApproval(original, done, Collections.emptyMap(), false);
        assertTrue(tasks(target).isEmpty());
        assertNull(engine.getRuntimeService().getVariableLocal(instance, BpmDispatchSources.LEDGER_PREFIX + original.getId()));
        BpmTaskWithdrawService withdrawal = withdrawals();
        ReflectionTestUtils.setField(service, "taskWithdrawService", withdrawal);
        assertEquals("ALL", withdrawal.mode(20L, original.getId()));
        assertThrows(ServiceException.class, () -> service.withdrawTask(9L, original.getId(), "ALL"));
        service.withdrawTask(20L, original.getId(), "ALL");
        assertThrows(ServiceException.class, () -> service.withdrawTask(20L, original.getId(), "ALL"));
        assertEquals(1, tasks(target).size());
        Task restored = tasks(target).get(0);
        assertEquals("20", restored.getAssignee());
        assertNotEquals(original.getId(), restored.getId());
        assertEquals(original.getId(), engine.getTaskService().getVariableLocal(restored.getId(), BpmRestoredOpinion.SOURCE_TASK));
        assertFalse(sms(restored));
        assertEquals(peers, tasks(leader).stream().map(Task::getId).collect(java.util.stream.Collectors.toSet()));
        BpmTaskReturnService returns = new BpmTaskReturnService();
        wireOperations(returns);
        assertTrue(BpmDispatchSources.contains(engine.getRuntimeService().getVariable(restored.getExecutionId(),
                BpmDispatchSources.SOURCES), sender.getId()));
        assertTrue(returns.targets(20L, restored.getId()).stream().filter(t -> senderNode.equals(t.getTaskDefinitionKey()))
                .flatMap(t -> t.getAssignees().stream()).anyMatch(t -> senderUser.equals(t.getId())));
        if (sendBack) {
            BpmTaskReturnReqVO request = new BpmTaskReturnReqVO();
            request.setId(restored.getId());
            request.setTargetTaskDefinitionKey(senderNode);
            request.setTargetTaskId(sender.getId());
            request.setReturnAssignees(Collections.singletonList(senderUser));
            request.setReason("撤回办结后退给原派发人");
            returns.returnTask(20L, request);
            assertTrue(tasks(target).isEmpty());
            assertEquals(1, tasks(senderNode).stream().filter(t -> senderUser.toString().equals(t.getAssignee())).count());
            assertTrue(tasks(leader).stream().map(Task::getId).collect(java.util.stream.Collectors.toSet()).containsAll(peers));
            verifyNoInteractions(messages);
            return;
        }
        for (Task peer : tasks(leader)) {
            submitApproval(peer, Collections.singletonMap("select_node_136", "end"), Collections.emptyMap(), false);
        }
        assertEquals(restored.getId(), tasks(target).get(0).getId());
        submitApproval(restored, done, Collections.emptyMap(), false);
        assertEquals(0, engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
        assertThrows(ServiceException.class, () -> service.withdrawTask(20L, restored.getId(), "ALL"));
        verifyNoInteractions(messages);
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "同批协办一人转主办、一人直接办结，独立模型={0}，先办结={1}")
    @org.junit.jupiter.params.provider.CsvSource({"true,false", "false,false", "true,true", "false,true"})
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.model.dir", matches = ".+")
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.release.zip", matches = ".+")
    void receiptWithdrawCompletionKeepsPeersDispatch(boolean independent, boolean completeFirst) throws Exception {
        Map<String, String> nodes = startReceipt(independent);
        String main = nodes.get("主办科室"), assist = nodes.get("协办科室");
        submitApproval(tasks(nodes.get("主任拟办")).get(0), Collections.singletonMap("select_node_114", "assist"),
                Collections.singletonMap(assist, Arrays.asList(20L, 21L)), false);
        Task own = tasks(assist).stream().filter(t -> "20".equals(t.getAssignee())).findFirst().get();
        Task peer = tasks(assist).stream().filter(t -> "21".equals(t.getAssignee())).findFirst().get();
        Map<String, Object> done = Collections.singletonMap("select_node_156", "end");
        if (completeFirst) submitApproval(own, done, Collections.emptyMap(), false);
        submitApproval(peer, Collections.singletonMap("select_node_151", "head"),
                Collections.singletonMap(main, Collections.singletonList(22L)), false);
        if (!completeFirst) submitApproval(own, done, Collections.emptyMap(), false);
        assertEquals(1, tasks(main).size());
        Task target = tasks(main).get(0);
        withdrawals().withdrawAll(20L, own.getId());
        assertEquals(target.getId(), tasks(main).get(0).getId());
        assertIncoming(target, peer.getId());
        assertEquals(1, tasks(assist).size());
        assertEquals("20", tasks(assist).get(0).getAssignee());
        submitApproval(tasks(assist).get(0), done, Collections.emptyMap(), false);
        submitApproval(target, Collections.singletonMap("select_node_176", "end"), Collections.emptyMap(), false);
        assertEquals(0, engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
        verifyNoInteractions(messages);
    }

    private void loadCurrentVariables() {
        // 与实际流程实例查询一致，审批时能读到前几次提交留在流程上的选人变量。
        when(instances.getProcessInstance(instance)).thenAnswer(call -> engine.getRuntimeService()
                .createProcessInstanceQuery().processInstanceId(instance).includeProcessVariables().singleResult());
    }

    /** 不依赖外部模型文件。两个来源可以交给同一个人，另一路在办理，末端允许办结或继续派发。 */
    private Task startCompletionCase(Long... users) {
        buildEngine(true);
        String manual = "<extensionElements><flowable:candidateStrategy>55</flowable:candidateStrategy></extensionElements>";
        String xml = "<definitions xmlns='http://www.omg.org/spec/BPMN/20100524/MODEL' xmlns:flowable='http://flowable.org/bpmn' targetNamespace='demo'>"
                + "<process id='completion' isExecutable='true'><startEvent id='begin'/>"
                + flow("begin", "assign", "") + flow("begin", "second", "") + flow("begin", "peer", "")
                + "<userTask id='assign'>" + mi + "</userTask>" + flow("assign", "work", "")
                + "<userTask id='second'>" + mi + "</userTask>" + flow("second", "work", "")
                + "<userTask id='peer'>" + mi + "</userTask>" + flow("peer", "join", "")
                + "<userTask id='work'>" + manual + mi + "</userTask>"
                + flow("work", "join", "${variables:get(next_node71) == 'finish'}")
                + flow("work", "next", "${variables:get(next_node71) == 'send'}")
                + "<userTask id='next'>" + manual + mi + "</userTask>" + flow("next", "join", "")
                + "<inclusiveGateway id='join'/>" + flow("join", "end", "") + "<endEvent id='end'/></process></definitions>";
        engine.getRepositoryService().createDeployment().addString("completion.bpmn20.xml", xml).deploy();
        instance = engine.getRuntimeService().startProcessInstanceByKey("completion", currentVersion()).getId();
        Task first = tasks("assign").get(0);
        wireService(first.getProcessDefinitionId());
        loadCurrentVariables();
        ReflectionTestUtils.setField(service, "deptMemberCandidateService", mock(BpmDeptMemberCandidateService.class));
        submitApproval(first, Collections.emptyMap(), Collections.singletonMap("work", Arrays.asList(users)), false);
        return first;
    }

    private void finishWork(Task member) {
        submitApproval(member, Collections.singletonMap("next_node71", "finish"), Collections.emptyMap(), false);
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {false, true})
    void preFixCompletionRequiresUnambiguousHistory(boolean multiple) {
        startCompletionCase(multiple ? new Long[]{20L, 21L} : new Long[]{20L});
        TaskService tasks = engine.getTaskService();
        Task member = tasks("work").stream().filter(t -> "20".equals(t.getAssignee())).findFirst().get();
        // 模拟修复前的 V2 任务，记录了可选流向，但还没有本次选择的办结出线。
        for (Task task : tasks("work")) {
            tasks.setVariableLocal(task.getId(), BpmnVariableConstants.TASK_VARIABLE_STATUS, BpmTaskStatusEnum.APPROVE.getStatus());
            tasks.setVariableLocal(task.getId(), BpmDispatchSources.OPTIONS, Collections.singleton("next"));
            tasks.complete(task.getId(), Collections.singletonMap("next_node71", "finish"));
        }
        BpmTaskWithdrawService withdrawal = withdrawals();
        if (multiple) {
            ServiceException error = assertThrows(ServiceException.class, () -> withdrawal.withdrawAll(20L, member.getId()));
            assertTrue(error.getMessage().contains("无法确认本次是否直接办结"));
            assertTrue(tasks("work").isEmpty());
        } else {
            withdrawal.withdrawAll(20L, member.getId());
            assertEquals("20", tasks("work").get(0).getAssignee());
        }
    }

    @Test void withdrawFinishedMeetingRestoresOnlyMeAndCanForwardAgain() {
        startCompletionCase(20L, 21L);
        Task member = tasks("work").stream().filter(t -> "20".equals(t.getAssignee())).findFirst().get();
        Task peer = tasks("peer").get(0);
        finishWork(member);
        finishWork(tasks("work").get(0));
        assertTrue(tasks("work").isEmpty());
        withdrawals().withdrawAll(20L, member.getId());
        assertEquals(1, tasks("work").size());
        Task restored = tasks("work").get(0);
        assertEquals("20", restored.getAssignee());
        assertFalse(sms(restored));
        assertEquals(peer.getId(), tasks("peer").get(0).getId());
        submitApproval(restored, Collections.singletonMap("next_node71", "send"),
                Collections.singletonMap("next", Collections.singletonList(30L)), false);
        assertEquals("30", tasks("next").get(0).getAssignee());
        engine.getTaskService().complete(peer.getId());
        submitApproval(tasks("second").get(0), Collections.emptyMap(),
                Collections.singletonMap("work", Collections.singletonList(22L)), false);
        assertEquals(Collections.singletonList("22"), tasks("work").stream().map(Task::getAssignee)
                .collect(java.util.stream.Collectors.toList()), "另一路只派丙，已完成的甲、乙不应因旧选人名单再次收到待办");
        finishWork(tasks("work").get(0));
        engine.getTaskService().complete(tasks("next").get(0).getId());
        assertEquals(0, engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
    }

    @Test void simultaneousCompletionWithdrawalsRestoreOnlyOneTask() throws Exception {
        startCompletionCase(20L);
        Task member = tasks("work").get(0);
        Task peer = tasks("peer").get(0);
        finishWork(member);
        BpmTaskWithdrawService withdrawal = withdrawals();
        Runnable attempt = () -> withdrawal.withdrawAll(20L, member.getId());
        Runnable retry = race(attempt, attempt);
        assertThrows(ServiceException.class, retry::run);
        assertEquals(1, tasks("work").size());
        assertEquals("20", tasks("work").get(0).getAssignee());
        assertEquals(peer.getId(), tasks("peer").get(0).getId());
        verifyNoInteractions(messages);
    }

    @Test void sharedCompletionRetainsBothSendersAndUpstreamWithdrawalRemovesOnlyOne() {
        Task first = startCompletionCase(20L);
        Task second = tasks("second").get(0);
        submitApproval(second, Collections.emptyMap(), Collections.singletonMap("work", Collections.singletonList(20L)), false);
        Task member = tasks("work").get(0);
        assertIncoming(member, first.getId(), second.getId());
        finishWork(member);
        BpmTaskWithdrawService withdrawal = withdrawals();
        wireOperations(withdrawal);
        withdrawal.withdrawAll(20L, member.getId());
        Task restored = tasks("work").get(0);
        assertEquals(new HashSet<>(Arrays.asList(first.getId(), second.getId())),
                engine.getTaskService().getVariableLocal(restored.getId(), BpmDispatchSources.TASK_ORIGINS));
        withdrawal.withdrawAll(7L, second.getId());
        assertEquals(restored.getId(), tasks("work").get(0).getId());
        assertEquals(Collections.singleton(first.getId()),
                engine.getTaskService().getVariableLocal(restored.getId(), BpmDispatchSources.TASK_ORIGINS));
        assertEquals(1, tasks("second").size());
        verifyNoInteractions(messages);
    }

    @Test void missingDispatchLedgerAndForgedFormCannotReopenForwardedWork() {
        startCompletionCase(20L);
        Task member = tasks("work").get(0);
        Map<String, Object> submitted = new HashMap<>();
        submitted.put("next_node71", "send");
        submitted.put(BpmDispatchSources.COMPLETION_FLOW, "fworkjoin");
        submitApproval(member, submitted, Collections.singletonMap("next", Collections.singletonList(30L)), false);
        Task next = tasks("next").get(0);
        engine.getRuntimeService().removeVariableLocal(instance, BpmDispatchSources.LEDGER_PREFIX + member.getId());
        BpmTaskWithdrawService withdrawal = withdrawals();
        assertThrows(ServiceException.class, () -> withdrawal.withdrawAll(20L, member.getId()));
        assertEquals(next.getId(), tasks("next").get(0).getId());
        engine.getTaskService().complete(next.getId());
        assertThrows(ServiceException.class, () -> withdrawal.withdrawAll(20L, member.getId()));
        assertTrue(tasks("work").isEmpty());
    }

    @Test void oldCompletionCannotReopenAfterSamePersonReceivesAnotherRound() {
        startCompletionCase(20L);
        Task first = tasks("work").get(0);
        finishWork(first);
        submitApproval(tasks("second").get(0), Collections.emptyMap(),
                Collections.singletonMap("work", Collections.singletonList(20L)), false);
        Task latest = tasks("work").get(0);
        BpmTaskWithdrawService withdrawal = withdrawals();
        assertThrows(ServiceException.class, () -> withdrawal.withdrawAll(20L, first.getId()));
        assertEquals(latest.getId(), tasks("work").get(0).getId());
        finishWork(latest);
        assertThrows(ServiceException.class, () -> withdrawal.withdrawAll(20L, first.getId()));
        assertTrue(tasks("work").isEmpty());
        withdrawal.withdrawAll(20L, latest.getId());
        assertEquals(1, tasks("work").size());
    }

    @Test void waitingCompletionCannotDuplicateNewRoundForSamePerson() {
        startCompletionCase(20L, 21L);
        Task first = tasks("work").stream().filter(t -> "20".equals(t.getAssignee())).findFirst().get();
        finishWork(first);
        Task peer = tasks("work").get(0);
        submitApproval(tasks("second").get(0), Collections.emptyMap(),
                Collections.singletonMap("work", Collections.singletonList(20L)), false);
        assertEquals(2, tasks("work").size());
        assertThrows(ServiceException.class, () -> withdrawals().withdrawAll(20L, first.getId()));
        assertEquals(2, tasks("work").size());
        assertTrue(tasks("work").stream().anyMatch(t -> t.getId().equals(peer.getId())));
    }

    private void assertIncoming(Task target, String... expected) {
        List<String> actual = new ArrayList<>();
        service.getTaskTrace(target.getId(),instance,BpmTaskServiceImpl.QUERY_TYPE_PREV).getPreviousTasks()
                .forEach(row -> actual.add(row.getTaskId()));
        assertEquals(expected.length, actual.size());
        assertEquals(new HashSet<>(Arrays.asList(expected)),new HashSet<>(actual));
        for (String sourceId : expected) {
            long links = outgoingCount(sourceId,target.getId());
            assertEquals(1L,links,"转出应恰好包含一次该目标任务");
        }
    }

    private long outgoingCount(String sourceId,String targetId) {
        return service.getTaskTrace(sourceId,instance,BpmTaskServiceImpl.QUERY_TYPE_NEXT).getNextTasks().stream()
                .filter(row -> targetId.equals(row.getTaskId())).count();
    }

    private void exportApprove(Task task, Map<String,Object> routes, Map<String,List<Long>> users, boolean sendSms) {
        engine.getManagementService().executeCommand(ctx -> {
            service.approveTask(Long.valueOf(task.getAssignee()), new BpmTaskApproveReqVO().setId(task.getId())
                    .setVariables(routes).setNextAssignees(users).setSendSms(sendSms));
            return null;
        });
    }

    // 与页面相同，使用 nextNodeAssignees，各引擎命令按正式审批入口执行。
    private void submitApproval(Task task, Map<String,Object> routes, Map<String,List<Long>> users, boolean sendSms) {
        service.approveTask(Long.valueOf(task.getAssignee()), new BpmTaskApproveReqVO().setId(task.getId())
                .setVariables(routes).setNextNodeAssignees(users).setSendSms(sendSms));
    }

    private String flow(String from, String to, String condition) {
        return "<sequenceFlow id='f" + from + to + "' sourceRef='" + from + "' targetRef='" + to + "'>"
                + (condition.isEmpty() ? "" : "<conditionExpression>" + condition + "</conditionExpression>") + "</sequenceFlow>";
    }
    @AfterEach void close() { if (engine != null) engine.close(); }
    private List<Task> tasks(String node) {
        return engine.getTaskService().createTaskQuery().processInstanceId(instance).taskDefinitionKey(node).list();
    }
    private String approve(long user, Long direct, boolean later, boolean other, boolean sms) {
        Task t = engine.getTaskService().createTaskQuery().taskDefinitionKey(source).taskAssignee(String.valueOf(user)).singleResult();
        Map<String,Object> vars = new LinkedHashMap<>();
        Map<String,List<Long>> members = new LinkedHashMap<>();
        if (direct == null && !later && !other) vars.put("select_node_4","yes");
        if (direct != null) { vars.put("select_node_1","yes"); members.put("direct",Collections.singletonList(direct)); }
        if (later) { vars.put("select_node_2","yes"); members.put("later",Arrays.asList(30L,31L)); }
        if (other) { vars.put("select_node_3","yes"); members.put("other",Collections.singletonList(40L)); }
        engine.getManagementService().executeCommand(ctx -> {
            service.approveTask(user, new BpmTaskApproveReqVO().setId(t.getId()).setVariables(vars).setNextAssignees(members).setSendSms(sms));
            return null;
        });
        return t.getId();
    }
    private boolean sms(Task t) {
        return Boolean.TRUE.equals(engine.getTaskService().getVariableLocal(t.getId(),
                cn.iocoder.yudao.module.bpm.framework.flowable.core.util.BpmTaskSmsPolicy.TASK_SEND_SMS));
    }

    private void normal(Task peer) {
        normal(peer,true);
    }
    private void normal(Task peer, boolean sendSms) {
        Map<String,List<Long>> selected = new LinkedHashMap<>();
        selected.put("later",Arrays.asList(30L,31L));
        selected.put("other",Collections.singletonList(40L));
        engine.getManagementService().executeCommand(ctx -> {
            service.approveTask(Long.valueOf(peer.getAssignee()),new BpmTaskApproveReqVO().setId(peer.getId())
                    .setNextAssignees(selected).setSendSms(sendSms));
            return null;
        });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.MethodSource("sharedSmsCases")
    void directorAndLeaderShareManualRecipient(boolean legacyModel, boolean directorFirst, boolean firstSms, boolean repeatSms) {
        sharedDirectEntry = true;
        legacyDirectEntry = legacyModel;
        start("leader");
        List<String> sources = new ArrayList<>();
        String firstId = null;
        for (String node : directorFirst ? Arrays.asList("director",source) : Arrays.asList(source,"director")) {
            for (Task task : tasks(node)) {
                sources.add(task.getId());
                boolean second = firstId != null;
                engine.getManagementService().executeCommand(ctx -> {
                    service.approveTask(Long.valueOf(task.getAssignee()), new BpmTaskApproveReqVO().setId(task.getId())
                            .setNextAssignees(Collections.singletonMap("direct",Collections.singletonList(20L))).setSendSms(second ? repeatSms : firstSms));
                    return null;
                });
            }
            assertEquals(1,tasks("direct").size());
            Task shared = tasks("direct").get(0);
            if (firstId == null) firstId = shared.getId();
            assertEquals(firstId, shared.getId());
            assertEquals(firstSms, sms(shared));
        }
        Object origins = engine.getRuntimeService().getVariable(tasks("direct").get(0).getExecutionId(), BpmDispatchSources.SOURCES);
        for (String origin : sources) assertTrue(BpmDispatchSources.contains(origins, origin));
        assertEquals(1, Collections.frequency(committedAssignments, "direct"));
        String expectedTask = firstId;
        verify(messages, times(repeatSms ? 1 : 0)).sendSharedTaskSms(eq(1L), argThat(dto ->
                expectedTask.equals(dto.getTaskId()) && Long.valueOf(20).equals(dto.getAssigneeUserId())));
        verifyNoMoreInteractions(messages);
        engine.getTaskService().complete(firstId);
        assertEquals(0, engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
    }

    static List<org.junit.jupiter.params.provider.Arguments> sharedSmsCases() {
        List<org.junit.jupiter.params.provider.Arguments> cases = new ArrayList<>();
        for (boolean legacy : Arrays.asList(false, true))
            for (boolean directorFirst : Arrays.asList(false, true))
                for (boolean firstSms : Arrays.asList(false, true))
                    for (boolean repeatSms : Arrays.asList(false, true))
                        cases.add(org.junit.jupiter.params.provider.Arguments.of(legacy, directorFirst, firstSms, repeatSms));
        return cases;
    }

    @org.junit.jupiter.params.ParameterizedTest(name = "历史实例有来源={0}，改派时仍勾选甲={1}")
    @org.junit.jupiter.params.provider.CsvSource({"false,false","false,true","true,false","true,true"})
    void unversionedInstanceKeepsLegacyRecipientFiltering(boolean hasOrigins, boolean includeRunning) {
        sharedDirectEntry = true;
        legacyDirectEntry = true;
        start("leader", Collections.emptyMap());
        RuntimeService runtime = engine.getRuntimeService();
        Task director = tasks("director").get(0);
        Task leader = tasks(source).get(0);
        exportApprove(director, Collections.emptyMap(), Collections.singletonMap("direct", Collections.singletonList(20L)), false);
        Task original = tasks("direct").get(0);
        String root = runtime.createExecutionQuery().executionId(original.getExecutionId()).singleResult().getParentId();
        if (!hasOrigins) {
            // 最早的任务既没有会签根来源，也没有任务快照和派发账本。
            runtime.removeVariableLocal(root, BpmDispatchSources.SOURCES);
            runtime.removeVariableLocal(instance, BpmDispatchSources.LEDGER_PREFIX + director.getId());
            engine.getTaskService().removeVariableLocal(original.getId(), BpmDispatchSources.TASK_ORIGINS);
        }
        Object before = runtime.getVariableLocal(root, BpmDispatchSources.SOURCES);
        assertEquals(hasOrigins, BpmDispatchSources.contains(before, director.getId()));
        // 即使表单带入新版标识，历史单也不能升级为共享派发。
        ServiceException duplicate = assertThrows(ServiceException.class, () -> exportApprove(leader, currentVersion(),
                Collections.singletonMap("direct", Collections.singletonList(20L)), true));
        assertEquals(PROCESS_INSTANCE_APPROVE_USER_SELECT_ASSIGNEES_IS_HAVE.getCode(), duplicate.getCode());
        assertEquals(leader.getId(), tasks(source).get(0).getId());
        assertEquals(1, tasks("direct").size());

        List<Long> selected = includeRunning ? Arrays.asList(20L, 21L) : Collections.singletonList(21L);
        exportApprove(leader, currentVersion(), Collections.singletonMap("direct", selected), true);
        assertNull(runtime.getVariableLocal(instance, BpmProcessOperationVersion.KEY));
        assertTrue(tasks(source).isEmpty());
        assertEquals(2, tasks("direct").size());
        assertEquals(before, runtime.getVariableLocal(root, BpmDispatchSources.SOURCES));
        Task added = tasks("direct").stream().filter(t -> "21".equals(t.getAssignee())).findFirst().get();
        assertTrue(sms(added));
        assertFalse(sms(original));
        assertIncoming(added, leader.getId());
        verifyNoInteractions(messages);
        engine.getTaskService().complete(added.getId());
        assertEquals(original.getId(), tasks("direct").get(0).getId());
        engine.getTaskService().complete(original.getId());
        assertEquals(0, runtime.createExecutionQuery().processInstanceId(instance).count());
    }

    @Test void rolledBackSharedDispatchDoesNotSendSms() {
        sharedDirectEntry = true;
        start("leader");
        approve(7,20L,false,false,true);
        Task director = tasks("director").get(0);
        assertThrows(IllegalStateException.class, () -> engine.getManagementService().executeCommand(ctx -> {
            service.approveTask(7L, new BpmTaskApproveReqVO().setId(director.getId())
                    .setNextAssignees(Collections.singletonMap("direct",Collections.singletonList(20L))).setSendSms(true));
            throw new IllegalStateException("rollback");
        }));
        verifyNoInteractions(messages);
        assertEquals(director.getId(), tasks("director").get(0).getId());
    }

    @Test void nativeFirstAndNewRoundAfterAllMembersComplete() {
        nativeEntry = true;
        start("nativeFirst");
        for (Task t : tasks("normal")) normal(t);
        assertEquals(2,tasks("later").size());
        String previous = tasks("later").get(0).getId();
        for (Task t : tasks("later")) engine.getTaskService().complete(t.getId());
        String a = approve(7,null,true,true,true);
        approve(8,null,false,false,false);
        approve(9,null,false,false,false);
        assertEquals(2,tasks("later").size());
        assertNotEquals(previous,tasks("later").get(0).getId());
        assertEquals(1,tasks("other").size());
        for (String node : Arrays.asList("later","other")) for (Task t : tasks(node)) {
            Object origins = engine.getRuntimeService().getVariable(t.getExecutionId(),BpmDispatchSources.SOURCES);
            assertTrue(BpmDispatchSources.contains(origins,a));
        }
    }

    @Test void duplicateApprovalKeepsOriginalTasks() {
        start("repeated");
        String a = approve(7,20L,false,false,false);
        assertThrows(RuntimeException.class, () -> service.approveTask(7L,new BpmTaskApproveReqVO().setId(a)));
        assertEquals(2,tasks(source).size());
        assertEquals(1,tasks("direct").size());
        assertEquals(1,Collections.frequency(committedAssignments,"direct"));
        assertFalse(sms(tasks("direct").get(0)));
        approve(8,21L,false,false,true);
        assertEquals(2,tasks("direct").size());
        assertEquals(1,tasks(source).size());
    }

    @Test void nativeEntrySharesOnlyUnfinishedAndCreatesOtherTarget() {
        nativeEntry = true;
        start("thirdReview");
        approve(7,null,true,false,false);
        approve(8,null,false,false,true);
        approve(9,null,false,false,true);
        List<Task> original = tasks("later");
        assertEquals(2, original.size());
        assertFalse(sms(original.get(0)));
        engine.getTaskService().complete(original.get(0).getId());
        List<Task> peers = tasks("normal");
        String normalRoot = engine.getRuntimeService().createExecutionQuery().executionId(peers.get(0).getExecutionId()).singleResult().getParentId();
        for (int index = 0; index < peers.size(); index++) {
            Task peer = peers.get(index);
            normal(peer);
            assertEquals(peers.size()-index-1,tasks("normal").size());
            if (index + 1 < peers.size()) {
                assertEquals(peers.size(),((Number)engine.getRuntimeService().getVariableLocal(normalRoot,"nrOfInstances")).intValue());
                assertEquals(index+1,((Number)engine.getRuntimeService().getVariableLocal(normalRoot,"nrOfCompletedInstances")).intValue());
                assertEquals(peers.size()-index-1,((Number)engine.getRuntimeService().getVariableLocal(normalRoot,"nrOfActiveInstances")).intValue());
            }
            assertEquals(1,tasks("later").size());
        }
        Task remaining = tasks("later").get(0);
        assertEquals(original.get(1).getId(),remaining.getId());
        assertFalse(sms(remaining));
        assertFalse(tasks("other").isEmpty());
        Object origins = engine.getRuntimeService().getVariable(remaining.getExecutionId(),BpmDispatchSources.SOURCES);
        for (Task peer : peers) {
            assertTrue(((Set<?>) ((Map<?,?>)origins).get(remaining.getAssignee())).contains(peer.getId()));
            assertFalse(((Set<?>) ((Map<?,?>)origins).get(original.get(0).getAssignee())).contains(peer.getId()));
            Map<?,?> ledger = (Map<?,?>)engine.getRuntimeService().getVariableLocal(instance,BpmDispatchSources.LEDGER_PREFIX + peer.getId());
            assertEquals(Collections.singleton(Long.valueOf(remaining.getAssignee())),ledger.get("later"));
        }
    }

    @Test void rollbackLeavesNoDispatchOrIntent() {
        start("rollbackReview");
        assertThrows(IllegalStateException.class, () -> engine.getManagementService().executeCommand(ctx -> {
            approve(7,20L,true,true,false);
            throw new IllegalStateException("rollback");
        }));
        assertEquals(3,tasks(source).size());
        assertTrue(tasks("direct").isEmpty());
        assertEquals(0,Collections.frequency(committedAssignments,"direct"));
        for (long user : Arrays.asList(7L,8L,9L)) approve(user,null,false,false,false);
        assertEquals(0,engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
    }

    /** 两个命令先读取同一流程实例版本，再竞争提交。返回需要刷新重试的操作。 */
    private Runnable race(Runnable first, Runnable second) throws Exception {
        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.concurrent.CyclicBarrier barrier = new java.util.concurrent.CyclicBarrier(2);
        List<java.util.concurrent.Future<Boolean>> results = new ArrayList<>();
        try {
            for (Runnable action : Arrays.asList(first,second)) {
                results.add(pool.submit(() -> {
                    try {
                        engine.getManagementService().executeCommand(ctx -> {
                            org.flowable.engine.impl.util.CommandContextUtil.getExecutionEntityManager().findById(instance);
                            try { barrier.await(10,java.util.concurrent.TimeUnit.SECONDS); }
                            catch (Exception ex) { throw new IllegalStateException(ex); }
                            action.run();
                            return null;
                        });
                        return true;
                    } catch (org.flowable.common.engine.api.FlowableOptimisticLockingException conflict) {
                        return false;
                    }
                }));
            }
            boolean committed = results.get(0).get(30,java.util.concurrent.TimeUnit.SECONDS);
            assertNotEquals(committed,results.get(1).get(30,java.util.concurrent.TimeUnit.SECONDS));
            return committed ? second : first;
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void simultaneousDirectRequestsRollbackAndRefresh() throws Exception {
        start("concurrentReview");
        Runnable retry = race(() -> approve(7,20L,true,false,true), () -> approve(8,20L,true,false,true));
        assertEquals(2,tasks(source).size());
        assertEquals(1,tasks("direct").size());
        retry.run();
        assertEquals(1,tasks("direct").size());
    }

    @Test void concurrentSourcesShareExistingDelayedRoundWithoutSecondNotification() throws Exception {
        nativeEntry = true;
        extraNative = true;
        start("sharedDelayed");
        for (Task t : tasks("normal")) normal(t,false);
        Task original = tasks("later").get(0);
        assertFalse(sms(original));
        approve(7,null,true,true,true);
        approve(8,null,false,false,false);
        List<Task> third = tasks("third");
        normal(third.get(0)); normal(third.get(1));
        race(() -> normal(third.get(2)), () -> approve(9,null,true,true,true)).run();
        assertEquals(2,tasks("later").size());
        assertEquals(1,tasks("other").size());
        assertFalse(sms(engine.getTaskService().createTaskQuery().taskId(original.getId()).singleResult()));
        Object origins = engine.getRuntimeService().getVariable(original.getExecutionId(),BpmDispatchSources.SOURCES);
        assertTrue(BpmDispatchSources.contains(origins,third.get(2).getId()));
        assertEquals(2,Collections.frequency(committedAssignments,"later"));
        assertEquals(1,Collections.frequency(committedAssignments,"other"));
    }

    @Test void sequentialDelayedSharesQueuedUsersWithoutStartingAnotherRound() {
        nativeEntry = true;
        sequentialDelayed = true;
        start("seqDelay");
        approve(7,null,true,false,false);
        approve(8,null,false,false,false);
        approve(9,null,false,false,false);
        String first = tasks("later").get(0).getId();
        List<Task> peers = tasks("normal");
        for (Task t : peers) normal(t);
        assertEquals(1,tasks("later").size());
        assertEquals(first,tasks("later").get(0).getId());
        engine.getTaskService().complete(first);
        Task next = tasks("later").get(0);
        assertEquals("31",next.getAssignee());
        Map<?,?> origins = (Map<?,?>)engine.getRuntimeService().getVariable(next.getExecutionId(), BpmDispatchSources.SOURCES);
        assertTrue(((Set<?>)origins.get("31")).contains(peers.get(0).getId()));
    }

    @Test void lastApproverRacesNativeFirstCreation() throws Exception {
        nativeEntry = true;
        start("raceNative");
        approve(7,null,true,true,false);
        approve(8,null,false,false,false);
        List<Task> peers = tasks("normal");
        normal(peers.get(0)); normal(peers.get(1));
        Runnable retry = race(() -> normal(peers.get(2)), () -> approve(9,null,true,true,true));
        assertEquals(2,tasks("later").size());
        assertEquals(1,tasks("other").size());
        retry.run();
        assertEquals(2,tasks("later").size());
        assertEquals(1,tasks("other").size());
        for (String node : Arrays.asList("later","other")) for (Task t : tasks(node)) {
            Object origins = engine.getRuntimeService().getVariable(t.getExecutionId(), BpmDispatchSources.SOURCES);
            assertTrue(BpmDispatchSources.contains(origins,peers.get(2).getId()));
        }
    }

    @Test void twoSourcesRaceToJoinWithoutEnablingSms() throws Exception {
        start("raceJoin");
        approve(7,20L,false,false,false);
        String id = tasks("direct").get(0).getId();
        race(() -> approve(8,20L,false,false,true),() -> approve(9,20L,false,false,true)).run();
        assertEquals(1,tasks("direct").size());
        Task shared = tasks("direct").get(0);
        assertEquals(id,shared.getId());
        assertFalse(sms(shared));
        Map<?,?> members = (Map<?,?>)engine.getRuntimeService().getVariable(shared.getExecutionId(),BpmDispatchSources.SOURCES);
        assertEquals(3,((Collection<?>)members.get("20")).size());
    }

    @Test void completingTargetRacesNewAssignment() throws Exception {
        start("raceFinish");
        approve(7,20L,false,false,false);
        String oldId = tasks("direct").get(0).getId();
        Runnable complete = () -> engine.getTaskService().complete(oldId);
        Runnable dispatch = () -> approve(8,20L,false,false,true);
        Runnable retry = race(complete,dispatch);
        retry.run();
        assertEquals(1,tasks(source).size());
        assertEquals(retry == dispatch ? 1 : 0,tasks("direct").size());
        assertEquals(0,engine.getTaskService().createTaskQuery().taskId(oldId).count());
    }

    @Test void addedMemberDefersCompletionUntilNewMemberFinishes() {
        start("addedReview");
        when(instances.getInternalLoopCandidateUserIds(anyLong(),anyString(),anyString(),anyBoolean()))
                .thenReturn(Collections.singleton(10L));
        approve(7,null,true,false,false);
        Task handoff = tasks(source).stream().filter(t -> t.getAssignee().equals("8")).findFirst().get();
        engine.getManagementService().executeCommand(ctx -> {
            service.approveTask(8L,new BpmTaskApproveReqVO().setId(handoff.getId()).setAddSignUserIds(Collections.singletonList(10L)));
            return null;
        });
        approve(9,null,false,false,false);
        assertTrue(tasks("later").isEmpty());
        assertEquals("10",tasks(source).get(0).getAssignee());
        approve(10,null,false,false,false);
        assertEquals(2,tasks("later").size());
    }

    @Test void withdrawSharedDirectAndResubmit() {
        start("withdrawReview");
        String a = approve(7,20L,true,true,false);
        String b = approve(8,20L,false,false,true);
        BpmTaskWithdrawService withdrawals = withdrawals();
        assertIncoming(tasks("direct").get(0),a,b);
        withdrawals.withdrawAll(7L,a);
        assertIncoming(tasks("direct").get(0),b);
        assertEquals(1,tasks("direct").size());
        Object origins = engine.getRuntimeService().getVariable(tasks("direct").get(0).getExecutionId(), BpmDispatchSources.SOURCES);
        assertFalse(BpmDispatchSources.contains(origins,a));
        assertTrue(BpmDispatchSources.contains(origins,b));
        withdrawals.withdrawAll(8L,b);
        assertTrue(tasks("direct").isEmpty());
        approve(7,21L,false,false,true);
        approve(8,null,false,false,true);
        approve(9,null,false,false,true);
        assertTrue(tasks("later").isEmpty());
        assertTrue(tasks("other").isEmpty());
        assertEquals("21",tasks("direct").get(0).getAssignee());
    }

    private BpmTaskWithdrawService withdrawals() {
        BpmTaskWithdrawService withdrawals = new BpmTaskWithdrawService();
        ReflectionTestUtils.setField(withdrawals,"runtimeService",engine.getRuntimeService());
        ReflectionTestUtils.setField(withdrawals,"flowableTaskService",engine.getTaskService());
        ReflectionTestUtils.setField(withdrawals,"historyService",engine.getHistoryService());
        ReflectionTestUtils.setField(withdrawals,"repositoryService",engine.getRepositoryService());
        ReflectionTestUtils.setField(withdrawals,"managementService",engine.getManagementService());
        cn.iocoder.yudao.module.bpm.service.definition.BpmProcessDefinitionService definitions = mock(cn.iocoder.yudao.module.bpm.service.definition.BpmProcessDefinitionService.class);
        cn.iocoder.yudao.module.bpm.dal.dataobject.definition.BpmProcessDefinitionInfoDO info = new cn.iocoder.yudao.module.bpm.dal.dataobject.definition.BpmProcessDefinitionInfoDO();
        info.setAllowWithdrawTask(true);
        when(definitions.getProcessDefinitionInfo(anyString())).thenReturn(info);
        ReflectionTestUtils.setField(withdrawals, "processDefinitionService", definitions);
        ReflectionTestUtils.setField(withdrawals,"adminUserApi",mock(cn.iocoder.yudao.module.system.api.user.AdminUserApi.class));
        return withdrawals;
    }

    private cn.iocoder.yudao.module.system.api.user.AdminUserApi userDirectory() {
        cn.iocoder.yudao.module.system.api.user.AdminUserApi users = mock(cn.iocoder.yudao.module.system.api.user.AdminUserApi.class);
        when(users.getUser(anyLong())).thenAnswer(c -> syntheticUser(c.getArgument(0)));
        when(users.getUserList(anyCollection())).thenAnswer(c -> ((Collection<Long>)c.getArgument(0)).stream()
                .map(this::syntheticUser).collect(java.util.stream.Collectors.toList()));
        return users;
    }
    private cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO syntheticUser(Long id) {
        return new cn.iocoder.yudao.module.system.api.user.dto.AdminUserRespDTO().setId(id).setNickname("test"+id).setStatus(0);
    }
    private void wireOperations(Object operation) {
        ReflectionTestUtils.setField(operation,"runtimeService",engine.getRuntimeService());
        ReflectionTestUtils.setField(operation,"historyService",engine.getHistoryService());
        ReflectionTestUtils.setField(operation,"managementService",engine.getManagementService());
        ReflectionTestUtils.setField(operation,"repositoryService",engine.getRepositoryService());
        ReflectionTestUtils.setField(operation,"flowableTaskService",engine.getTaskService());
        ReflectionTestUtils.setField(operation,"adminUserApi",userDirectory());
    }

    @Test void returnDropsOnlyReturningSourcesIntent() {
        start("returnReview");
        String a = approve(7,20L,true,true,false);
        approve(8,null,true,false,true);
        BpmTaskReturnService returns = new BpmTaskReturnService();
        wireOperations(returns);
        cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskReturnReqVO request =
                new cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskReturnReqVO();
        request.setId(tasks("direct").get(0).getId());
        request.setTargetTaskDefinitionKey(source);
        request.setTargetTaskId(a);
        request.setReturnAssignees(Collections.singletonList(7L));
        request.setReason("test return");
        returns.returnTask(20L,request);
        approve(9,null,false,false,true);
        assertTrue(tasks("other").isEmpty());
        assertEquals(2,tasks("later").size());
        assertEquals("7",tasks(source).get(0).getAssignee());
        approve(7,null,false,false,false);
        assertTrue(tasks("other").isEmpty());
    }

    @Test void independentLeaderCannotAppendAfterApproval() {
        start("appendReview");
        String leader = approve(7,20L,false,false,false);
        BpmTaskAppendService appends = new BpmTaskAppendService();
        wireOperations(appends);
        assertThrows(cn.iocoder.yudao.framework.common.exception.ServiceException.class, () -> appends.targets(7L,leader));
        cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskAppendReqVO req =
                new cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskAppendReqVO();
        req.setSourceTaskId(leader);
        req.setTargetExecutionId(tasks("direct").get(0).getExecutionId());
        req.setUserIds(Collections.singletonList(21L));
        assertThrows(cn.iocoder.yudao.framework.common.exception.ServiceException.class, () -> appends.append(7L,req));
        assertEquals(1,tasks("direct").size());
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfSystemProperty(named = "bpm.release.zip", matches = ".+")
    void receiveDirectorCanAppendOnlyEligibleRecipients() throws Exception {
        runExportedModel("收文", false, "append", true);
    }

    private void checkDirectorAppend(String directorId, Long directorUser, String target) {
        BpmTaskAppendService appends = new BpmTaskAppendService();
        wireOperations(appends);
        ReflectionTestUtils.setField(appends,"processInstanceService",instances);
        when(instances.getAppendCandidateUserIdsBatch(anyLong(),anyString(),anyMap())).thenAnswer(c -> {
            Map<String,Set<Long>> result = new HashMap<>();
            for (String key : ((Map<String,String>)c.getArgument(2)).keySet())
                result.put(key,new LinkedHashSet<>(Arrays.asList(20L,21L)));
            return result;
        });

        java.util.List<cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskAppendTargetRespVO> options = appends.targets(directorUser, directorId);
        options.removeIf(option -> !target.equals(option.getNodeId()) || option.isNewRound());
        assertEquals(1,options.size());
        assertTrue(options.get(0).getCandidates().stream().anyMatch(u -> u.getId().equals(20L) && u.isDisabled()));
        cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskAppendReqVO req = new cn.iocoder.yudao.module.bpm.controller.admin.task.vo.task.BpmTaskAppendReqVO();
        req.setSourceTaskId(directorId); req.setTargetExecutionId(options.get(0).getExecutionId());
        req.setUserIds(Collections.singletonList(20L));
        assertThrows(RuntimeException.class, () -> appends.append(directorUser,req));
        req.setUserIds(Collections.singletonList(21L));
        appends.append(directorUser,req);
        assertEquals(2,tasks(target).size());
        Object ledger = engine.getRuntimeService().getVariableLocal(instance,BpmDispatchSources.LEDGER_PREFIX + directorId);
        assertEquals(new HashSet<>(Arrays.asList(20L,21L)), ((Map<?,?>) ledger).get(target));
    }

    @Test void reversedSmsOrderAndAllDisabled() {
        start("smsReview");
        approve(7,null,true,true,true);
        approve(8,null,true,false,false);
        approve(9,null,false,false,false);
        for (Task t : tasks("later")) assertTrue(sms(t));
    }

    @Test void incompatibleSecondTargetRollsBackFirstAndPreservesLastApproval() {
        start("twoTargets");
        approve(7,null,true,true,false);
        Task second = tasks(source).stream().filter(t -> t.getAssignee().equals("8")).findFirst().get();
        engine.getRuntimeService().setVariableLocal(second.getExecutionId(),BpmTaskReturnService.SCOPE,
                Collections.singletonMap("earlier","different"));
        approve(8,null,false,true,true);
        assertThrows(RuntimeException.class, () -> approve(9,null,false,false,false));
        assertEquals(1,tasks(source).size());
        assertTrue(tasks("later").isEmpty());
        assertTrue(tasks("other").isEmpty());
    }

    @Test void sameKeyOlderInstanceKeepsNativeMultiInstanceAfterDeployment() {
        start("versioned");
        String original = engine.getRepositoryService().createProcessDefinitionQuery().processDefinitionKey("test").singleResult().getDeploymentId();
        String resource = "test.bpmn20.xml";
        String xml;
        try (java.io.InputStream input = engine.getRepositoryService().getResourceAsStream(original,resource)) {
            xml = new java.util.Scanner(input,"UTF-8").useDelimiter("\\A").next();
        } catch (java.io.IOException ex) { throw new IllegalStateException(ex); }
        engine.getRepositoryService().createDeployment().addString(resource,xml.replace("value='independent'","value='parallel'")).deploy();
        String legacy = engine.getRuntimeService().startProcessInstanceByKey("test").getId();
        String oldDefinition = engine.getRuntimeService().createProcessInstanceQuery().processInstanceId(legacy).singleResult().getProcessDefinitionId();
        engine.getRepositoryService().createDeployment().addString(resource,xml).deploy();
        Task first = engine.getTaskService().createTaskQuery().processInstanceId(legacy).taskAssignee("7").singleResult();
        engine.getTaskService().complete(first.getId(),Collections.singletonMap("select_node_1","yes"));
        assertEquals(0,engine.getTaskService().createTaskQuery().processInstanceId(legacy).taskDefinitionKey("direct").count());
        assertEquals(2,engine.getTaskService().createTaskQuery().processInstanceId(legacy).taskDefinitionKey(source).count());
        assertEquals(oldDefinition,engine.getRuntimeService().createProcessInstanceQuery().processInstanceId(legacy).singleResult().getProcessDefinitionId());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.ValueSource(booleans = {true,false})
    void isolatedForwardAndIndependentFinishShareInEitherOrder(boolean forwardFirst) {
        forwardDirect = true;
        sequentialDirect = true;
        start("forwardReview");
        String leader = approve(7,20L,true,false,false);
        Task forward = tasks("direct").get(0);
        if (forwardFirst) normal(forward);
        approve(8,null,false,false,false);
        approve(9,null,false,false,false);
        List<Task> before = tasks("later");
        assertEquals(2,before.size());
        if (!forwardFirst) normal(forward);
        assertEquals(2,tasks("later").size());
        for (Task first : before) {
            Task current = engine.getTaskService().createTaskQuery().taskId(first.getId()).singleResult();
            assertNotNull(current);
            Object origins = engine.getRuntimeService().getVariable(current.getExecutionId(),BpmDispatchSources.SOURCES);
            assertTrue(BpmDispatchSources.contains(origins,leader));
            assertTrue(BpmDispatchSources.contains(origins,forward.getId()));
            assertEquals(forwardFirst,sms(current));
        }
    }

    @Test void apiConflictUsesRefreshMessageForEnabledRequest() {
        start("conflictMessage");
        org.springframework.mock.web.MockHttpServletRequest request = new org.springframework.mock.web.MockHttpServletRequest();
        org.springframework.web.context.request.RequestContextHolder.setRequestAttributes(
                new org.springframework.web.context.request.ServletRequestAttributes(request));
        try {
            approve(7,20L,false,false,false);
            cn.iocoder.yudao.module.bpm.controller.admin.task.BpmTaskController controller =
                    new cn.iocoder.yudao.module.bpm.controller.admin.task.BpmTaskController();
            cn.iocoder.yudao.framework.common.pojo.CommonResult<?> result = controller.concurrentTaskUpdate(request,
                    new org.flowable.common.engine.api.FlowableOptimisticLockingException("conflict"));
            assertEquals(409,result.getCode());
            assertEquals("任务状态已变化，请刷新后重试",result.getMsg());
        } finally { org.springframework.web.context.request.RequestContextHolder.resetRequestAttributes(); }
    }

    @Test void automaticDirectUsesNewCandidateSnapshotAndSharesOverlap() {
        automaticDirect = true;
        computedUsers = new LinkedHashSet<>(Arrays.asList(20L,21L));
        start("automatic");
        String a = approve(7,99L,false,false,false);
        computedUsers = new LinkedHashSet<>(Arrays.asList(21L,22L));
        String b = approve(8,99L,false,false,true);
        assertEquals(3,tasks("direct").size());
        for (Task t : tasks("direct")) {
            assertTrue(Arrays.asList("20","21","22").contains(t.getAssignee()));
            Map<?,?> origins = (Map<?,?>)engine.getRuntimeService().getVariable(t.getExecutionId(),BpmDispatchSources.SOURCES);
            Set<?> sources = (Set<?>)origins.get(t.getAssignee());
            assertEquals(!t.getAssignee().equals("22"),sources.contains(a));
            assertEquals(!t.getAssignee().equals("20"),sources.contains(b));
            assertEquals(t.getAssignee().equals("22"),sms(t));
        }
    }

    @Test void sequentialDirectSharesAndFinishesWithoutExtraToken() {
        sequentialDirect = true;
        start("toSequential");
        approve(7,20L,false,false,false);
        String b = approve(8,20L,false,false,true);
        assertEquals(1,tasks("direct").size());
        Task direct = tasks("direct").get(0);
        assertTrue(BpmDispatchSources.contains(engine.getRuntimeService().getVariable(direct.getExecutionId(),
                BpmDispatchSources.SOURCES),b));
        approve(9,null,false,false,false);
        engine.getTaskService().complete(direct.getId());
        assertEquals(0,engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
    }

    @Test void immediateSharedAndRedispatchedAfterCompletion() {
        start("review");
        String selections = cn.iocoder.yudao.module.bpm.framework.flowable.core.enums.BpmnVariableConstants.PROCESS_INSTANCE_VARIABLE_LAST_NODE_SELECT_ASSIGNEES;
        Map<String,List<Long>> old = Collections.singletonMap("direct",Collections.singletonList(99L));
        engine.getRuntimeService().setVariableLocal(instance,selections,old);
        engine.getRuntimeService().setVariableLocal(instance,"select_node_2","yes");
        String a = approve(7,20L,false,false,false);
        assertEquals(2,tasks(source).size());
        String b = approve(8,20L,false,false,true);
        assertEquals(old,engine.getRuntimeService().getVariableLocal(instance,selections));
        assertTrue(tasks("later").isEmpty());
        assertEquals(1,tasks("direct").size());
        Task target = tasks("direct").get(0);
        Object origins = engine.getRuntimeService().getVariable(target.getExecutionId(), BpmDispatchSources.SOURCES);
        assertTrue(BpmDispatchSources.contains(origins,a));
        assertTrue(BpmDispatchSources.contains(origins,b));
        engine.getTaskService().complete(target.getId());
        approve(9,20L,false,false,true);
        assertEquals(1,tasks("direct").size());
        engine.getTaskService().complete(tasks("direct").get(0).getId());
        assertEquals(0,engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
    }
    @Test void independentMultipleDelayedTargetsAndPeerSurvival() {
        start("secondSource");
        String a = approve(7,null,true,true,false);
        String b = approve(8,20L,true,false,true);
        assertEquals(1,tasks("direct").size());
        assertTrue(tasks("later").isEmpty());
        assertTrue(tasks("other").isEmpty());
        approve(9,null,false,false,false);
        assertEquals(2,tasks("later").size());
        assertEquals(1,tasks("other").size());
        assertFalse(sms(tasks("other").get(0)));
        assertTrue(sms(tasks("later").get(0)));
        for (Task t : tasks("later")) {
            Object origins = engine.getRuntimeService().getVariable(t.getExecutionId(), BpmDispatchSources.SOURCES);
            assertTrue(BpmDispatchSources.contains(origins,a));
            assertTrue(BpmDispatchSources.contains(origins,b));
        }
        assertEquals(1,tasks("direct").size());
        for (Task t : engine.getTaskService().createTaskQuery().list()) engine.getTaskService().complete(t.getId());
        assertEquals(0,engine.getRuntimeService().createExecutionQuery().processInstanceId(instance).count());
    }
}

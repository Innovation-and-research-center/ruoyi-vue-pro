package cn.iocoder.yudao.module.bpm.framework.flowable.core.util;

import org.flowable.bpmn.model.BpmnModel;
import org.junit.jupiter.api.Test;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.HashSet;
import static org.junit.jupiter.api.Assertions.*;

class BpmIndependentModelTest {
    private BpmnModel model(String mode, String condition, String event) {
        String mi = "<multiInstanceLoopCharacteristics/>";
        String xml = "<definitions xmlns='http://www.omg.org/spec/BPMN/20100524/MODEL' "
                + "xmlns:flowable='http://flowable.org/bpmn' targetNamespace='test'><process id='sample'>"
                + "<userTask id='review'><extensionElements><flowable:properties>"
                + "<flowable:property name='dispatch_mode' value='" + mode + "'/></flowable:properties>"
                + "</extensionElements><multiInstanceLoopCharacteristics><completionCondition>" + condition
                + "</completionCondition></multiInstanceLoopCharacteristics></userTask>";
        for (String id : Arrays.asList("alpha", "beta")) {
            xml += "<sequenceFlow id='from" + id + "' sourceRef='review' targetRef='via" + id + "'/>"
                    + "<inclusiveGateway id='via" + id + "'/><sequenceFlow id='to" + id
                    + "' sourceRef='via" + id + "' targetRef='" + id + "'/><userTask id='" + id + "'>" + mi + "</userTask>";
        }
        xml += "<endEvent id='finish'>" + event + "</endEvent></process></definitions>";
        return BpmnModelUtils.getBpmnModel(xml.getBytes(StandardCharsets.UTF_8));
    }

    @Test void classifiesMultipleTargets() {
        assertEquals(new HashSet<>(Arrays.asList("alpha", "beta")),
                BpmnModelUtils.independentDelayedTargets(model("independent", "${nrOfCompletedInstances >= nrOfInstances}", "")));
    }

    @Test void rejectsEarlyCompletion() {
        for (String condition : Arrays.asList("${nrOfCompletedInstances > 0}", "${nrOfCompletedInstances/nrOfInstances >= 0.5}")) {
            assertThrows(IllegalArgumentException.class, () ->
                    BpmnModelUtils.independentDelayedTargets(model("independent", condition, "")));
        }
    }

    @Test void rejectsTerminateEnd() {
        assertThrows(IllegalArgumentException.class, () ->
                BpmnModelUtils.independentDelayedTargets(model("independent", "", "<terminateEventDefinition/>")));
    }

    @Test void rejectsSingleTargetUnsupportedGatewayAndAmbiguousEnd() {
        BpmnModel single = model("independent", "", "");
        ((org.flowable.bpmn.model.UserTask) single.getFlowElement("alpha")).setLoopCharacteristics(null);
        assertThrows(IllegalArgumentException.class, () -> BpmnModelUtils.independentDelayedTargets(single));
        BpmnModel gateway = model("independent", "", "");
        ((org.flowable.bpmn.model.SequenceFlow) gateway.getFlowElement("toalpha")).setConditionExpression("${flag}");
        assertThrows(IllegalArgumentException.class, () -> BpmnModelUtils.independentDelayedTargets(gateway));
        for (org.flowable.bpmn.model.FlowElement unsupported : Arrays.asList(
                new org.flowable.bpmn.model.ExclusiveGateway(), new org.flowable.bpmn.model.ServiceTask(),
                new org.flowable.bpmn.model.SubProcess())) {
            BpmnModel invalid = model("independent", "", "");
            ((org.flowable.bpmn.model.SequenceFlow) invalid.getFlowElement("fromalpha")).setTargetFlowElement(unsupported);
            assertThrows(IllegalArgumentException.class, () -> BpmnModelUtils.independentDelayedTargets(invalid));
        }
        BpmnModel sequential = model("independent", "", "");
        ((org.flowable.bpmn.model.UserTask)sequential.getFlowElement("review")).getLoopCharacteristics().setSequential(true);
        assertThrows(IllegalArgumentException.class, () -> BpmnModelUtils.independentDelayedTargets(sequential));
        BpmnModel ends = model("independent", "", "");
        org.flowable.bpmn.model.EndEvent extra = new org.flowable.bpmn.model.EndEvent();
        extra.setId("secondEnd");
        ends.getMainProcess().addFlowElement(extra);
        assertThrows(IllegalArgumentException.class, () -> BpmnModelUtils.independentDelayedTargets(ends));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(named = "BPM_ACCEPTANCE_MODEL", matches = ".+")
    void validatesSuppliedReleaseModelWithIndependentProperty() throws Exception {
        byte[] original = java.nio.file.Files.readAllBytes(java.nio.file.Paths.get(System.getenv("BPM_ACCEPTANCE_MODEL")));
        BpmnModel supplied = BpmnModelUtils.getBpmnModel(original);
        org.flowable.bpmn.model.FlowElement source = supplied.getFlowElement("Activity_1bm8630");
        assertNotNull(source);
        assertTrue(BpmnModelUtils.independentDelayedTargets(supplied).isEmpty());
        org.flowable.bpmn.model.ExtensionElement wrapper = source.getExtensionElements().get("properties").get(0);
        org.flowable.bpmn.model.ExtensionElement property = new org.flowable.bpmn.model.ExtensionElement();
        property.setName("property");
        property.setNamespace(wrapper.getNamespace());
        property.setNamespacePrefix(wrapper.getNamespacePrefix());
        property.addAttribute(new org.flowable.bpmn.model.ExtensionAttribute("name","dispatch_mode"));
        property.addAttribute(new org.flowable.bpmn.model.ExtensionAttribute("value","independent"));
        wrapper.addChildElement(property);
        byte[] enabled = BpmnModelUtils.getBpmnXml(supplied).getBytes(StandardCharsets.UTF_8);
        assertEquals(java.util.Collections.singleton("Activity_1hm504n"),
                BpmnModelUtils.independentDelayedTargets(BpmnModelUtils.getBpmnModel(enabled)));
        org.springframework.test.util.ReflectionTestUtils.invokeMethod(
                new cn.iocoder.yudao.module.bpm.service.definition.BpmModelServiceImpl(),"validateBpmnXml",enabled,
                cn.iocoder.yudao.module.bpm.enums.definition.BpmModelTypeEnum.BPMN.getType());
    }

    @Test void ignoresParallelDefinition() {
        assertTrue(BpmnModelUtils.independentDelayedTargets(model("parallel", "", "<terminateEventDefinition/>")).isEmpty());
    }
}

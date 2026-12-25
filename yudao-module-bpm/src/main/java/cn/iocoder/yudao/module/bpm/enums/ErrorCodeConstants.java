package cn.iocoder.yudao.module.bpm.enums;

import cn.iocoder.yudao.framework.common.exception.ErrorCode;

/**
 * Bpm 错误码枚举类
 * <p>
 * bpm 系统，使用 1-009-000-000 段
 */
public interface ErrorCodeConstants {
    ErrorCode TASK_WITHDRAW_INVALID = new ErrorCode(1_009_007_091, "撤回失败：{}");
    ErrorCode TASK_APPEND_INVALID = new ErrorCode(1_009_007_090, "追加失败：{}");
    ErrorCode TASK_RESTORED_RECIPIENT_DUPLICATE = new ErrorCode(1_009_007_092, "发送失败：该环节（{}）仍有已接收人员，请勿重复选择");

    // ==========  通用流程处理 模块 1-009-000-000 ==========

    // ========== OA 流程模块 1-009-001-000 ==========
    ErrorCode OA_LEAVE_NOT_EXISTS = new ErrorCode(1_009_001_001, "请假申请不存在");
    ErrorCode LEAVE_NOT_EXISTS = new ErrorCode(1_009_020_001, "假期申请审批不存在");
    ErrorCode LEAVE_TIME_OVERLAP = new ErrorCode(1_009_020_002, "请假时间与已有请假记录重叠，请重新选择");
    ErrorCode LEAVE_RECUPERATION_COUNT_EXCEEDED = new ErrorCode(1_009_020_003, "疗养假每年最多申请3次，本年度次数已用完");
    ErrorCode LEAVE_RECUPERATION_DAYS_EXCEEDED = new ErrorCode(1_009_020_004, "疗养假每年合计不超过5天，本年度剩余{}天，本次申请{}天");
    ErrorCode LEAVE_RECUPERATION_DAYS_INVALID = new ErrorCode(1_009_020_005, "疗养假申请天数必须大于0，且以半天为单位");
    ErrorCode RECEIVE_DOC_NOT_EXISTS = new ErrorCode(1_009_021_001,"收文不存在");
    ErrorCode RECEIVE_DOC_EXISTS = new ErrorCode(1_009_021_002,"收文编号重复");
    ErrorCode RECEIVE_DOC_ERROR= new ErrorCode(1_009_021_003,"收文编号格式不正确");
    ErrorCode RECEIVE_DOC_REGISTER_TASK_NOT_ACTIVE = new ErrorCode(1_009_021_004,"当前流程不在来文登记环节，不能发送");
    ErrorCode CONFFLOW_NOT_EXISTS = new ErrorCode(1_009_022_001, "会议报告单不存在");
    ErrorCode CONFFLOW_SUBMIT_REQUIRED = new ErrorCode(1_009_022_002, "会议名称、会议时间、会议地点不能为空");
    ErrorCode CONFFLOW_ALREADY_SUBMITTED = new ErrorCode(1_009_022_003, "会议报告单已发起流程，不能重复提交");
    ErrorCode CONFFLOW_REGISTER_TASK_NOT_ACTIVE = new ErrorCode(1_009_022_004, "当前流程不在科室登记环节，不能发送");
    ErrorCode TIME_EXPLAIN_NOT_EXISTS = new ErrorCode(1_009_023_001, "外出请假补假不存在");
    ErrorCode TIME_EXPLAIN_TIME_INVALID = new ErrorCode(1_009_023_002, "公出开始、结束时间不能为空，且结束时间不能早于开始时间");
    ErrorCode XZFY_NOT_EXISTS = new ErrorCode(1_009_024_001, "行政复议不存在");
    ErrorCode XZSS_NOT_EXISTS = new ErrorCode(1_009_025_001, "行政诉讼不存在");
    ErrorCode SEND_DOC_NOT_EXISTS = new ErrorCode(1_009_026_001, "发文不存在");

    ErrorCode FILE_EXCHANGE_NOT_EXISTS = new ErrorCode(1_009_027_001, "文件交换不存在");

    ErrorCode LAND_NOT_EXISTS = new ErrorCode(1_009_028_001, "土地用途认定办件不存在");
    ErrorCode LAND_REGISTER_NOT_ACTIVE = new ErrorCode(1_009_028_002, "当前办件不在本人登记环节，不能修改或重复发送");
    ErrorCode LAND_ACCESS_DENIED = new ErrorCode(1_009_028_003, "无权操作该土地用途认定办件");
    ErrorCode LAND_ASSIGNEES_INVALID = new ErrorCode(1_009_028_004, "请选择当前流程可发送节点候选范围内的有效办理人，并遵守单选限制");
    ErrorCode LAND_DELETE_REASON_REQUIRED = new ErrorCode(1_009_028_006, "删除原因不能为空");
    ErrorCode LAND_CANNOT_DELETE = new ErrorCode(1_009_028_007, "该办件已取消或作废，不能重复删除");
    ErrorCode LAND_ATTACHMENT_INVALID = new ErrorCode(1_009_028_005, "附件不存在或无权关联，请重新上传");

    // ========== 流程模型 1-009-002-000 ==========
    ErrorCode MODEL_KEY_EXISTS = new ErrorCode(1_009_002_000, "已经存在流程标识为【{}】的流程");
    ErrorCode MODEL_NOT_EXISTS = new ErrorCode(1_009_002_001, "流程模型不存在");
    ErrorCode MODEL_KEY_VALID = new ErrorCode(1_009_002_002, "流程标识格式不正确，需要以字母或下划线开头，后接任意字母、数字、中划线、下划线、句点！");
    ErrorCode MODEL_DEPLOY_FAIL_FORM_NOT_CONFIG = new ErrorCode(1_009_002_003, "部署流程失败，原因：流程表单未配置，请点击【修改流程】按钮进行配置");
    ErrorCode MODEL_DEPLOY_FAIL_TASK_CANDIDATE_NOT_CONFIG = new ErrorCode(1_009_002_004, "部署流程失败，" +
            "原因：用户任务({})未配置审批人，请点击【流程设计】按钮，选择该它的【任务（审批人）】进行配置");
    ErrorCode MODEL_DEPLOY_FAIL_BPMN_START_EVENT_NOT_EXISTS = new ErrorCode(1_009_002_005, "部署流程失败，原因：BPMN 流程图中，没有开始事件");
    ErrorCode MODEL_DEPLOY_FAIL_BPMN_USER_TASK_NAME_NOT_EXISTS = new ErrorCode(1_009_002_006, "部署流程失败，原因：BPMN 流程图中，用户任务({})的名字不存在");
    ErrorCode MODEL_UPDATE_FAIL_NOT_MANAGER = new ErrorCode(1_009_002_007, "操作流程失败，原因：你不是该流程({})的管理员");
    ErrorCode MODEL_DEPLOY_FAIL_FIRST_USER_TASK_CANDIDATE_STRATEGY_ERROR = new ErrorCode(1_009_002_008, "部署流程失败，原因：首个任务({})的审批人不能是【审批人自选】");

    // ========== 流程定义 1-009-003-000 ==========
    ErrorCode PROCESS_DEFINITION_KEY_NOT_MATCH = new ErrorCode(1_009_003_000, "流程定义的标识期望是({})，当前是({})，请修改 BPMN 流程图");
    ErrorCode PROCESS_DEFINITION_NAME_NOT_MATCH = new ErrorCode(1_009_003_001, "流程定义的名字期望是({})，当前是({})，请修改 BPMN 流程图");
    ErrorCode PROCESS_DEFINITION_NOT_EXISTS = new ErrorCode(1_009_003_002, "流程定义不存在");
    ErrorCode PROCESS_DEFINITION_IS_SUSPENDED = new ErrorCode(1_009_003_003, "流程定义处于挂起状态");

    // ========== 流程实例 1-009-004-000 ==========
    ErrorCode PROCESS_INSTANCE_NOT_EXISTS = new ErrorCode(1_009_004_000, "流程实例不存在");
    ErrorCode PROCESS_INSTANCE_CANCEL_FAIL_NOT_EXISTS = new ErrorCode(1_009_004_001, "流程取消失败，流程不处于运行中");
    ErrorCode PROCESS_INSTANCE_CANCEL_FAIL_NOT_SELF = new ErrorCode(1_009_004_002, "流程取消失败，该流程不是你发起的");
    ErrorCode PROCESS_INSTANCE_START_USER_SELECT_ASSIGNEES_NOT_CONFIG = new ErrorCode(1_009_004_003, "任务({})的候选人未配置");
    ErrorCode PROCESS_INSTANCE_START_USER_SELECT_ASSIGNEES_NOT_EXISTS = new ErrorCode(1_009_004_004, "任务({})的候选人({})不存在");
    ErrorCode PROCESS_INSTANCE_START_USER_CAN_START = new ErrorCode(1_009_004_005, "发起流程失败，你没有权限发起该流程");
    ErrorCode PROCESS_INSTANCE_CANCEL_FAIL_NOT_ALLOW = new ErrorCode(1_009_004_005, "流程取消失败，该流程不允许取消");
    ErrorCode PROCESS_INSTANCE_HTTP_CALL_ERROR = new ErrorCode(1_009_004_006, "流程 Http 请求调用失败");
    ErrorCode PROCESS_INSTANCE_APPROVE_USER_SELECT_ASSIGNEES_NOT_CONFIG = new ErrorCode(1_009_004_007, "下一个任务({})的审批人未配置");
    ErrorCode PROCESS_INSTANCE_CANCEL_CHILD_FAIL_NOT_ALLOW = new ErrorCode(1_009_004_008, "子流程取消失败，子流程不允许取消");
    ErrorCode PROCESS_INSTANCE_NOT_END = new ErrorCode(1_009_004_009, "任务({})的下一节点不是主流程结束节点，不支持批量办结");
    ErrorCode PROCESS_INSTANCE_APPROVE_USER_SELECT_ASSIGNEES_IS_HAVE = new ErrorCode(1_009_004_010, "所选的({})的办理人已在办理该任务");
    ErrorCode PROCESS_INSTANCE_CANCEL_FAIL_NEXT_NODE_APPROVED = new ErrorCode(1_009_004_011, "后续节点已被审批，无法撤销流程");

    // ========== 流程任务 1-009-005-000 ==========
    ErrorCode TASK_OPERATE_FAIL_ASSIGN_NOT_SELF = new ErrorCode(1_009_005_001, "操作失败，原因：该任务的审批人不是你");
    ErrorCode TASK_NOT_EXISTS = new ErrorCode(1_009_005_002, "流程任务不存在");
    ErrorCode TASK_IS_PENDING = new ErrorCode(1_009_005_003, "当前任务处于挂起状态，不能操作");
    ErrorCode TASK_TARGET_NODE_NOT_EXISTS = new ErrorCode(1_009_005_004, " 目标节点不存在");
    ErrorCode TASK_RETURN_INVALID = new ErrorCode(1_009_007_093, "退回失败：{}");
    ErrorCode TASK_RETURN_FAIL_SOURCE_TARGET_ERROR = new ErrorCode(1_009_005_006, "退回任务失败，目标节点是在并行网关上或非同一路线上，不可跳转");
    ErrorCode TASK_DELEGATE_FAIL_USER_REPEAT = new ErrorCode(1_009_005_007, "任务委派失败，委派人和当前审批人为同一人");
    ErrorCode TASK_DELEGATE_FAIL_USER_NOT_EXISTS = new ErrorCode(1_009_005_008, "任务委派失败，被委派人不存在");
    ErrorCode TASK_SIGN_CREATE_USER_NOT_EXIST = new ErrorCode(1_009_005_009, "任务加签：选择的用户不存在");
    ErrorCode TASK_SIGN_CREATE_TYPE_ERROR = new ErrorCode(1_009_005_010, "任务加签：当前任务已经{}，不能{}");
    ErrorCode TASK_SIGN_CREATE_USER_REPEAT = new ErrorCode(1_009_005_011, "任务加签失败，加签人与现有审批人[{}]重复");
    ErrorCode TASK_SIGN_DELETE_NO_PARENT = new ErrorCode(1_009_005_012, "任务减签失败，被减签的任务必须是通过加签生成的任务");
    ErrorCode TASK_TRANSFER_FAIL_USER_REPEAT = new ErrorCode(1_009_005_013, "任务转办失败，转办人和当前审批人为同一人");
    ErrorCode TASK_TRANSFER_FAIL_USER_NOT_EXISTS = new ErrorCode(1_009_005_014, "任务转办失败，转办人不存在");
    ErrorCode TASK_SIGNATURE_NOT_EXISTS = new ErrorCode(1_009_005_015, "签名不能为空！");
    ErrorCode TASK_REASON_REQUIRE = new ErrorCode(1_009_005_016, "审批意见不能为空！");
    ErrorCode TASK_WITHDRAW_FAIL_PROCESS_NOT_RUNNING = new ErrorCode(1_009_005_017, "撤回失败，流程实例未运行！");
    ErrorCode TASK_WITHDRAW_FAIL_TASK_NOT_EXISTS = new ErrorCode(1_009_005_018, "撤回失败，未查询到用户已办任务！");
    ErrorCode TASK_WITHDRAW_FAIL_NOT_ALLOW = new ErrorCode(1_009_005_019, "撤回失败，此流程不允许撤回操作！");
    ErrorCode TASK_WITHDRAW_FAIL_NEXT_TASK_NOT_ALLOW = new ErrorCode(1_009_005_020, "撤回失败，下一节点不满足撤回条件！");
    ErrorCode TASK_WITHDRAW_FAIL_NEXT_TASK_NOT_DOUBLE= new ErrorCode(1_009_005_021, "同环节加签表示当前环节尚未结束，不能同时选择【向下一环节流转】！");
    ErrorCode TASK_CLAIM_FAIL_ASSIGNED = new ErrorCode(1_009_005_022, "认领失败，该任务已被其他人认领");
    ErrorCode TASK_CLAIM_FAIL_NOT_CANDIDATE = new ErrorCode(1_009_005_023, "认领失败，你不是该任务的候选办理人");
    ErrorCode TASK_WITHDRAW_FAIL_ALREADY_RUNNING = new ErrorCode(1_009_005_024, "撤回失败：您在该环节已有运行中的任务，无需重复撤回");
    ErrorCode TASK_WITHDRAW_FAIL_DOWNSTREAM_APPROVED = new ErrorCode(1_009_005_025, "撤回失败：下游已有节点完成办理，流程已部分流转，禁止撤回！");

    // ========== 动态表单模块 1-009-010-000 ==========
    ErrorCode FORM_NOT_EXISTS = new ErrorCode(1_009_010_000, "动态表单不存在");
    ErrorCode FORM_FIELD_REPEAT = new ErrorCode(1_009_010_001, "表单项({}) 和 ({}) 使用了相同的字段名({})");

    // ========== 用户组模块 1-009-011-000 ==========
    ErrorCode USER_GROUP_COPY_SOURCE_CHANGED = new ErrorCode(1_009_011_002, "来源用户的用户组已变化，请重新打开复制窗口");
    ErrorCode USER_GROUP_NOT_EXISTS = new ErrorCode(1_009_011_000, "用户分组不存在");
    ErrorCode USER_GROUP_IS_DISABLE = new ErrorCode(1_009_011_001, "名字为【{}】的用户分组已被禁用");

    // ========== 用户组模块 1-009-012-000 ==========
    ErrorCode CATEGORY_NOT_EXISTS = new ErrorCode(1_009_012_000, "流程分类不存在");
    ErrorCode CATEGORY_NAME_DUPLICATE = new ErrorCode(1_009_012_001, "流程分类名字【{}】重复");
    ErrorCode CATEGORY_CODE_DUPLICATE = new ErrorCode(1_009_012_002, "流程分类编码【{}】重复");
    ErrorCode CATEGORY_DELETE_FAIL_MODEL_USED = new ErrorCode(1_009_012_003, "删除失败，流程分类【{}】已被流程模型使用，请先删除对应的流程模型");

    // ========== BPM 流程监听器 1-009-013-000 ==========
    ErrorCode PROCESS_LISTENER_NOT_EXISTS = new ErrorCode(1_009_013_000, "流程监听器不存在");
    ErrorCode PROCESS_LISTENER_CLASS_NOT_FOUND = new ErrorCode(1_009_013_001, "流程监听器类({})不存在");
    ErrorCode PROCESS_LISTENER_CLASS_IMPLEMENTS_ERROR = new ErrorCode(1_009_013_002, "流程监听器类({})没有实现接口({})");
    ErrorCode PROCESS_LISTENER_EXPRESSION_INVALID = new ErrorCode(1_009_013_003, "流程监听器表达式({})不合法");

    // ========== BPM 流程表达式 1-009-014-000 ==========
    ErrorCode PROCESS_EXPRESSION_NOT_EXISTS = new ErrorCode(1_009_014_000, "流程表达式不存在");


    ErrorCode COMMENT_ATTACH_NOT_EXISTS = new ErrorCode(1_009_015_000, "评论附件不存在");
    ErrorCode COMMENT_ATTACH_ACCESS_DENIED = new ErrorCode(1_009_015_001, "无权操作当前环节附件");

}

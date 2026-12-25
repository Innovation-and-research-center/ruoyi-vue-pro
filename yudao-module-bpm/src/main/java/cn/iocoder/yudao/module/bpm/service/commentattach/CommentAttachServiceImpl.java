package cn.iocoder.yudao.module.bpm.service.commentattach;

import cn.hutool.core.collection.CollUtil;
import cn.hutool.core.util.StrUtil;
import cn.iocoder.yudao.framework.common.pojo.PageResult;
import cn.iocoder.yudao.framework.common.util.object.BeanUtils;
import cn.iocoder.yudao.module.bpm.controller.admin.commentattach.vo.CommentAttachPageReqVO;
import cn.iocoder.yudao.module.bpm.controller.admin.commentattach.vo.CommentAttachSaveReqVO;
import cn.iocoder.yudao.module.bpm.dal.dataobject.commentattach.CommentAttachDO;
import cn.iocoder.yudao.module.bpm.dal.dataobject.confflow.ConfflowDO;
import cn.iocoder.yudao.module.bpm.dal.dataobject.receivedoc.ReceiveDocDO;
import cn.iocoder.yudao.module.bpm.dal.dataobject.xzfy.XzfyDO;
import cn.iocoder.yudao.module.bpm.dal.dataobject.xzss.XzssDO;
import cn.iocoder.yudao.module.bpm.dal.mysql.commentattach.CommentAttachMapper;
import cn.iocoder.yudao.module.bpm.dal.mysql.confflow.ConfflowMapper;
import cn.iocoder.yudao.module.bpm.dal.mysql.receivedoc.ReceiveDocMapper;
import cn.iocoder.yudao.module.bpm.dal.mysql.xzfy.XzfyMapper;
import cn.iocoder.yudao.module.bpm.dal.mysql.xzss.XzssMapper;
import cn.iocoder.yudao.module.bpm.service.land.LandTaskAttachmentService;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import org.flowable.engine.TaskService;
import org.flowable.task.api.DelegationState;
import org.flowable.task.api.Task;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.validation.annotation.Validated;

import javax.annotation.Resource;
import java.util.List;
import java.util.Objects;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.exception;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.convertList;
import static cn.iocoder.yudao.framework.common.util.collection.CollectionUtils.diffList;
import static cn.iocoder.yudao.framework.security.core.util.SecurityFrameworkUtils.getLoginUserId;
import static cn.iocoder.yudao.module.bpm.enums.ErrorCodeConstants.*;

/**
 * 评论附件 Service 实现类
 *
 * @author 管理员
 */
@Service
@Validated
public class CommentAttachServiceImpl implements CommentAttachService {

    public static final String DOC_TYPE_RECEIVE_DOC = "RECEIVE_DOC";
    public static final String DOC_TYPE_CONFFLOW = "CONFFLOW";
    public static final String DOC_TYPE_XZFY = "XZFY";
    public static final String DOC_TYPE_XZSS = "XZSS";

    @Resource
    private CommentAttachMapper commentAttachMapper;

    @Resource
    private LandTaskAttachmentService landTaskAttachmentService;

    @Resource
    private TaskService flowableTaskService;

    @Resource
    private ReceiveDocMapper receiveDocMapper;

    @Resource
    private ConfflowMapper confflowMapper;

    @Resource
    private XzfyMapper xzfyMapper;

    @Resource
    private XzssMapper xzssMapper;

    @Override
    public Long createCommentAttach(CommentAttachSaveReqVO createReqVO) {
        if (LandTaskAttachmentService.DOC_TYPE.equals(createReqVO.getDocType())) {
            throw exception(LAND_ACCESS_DENIED);
        }
        Long loginUserId = getLoginUserId();
        if (StrUtil.isNotBlank(createReqVO.getTaskId())) {
            requireActiveTaskAssignee(loginUserId, createReqVO.getTaskId(),
                    createReqVO.getDocType(), createReqVO.getDocId());
        }
        CommentAttachDO commentAttach = BeanUtils.toBean(createReqVO, CommentAttachDO.class);
        if (loginUserId != null && StrUtil.isBlank(commentAttach.getCreator())) {
            commentAttach.setCreator(String.valueOf(loginUserId));
        }
        commentAttachMapper.insert(commentAttach);
        return commentAttach.getId();
    }

    @Override
    public void updateCommentAttach(CommentAttachSaveReqVO updateReqVO) {
        CommentAttachDO existing = validateCommentAttachExists(updateReqVO.getId());
        if (LandTaskAttachmentService.DOC_TYPE.equals(updateReqVO.getDocType())
                || LandTaskAttachmentService.DOC_TYPE.equals(existing.getDocType())) {
            throw exception(LAND_ACCESS_DENIED);
        }
        Long loginUserId = getLoginUserId();
        if (StrUtil.isNotBlank(existing.getTaskId())) {
            validateTaskAttachmentOwner(loginUserId, existing);
        }
        if (StrUtil.isNotBlank(updateReqVO.getTaskId())) {
            requireActiveTaskAssignee(loginUserId, updateReqVO.getTaskId(),
                    StrUtil.blankToDefault(updateReqVO.getDocType(), existing.getDocType()),
                    StrUtil.blankToDefault(updateReqVO.getDocId(), existing.getDocId()));
        }
        CommentAttachDO updateObj = BeanUtils.toBean(updateReqVO, CommentAttachDO.class);
        commentAttachMapper.updateById(updateObj);
    }

    @Override
    public void deleteCommentAttach(Long id) {
        CommentAttachDO existing = validateCommentAttachExists(id);
        if (LandTaskAttachmentService.DOC_TYPE.equals(existing.getDocType())) {
            landTaskAttachmentService.delete(getLoginUserId(), id);
            return;
        }
        if (StrUtil.isNotBlank(existing.getTaskId())) {
            validateTaskAttachmentOwner(getLoginUserId(), existing);
        }
        commentAttachMapper.deleteById(id);
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void deleteCommentAttachListByIds(List<Long> ids) {
        Long loginUserId = getLoginUserId();
        for (CommentAttachDO attachment : commentAttachMapper.selectBatchIds(ids)) {
            if (LandTaskAttachmentService.DOC_TYPE.equals(attachment.getDocType())) {
                throw exception(LAND_ACCESS_DENIED);
            }
            if (StrUtil.isNotBlank(attachment.getTaskId())) {
                validateTaskAttachmentOwner(loginUserId, attachment);
            }
        }
        commentAttachMapper.deleteByIds(ids);
    }

    private CommentAttachDO validateCommentAttachExists(Long id) {
        CommentAttachDO existing = id == null ? null : commentAttachMapper.selectById(id);
        if (existing == null) {
            throw exception(COMMENT_ATTACH_NOT_EXISTS);
        }
        return existing;
    }

    private void validateTaskAttachmentOwner(Long userId, CommentAttachDO attachment) {
        requireActiveTaskAssignee(userId, attachment.getTaskId(), attachment.getDocType(), attachment.getDocId());
        if (StrUtil.isNotBlank(attachment.getCreator()) && !String.valueOf(userId).equals(attachment.getCreator())) {
            throw exception(COMMENT_ATTACH_ACCESS_DENIED);
        }
    }

    private Task requireActiveTaskAssignee(Long userId, String taskId, String docType, String docId) {
        if (userId == null || StrUtil.isBlank(taskId) || flowableTaskService == null) {
            throw exception(COMMENT_ATTACH_ACCESS_DENIED);
        }
        Task task = flowableTaskService.createTaskQuery().taskId(taskId).active().singleResult();
        if (task == null
                || !String.valueOf(userId).equals(task.getAssignee())
                || task.getDelegationState() == DelegationState.PENDING) {
            throw exception(COMMENT_ATTACH_ACCESS_DENIED);
        }
        String expectedProcessInstanceId = resolveBusinessProcessInstanceId(docType, docId);
        if (expectedProcessInstanceId != null && !Objects.equals(expectedProcessInstanceId, task.getProcessInstanceId())) {
            throw exception(COMMENT_ATTACH_ACCESS_DENIED);
        }
        return task;
    }

    private String resolveBusinessProcessInstanceId(String docType, String docId) {
        if (StrUtil.isBlank(docType) || StrUtil.isBlank(docId)) {
            return null;
        }
        if (DOC_TYPE_RECEIVE_DOC.equalsIgnoreCase(docType) && receiveDocMapper != null) {
            Long id = parsePositiveLong(docId);
            ReceiveDocDO doc = id == null ? null : receiveDocMapper.selectById(id);
            if (doc == null) {
                throw exception(COMMENT_ATTACH_ACCESS_DENIED);
            }
            return doc.getProcessInstanceId();
        }
        if (DOC_TYPE_CONFFLOW.equalsIgnoreCase(docType) && confflowMapper != null) {
            Long id = parsePositiveLong(docId);
            ConfflowDO doc = id == null ? null : confflowMapper.selectById(id);
            if (doc == null) {
                throw exception(COMMENT_ATTACH_ACCESS_DENIED);
            }
            return doc.getProcessInstanceId();
        }
        if (DOC_TYPE_XZFY.equalsIgnoreCase(docType) && xzfyMapper != null) {
            XzfyDO doc = xzfyMapper.selectOne(new LambdaQueryWrapper<XzfyDO>().eq(XzfyDO::getXmGuid, docId));
            if (doc == null) {
                throw exception(COMMENT_ATTACH_ACCESS_DENIED);
            }
            return doc.getProcessInstanceId();
        }
        if (DOC_TYPE_XZSS.equalsIgnoreCase(docType) && xzssMapper != null) {
            XzssDO doc = xzssMapper.selectOne(new LambdaQueryWrapper<XzssDO>().eq(XzssDO::getXmGuid, docId));
            if (doc == null) {
                throw exception(COMMENT_ATTACH_ACCESS_DENIED);
            }
            return doc.getProcessInstanceId();
        }
        return null;
    }

    private Long parsePositiveLong(String value) {
        try {
            long id = Long.parseLong(value);
            return id > 0 ? id : null;
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    @Override
    public CommentAttachDO getCommentAttach(Long id) {
        CommentAttachDO attachment = commentAttachMapper.selectById(id);
        if (attachment != null && LandTaskAttachmentService.DOC_TYPE.equals(attachment.getDocType())) {
            landTaskAttachmentService.validateRead(getLoginUserId(), attachment.getDocId());
        }
        return attachment;
    }

    @Override
    public PageResult<CommentAttachDO> getCommentAttachPage(CommentAttachPageReqVO pageReqVO) {
        PageResult<CommentAttachDO> page = commentAttachMapper.selectPage(pageReqVO);
        page.getList().stream().filter(a -> LandTaskAttachmentService.DOC_TYPE.equals(a.getDocType()))
                .map(CommentAttachDO::getDocId).distinct()
                .forEach(docId -> landTaskAttachmentService.validateRead(getLoginUserId(), docId));
        return page;
    }

    @Override
    @Transactional(rollbackFor = Exception.class)
    public void saveCommentAttachList(String docId, String docType, List<CommentAttachDO> list) {
        if (LandTaskAttachmentService.DOC_TYPE.equals(docType)) {
            throw exception(LAND_ACCESS_DENIED);
        }
        // 未传 fileList 或为 null 表示本次更新不修改主附件，避免误删已有主附件
        if (list == null) {
            return;
        }

        // 主表单仅维护基础附件（taskId 为空），与各节点办理附件隔离
        list.forEach(o -> o.setDocId(docId).setDocType(docType).setTaskId(null).clean());

        List<CommentAttachDO> oldList = commentAttachMapper.selectList(
                new LambdaQueryWrapper<CommentAttachDO>()
                        .eq(CommentAttachDO::getDocId, docId)
                        .eq(CommentAttachDO::getDocType, docType)
                        .and(w -> w.isNull(CommentAttachDO::getTaskId).or().eq(CommentAttachDO::getTaskId, ""))
        );

        List<List<CommentAttachDO>> diffList = diffList(oldList, list, (oldVal, newVal) -> {
            boolean same = cn.hutool.core.util.ObjectUtil.equal(oldVal.getId(), newVal.getId());
            if (same) {
                newVal.setId(oldVal.getId()).clean();
            }
            return same;
        });

        if (CollUtil.isNotEmpty(diffList.get(0))) {
            commentAttachMapper.insertBatch(diffList.get(0));
        }
        if (CollUtil.isNotEmpty(diffList.get(1))) {
            commentAttachMapper.updateBatch(diffList.get(1));
        }
        if (CollUtil.isNotEmpty(diffList.get(2))) {
            commentAttachMapper.deleteByIds(convertList(diffList.get(2), CommentAttachDO::getId));
        }
    }

    @Override
    public List<CommentAttachDO> getCommentAttachList(String docId, String docType) {
        if (LandTaskAttachmentService.DOC_TYPE.equals(docType)) {
            landTaskAttachmentService.validateRead(getLoginUserId(), docId);
        }
        return commentAttachMapper.selectList(
                new LambdaQueryWrapper<CommentAttachDO>()
                        .eq(CommentAttachDO::getDocId, docId)
                        .eq(CommentAttachDO::getDocType, docType)
                        .eq(CommentAttachDO::getDeleted, false)
                        .orderByAsc(CommentAttachDO::getCreateTime, CommentAttachDO::getId)
        );
    }

    @Override
    public void deleteCommentAttach(String docId, String docType) {
        if (LandTaskAttachmentService.DOC_TYPE.equals(docType)) {
            throw exception(LAND_ACCESS_DENIED);
        }
        commentAttachMapper.delete(
                new LambdaQueryWrapper<CommentAttachDO>()
                        .eq(CommentAttachDO::getDocId, docId)
                        .eq(CommentAttachDO::getDocType, docType)
        );
    }

}

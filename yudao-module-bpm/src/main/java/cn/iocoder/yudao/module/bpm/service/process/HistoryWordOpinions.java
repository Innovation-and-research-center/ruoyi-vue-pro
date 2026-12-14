package cn.iocoder.yudao.module.bpm.service.process;

import cn.hutool.core.date.DateUtil;
import cn.hutool.core.util.StrUtil;
import cn.hutool.http.HtmlUtil;
import cn.iocoder.yudao.module.bpm.controller.admin.receivedoc.vo.PdfCommentInfo;
import cn.iocoder.yudao.module.bpm.service.process.BpmProcessWordServiceImpl.CommentCategory;

import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static cn.iocoder.yudao.framework.common.exception.util.ServiceExceptionUtil.invalidParamException;
import static cn.iocoder.yudao.module.bpm.service.process.BpmProcessWordServiceImpl.CommentCategory.*;

/** 旧系统的意见栏代码只在相应表单内有意义。 */
final class HistoryWordOpinions {
    private static final Map<String, Map<String, CommentCategory>> COLUMNS = new HashMap<>();

    static {
        Map<String, CommentCategory> receive = new HashMap<>();
        register(receive, NIBAN, "DIRECTOR");
        register(receive, PISHI, "FUGLE");
        register(receive, VICE_LEADER, "DealInfo");
        register(receive, LEADER_OPINION, "DealInfo2");
        register(receive, REVIEWER, "Comment");
        COLUMNS.put("receive_doc", receive);

        Map<String, CommentCategory> meeting = new HashMap<>();
        register(meeting, DEPT_HEAD, "DIRECTOR", "tybm");
        register(meeting, VICE_LEADER, "FUGLE", "fgld");
        register(meeting, MAIN_LEADER, "DealInfo", "zyld", "zgld");
        register(meeting, REVIEWER, "Comment");
        COLUMNS.put("confflow", meeting);

        Map<String, CommentCategory> leave = new HashMap<>();
        register(leave, DEPT_HEAD, "unitOpinion", "DEPT_DIRECTOR");
        register(leave, OFFICE, "jbgsOpinion", "cwfjzOpinion", "JUB_DIRECTOR", "CORE_DIRECTOR");
        register(leave, VICE_LEADER, "fjzOpinion", "CHARGE_DIRECTOR");
        register(leave, MAIN_LEADER, "jzOpinion", "JUZ_DIRECTOR");
        COLUMNS.put("leave", leave);

        Map<String, CommentCategory> out = new HashMap<>();
        register(out, DEPT_HEAD, "deptDirectorIdea", "DEPT_DIRECTOR");
        register(out, OFFICE, "jubDirectorIdea", "JUB_DIRECTOR");
        register(out, VICE_LEADER, "chargeDirectorIdea", "coreDirectorIdea", "CHARGE_DIRECTOR", "CORE_DIRECTOR");
        register(out, MAIN_LEADER, "juzDirectorIdea", "JUZ_DIRECTOR");
        COLUMNS.put("time_explain", out);
    }

    private HistoryWordOpinions() {}

    private static void register(Map<String, CommentCategory> map, CommentCategory category, String... columns) {
        for (String column : columns) {
            map.put(column, category);
        }
    }

    static String templateKey(String type) {
        switch (type) {
            case "receive_doc": return "receice_doc_v2_copy_copy";
            case "confflow": return "conference_report";
            case "leave": return "oa_leave";
            case "time_explain": return "oa_out";
            default: throw invalidParamException("该类型的历史流程暂无打印模板");
        }
    }

    static void collect(String type, Map<String, Object> detail, Map<CommentCategory, List<PdfCommentInfo>> groups) {
        Map<String, CommentCategory> columns = COLUMNS.get(type);
        for (Map<?, ?> row : rows(detail.get("comments"))) {
            String content = plainText(row.get("commentDetail"));
            if (content.isEmpty()) continue;
            String column = text(row, "formMultiRecordName", "recordName");
            CommentCategory category = columns.get(column);
            if (category == null) category = categoryByName(type, column);
            groups.get(category).add(new PdfCommentInfo(content, text(row, "userName"), date(row.get("commentDate"))));
        }
        // 部分历史意见仅随活动归档。只补入实际签署的记录，排除开始、登记和备案动作。
        for (Map<?, ?> row : rows(detail.get("records"))) {
            String name = text(row, "name", "actinstName");
            String content = plainText(text(row, "comment", "actinstComment", "reason"));
            if (content.isEmpty() || "StartEvent".equals(text(row, "id"))
                    || "1".equals(text(row, "status")) || name.contains("备案")
                    || "系统自动完成来文登记".equals(content) || "提交业务表单并完成登记".equals(content)) continue;
            CommentCategory category = categoryByName(type, name);
            if (category == OTHER && name.isEmpty()) continue;
            Date end = date(row.get("endTime"));
            PdfCommentInfo info = new PdfCommentInfo(content, text(row, "transactor", "userName"), end);
            List<PdfCommentInfo> section = groups.get(category);
            if (!section.contains(info)) section.add(info);
        }
        Comparator<PdfCommentInfo> byDate = Comparator.comparing(PdfCommentInfo::getCommentDate,
                Comparator.nullsLast(Comparator.naturalOrder()));
        groups.values().forEach(list -> list.sort(byDate));
    }

    private static CommentCategory categoryByName(String type, String name) {
        if (name.contains("拟办")) return NIBAN;
        if ("领导意见".equals(name) && "receive_doc".equals(type)) return LEADER_OPINION;
        if (name.contains("分管") || name.contains("副局长") || name.contains("局领导")) return VICE_LEADER;
        if (name.contains("局长") || name.contains("主要领导")) return "receive_doc".equals(type) ? PISHI : MAIN_LEADER;
        if (name.contains("负责人") || name.contains("部门经理")) return DEPT_HEAD;
        if (name.contains("阅办") || name.contains("传阅") || name.contains("全局阅")
                || name.contains("主办") || name.contains("协办") || name.contains("转发")) return REVIEWER;
        if (name.contains("办公室")) return OFFICE;
        return OTHER;
    }

    static String text(Map<?, ?> values, String... keys) {
        for (String key : keys) {
            Object value = values.get(key);
            if (value != null && StrUtil.isNotBlank(value.toString())) return value.toString().trim();
        }
        return "";
    }

    static String plainText(Object value) {
        if (value == null) return "";
        String text = value.toString().replaceAll("(?i)<br\\s*/?>|</(?:p|div|li)>", "\n");
        return HtmlUtil.unescape(HtmlUtil.cleanHtmlTag(text)).replace('\u00a0', ' ').trim();
    }

    static Date date(Object value) {
        if (value == null) return null;
        if (value instanceof Date) return (Date) value;
        if (value instanceof LocalDateTime) {
            return Date.from(((LocalDateTime) value).atZone(ZoneId.systemDefault()).toInstant());
        }
        String text = value.toString();
        try {
            if (text.matches("\\d{10}|\\d{13}")) {
                long timestamp = Long.parseLong(text);
                return new Date(text.length() == 10 ? timestamp * 1000 : timestamp);
            }
            return DateUtil.parse(text);
        } catch (IllegalArgumentException | cn.hutool.core.date.DateException ignored) {
            return null;
        }
    }

    static String attachmentNames(Object value) {
        return rows(value).stream().map(row -> text(row, "fileName", "filename"))
                .filter(StrUtil::isNotEmpty).collect(Collectors.joining("、"));
    }

    private static List<Map<?, ?>> rows(Object value) {
        if (!(value instanceof List)) return Collections.emptyList();
        List<Map<?, ?>> rows = new ArrayList<>();
        for (Object item : (List<?>) value) {
            if (item instanceof Map) rows.add((Map<?, ?>) item);
        }
        return rows;
    }
}

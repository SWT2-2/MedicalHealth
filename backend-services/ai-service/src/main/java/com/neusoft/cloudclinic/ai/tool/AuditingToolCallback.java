package com.neusoft.cloudclinic.ai.tool;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.function.Function;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

/**
 * Audit decorator for Spring AI tool callbacks.
 *
 * <p>All Spring AI {@link ToolCallback} methods are strictly delegated. The audited input and
 * output summaries mask personal names, mobile phone numbers and resident id-card numbers, and
 * are truncated to at most {@value #MAX_SUMMARY_LENGTH} characters.</p>
 */
public final class AuditingToolCallback implements ToolCallback {

    public static final int MAX_SUMMARY_LENGTH = 512;

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private static final Set<String> NAME_KEYS = Set.of(
            "name", "fullname", "realname", "patientname", "doctorname", "staffname", "employeename",
            "username", "nickname", "contactname", "姓名", "患者姓名", "医生姓名", "联系人", "联系人姓名");
    private static final Set<String> PHONE_KEYS = Set.of(
            "phone", "mobile", "tel", "telephone", "phonenumber", "contactphone", "cellphone",
            "手机", "手机号", "联系电话", "电话");
    private static final Set<String> ID_CARD_KEYS = Set.of(
            "idcard", "idcardno", "idnumber", "idno", "identitycard", "identityno", "idcardnumber",
            "身份证", "身份证号", "证件号码");

    private static final Pattern TEXT_NAME_PATTERN = Pattern.compile(
            "(?i)(\"(?:fullName|realName|patientName|doctorName|staffName|employeeName|userName|nickname|name|姓名|患者姓名|医生姓名|联系人姓名|联系人)\"\\s*:\\s*\")([^\"]*)(\")");
    private static final Pattern TEXT_NAME_ASSIGNMENT_PATTERN = Pattern.compile(
            "(?i)((?:fullName|realName|patientName|doctorName|staffName|employeeName|userName|nickname|name|姓名|患者姓名|医生姓名|联系人姓名|联系人)\\s*[:=]\\s*)([^\\s,，;；\"\\]}]+)");
    private static final Pattern ID_CARD_18_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{6})(\\d{8})(\\d{3}[0-9Xx])(?![0-9A-Za-z])");
    private static final Pattern ID_CARD_15_PATTERN = Pattern.compile(
            "(?<!\\d)(\\d{6})(\\d{6})(\\d{3})(?!\\d)");
    private static final Pattern PHONE_PATTERN = Pattern.compile("(?<!\\d)(1[3-9]\\d{9})(?!\\d)");

    private final ToolCallback delegate;

    public AuditingToolCallback(ToolCallback delegate) {
        if (delegate == null) {
            throw new IllegalArgumentException("delegate ToolCallback is required");
        }
        this.delegate = delegate;
    }

    public ToolCallback getDelegate() {
        return delegate;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
        return callAudited(toolInput, null, false);
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        return callAudited(toolInput, toolContext, true);
    }

    private String callAudited(String toolInput, ToolContext toolContext, boolean withToolContext) {
        ToolExecutionContext context = resolveContext(toolContext);
        ToolExecutionContext previous = ToolExecutionContext.current();
        boolean switched = context != null;
        if (switched) {
            ToolExecutionContext.setCurrent(context);
        }
        long startedAt = System.nanoTime();
        String toolName = resolveToolName();
        try {
            String result = withToolContext ? delegate.call(toolInput, toolContext) : delegate.call(toolInput);
            recordTrace(context, toolName, toolInput, result, true, startedAt);
            return result;
        } catch (RuntimeException ex) {
            String failure = ex.getClass().getSimpleName()
                    + (ex.getMessage() == null || ex.getMessage().isBlank() ? "" : ": " + ex.getMessage());
            recordTrace(context, toolName, toolInput, failure, false, startedAt);
            throw ex;
        } finally {
            if (switched) {
                if (previous == null) {
                    ToolExecutionContext.clearCurrent();
                } else {
                    ToolExecutionContext.setCurrent(previous);
                }
            }
        }
    }

    private ToolExecutionContext resolveContext(ToolContext toolContext) {
        if (toolContext != null && toolContext.getContext() != null) {
            Object candidate = toolContext.getContext().get(ToolExecutionContext.TOOL_CONTEXT_KEY);
            if (candidate instanceof ToolExecutionContext context) {
                return context;
            }
        }
        return ToolExecutionContext.current();
    }

    private String resolveToolName() {
        try {
            ToolDefinition definition = delegate.getToolDefinition();
            if (definition != null && definition.name() != null && !definition.name().isBlank()) {
                return definition.name();
            }
        } catch (RuntimeException ex) {
            // Fall back to the delegate class name so audit recording never masks the real failure.
        }
        return delegate.getClass().getSimpleName();
    }

    private void recordTrace(ToolExecutionContext context, String toolName, String toolInput, String result,
            boolean success, long startedAt) {
        if (context == null) {
            return;
        }
        long durationMs = Math.max(0L, TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startedAt));
        context.recordTrace(new ToolCallTrace(toolName, summarize(toolInput), summarize(result), success, durationMs));
    }

    public static String summarize(String raw) {
        String sanitized = sanitize(raw);
        if (sanitized.length() <= MAX_SUMMARY_LENGTH) {
            return sanitized;
        }
        return sanitized.substring(0, MAX_SUMMARY_LENGTH - 3) + "...";
    }

    public static String sanitize(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        return maskJsonIfPossible(raw);
    }

    private static String maskJsonIfPossible(String raw) {
        String trimmed = raw.trim();
        if (!(trimmed.startsWith("{") || trimmed.startsWith("["))) {
            return maskTextPatterns(raw);
        }
        try {
            Object parsed = OBJECT_MAPPER.readValue(trimmed, Object.class);
            Object masked = maskJsonValue(parsed);
            return OBJECT_MAPPER.writeValueAsString(masked);
        } catch (Exception ex) {
            return maskTextPatterns(raw);
        }
    }

    private static Object maskJsonValue(Object value) {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> masked = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                String key = String.valueOf(entry.getKey());
                Object item = entry.getValue();
                String normalizedKey = normalizeKey(key);
                if (item instanceof String || item instanceof Number) {
                    String text = String.valueOf(item);
                    if (NAME_KEYS.contains(normalizedKey)) {
                        masked.put(key, maskName(text));
                        continue;
                    }
                    if (PHONE_KEYS.contains(normalizedKey)) {
                        masked.put(key, maskPhone(text));
                        continue;
                    }
                    if (ID_CARD_KEYS.contains(normalizedKey)) {
                        masked.put(key, maskIdCard(text));
                        continue;
                    }
                }
                masked.put(key, maskJsonValue(item));
            }
            return masked;
        }
        if (value instanceof List<?> list) {
            List<Object> masked = new ArrayList<>(list.size());
            for (Object item : list) {
                masked.add(maskJsonValue(item));
            }
            return masked;
        }
        if (value instanceof String text) {
            return maskTextPatterns(text);
        }
        return value;
    }

    private static String normalizeKey(String key) {
        return key == null ? "" : key.toLowerCase(Locale.ROOT).replace("_", "").replace("-", "").replace(" ", "");
    }

    private static String maskTextPatterns(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        String masked = replaceAll(text, ID_CARD_18_PATTERN, matcher -> matcher.group(1) + "********" + matcher.group(3));
        masked = replaceAll(masked, ID_CARD_15_PATTERN, matcher -> matcher.group(1) + "******" + matcher.group(3));
        masked = replaceAll(masked, PHONE_PATTERN, matcher -> maskPhone(matcher.group(1)));
        masked = replaceAll(masked, TEXT_NAME_PATTERN, matcher -> matcher.group(1) + maskName(matcher.group(2))
                + matcher.group(3));
        masked = replaceAll(masked, TEXT_NAME_ASSIGNMENT_PATTERN,
                matcher -> matcher.group(1) + maskName(matcher.group(2)));
        return masked;
    }

    private static String replaceAll(String text, Pattern pattern, Function<Matcher, String> replacement) {
        Matcher matcher = pattern.matcher(text);
        if (!matcher.find()) {
            return text;
        }
        StringBuilder builder = new StringBuilder(text.length());
        int lastEnd = 0;
        do {
            builder.append(text, lastEnd, matcher.start());
            builder.append(replacement.apply(matcher));
            lastEnd = matcher.end();
        } while (matcher.find());
        builder.append(text, lastEnd, text.length());
        return builder.toString();
    }

    static String maskName(String value) {
        if (value == null || value.isBlank()) {
            return value == null ? "" : value;
        }
        String trimmed = value.trim();
        int codePoints = trimmed.codePointCount(0, trimmed.length());
        if (codePoints <= 1) {
            return "*";
        }
        int firstEnd = trimmed.offsetByCodePoints(0, 1);
        return trimmed.substring(0, firstEnd) + "*".repeat(codePoints - 1);
    }

    static String maskPhone(String value) {
        if (value == null || value.isBlank()) {
            return value == null ? "" : value;
        }
        String trimmed = value.trim();
        String digits = trimmed.replaceAll("\\D", "");
        if (digits.length() == 11) {
            return digits.substring(0, 3) + "****" + digits.substring(7);
        }
        if (trimmed.length() <= 4) {
            return "*".repeat(trimmed.length());
        }
        int keepStart = Math.min(3, trimmed.length() - 4);
        return trimmed.substring(0, keepStart) + "****" + trimmed.substring(trimmed.length() - 4);
    }

    static String maskIdCard(String value) {
        if (value == null || value.isBlank()) {
            return value == null ? "" : value;
        }
        String trimmed = value.trim();
        if (trimmed.length() <= 4) {
            return "*".repeat(trimmed.length());
        }
        int keepStart = Math.min(6, trimmed.length() - 4);
        int maskLength = trimmed.length() - keepStart - 4;
        return trimmed.substring(0, keepStart) + "*".repeat(maskLength) + trimmed.substring(trimmed.length() - 4);
    }
}

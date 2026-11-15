package com.biddingagency.domain.document.format;

import com.biddingagency.domain.document.entity.BidDocument;
import com.biddingagency.domain.document.format.FormatOptions.BodyFont;
import com.biddingagency.domain.document.format.FormatOptions.LineSpacing;
import com.biddingagency.domain.document.format.FormatOptions.PageLimitExclude;
import com.biddingagency.domain.document.format.FormatOptions.PageSizeOption;
import com.biddingagency.domain.setting.service.SystemSettingService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 문서 서식 검사와 기본값 (CR-173 4회차, BIZ-152, POL-046).
 *
 * 목차 설계가 보낸 값마다 근거 공고 사실을 대조해 지난 값만 저장하고, 어긋난 값은 그 값만 버려 사유를 돌려준다.
 * 목차 저장은 거부하지 않는다. 그릴 때는 저장한 값의 빈 칸을 시스템 설정의 기본값으로 채운다.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class SubmissionFormatService {

    public static final String PAGE_SIZE = "pageSize";
    public static final String MARGINS_INCH = "marginsInch";
    public static final String BODY_FONT = "bodyFont";
    public static final String BODY_FONT_PT = "bodyFontPt";
    public static final String TABLE_FONT_MIN_PT = "tableFontMinPt";
    public static final String LINE_SPACING = "lineSpacing";
    public static final String PAGE_LIMIT = "pageLimit";
    public static final String PAGE_LIMIT_EXCLUDES = "pageLimitExcludes";
    public static final String TITLE_PAGE_REQUIRED = "titlePageRequired";
    public static final String SOURCES = "sources";
    static final List<String> MARGIN_SIDES = List.of("top", "bottom", "left", "right");

    /** formatErrors 의 reason (T3-2) */
    public static final String OUT_OF_RANGE = "OUT_OF_RANGE";
    public static final String NOT_ALLOWED = "NOT_ALLOWED";
    public static final String NO_SOURCE = "NO_SOURCE";
    public static final String UNKNOWN_FACT = "UNKNOWN_FACT";
    public static final String NOT_IN_FACT = "NOT_IN_FACT";
    public static final String NO_PAGE_LIMIT = "NO_PAGE_LIMIT";

    static final String KEY_PAGE_SIZE = "DOC_FORMAT_PAGE_SIZE";
    static final String KEY_MARGIN_INCH = "DOC_FORMAT_MARGIN_INCH";
    static final String KEY_FONT = "DOC_FORMAT_FONT";
    static final String KEY_FONT_PT = "DOC_FORMAT_FONT_PT";
    static final String KEY_LINE_SPACING = "DOC_FORMAT_LINE_SPACING";
    static final String KEY_FONT_PT_MIN = "DOC_FORMAT_FONT_PT_MIN";
    static final String KEY_FONT_PT_MAX = "DOC_FORMAT_FONT_PT_MAX";
    static final String KEY_MARGIN_INCH_MIN = "DOC_FORMAT_MARGIN_INCH_MIN";
    static final String KEY_MARGIN_INCH_MAX = "DOC_FORMAT_MARGIN_INCH_MAX";

    /* POL-046 초기값. 설정 행이 없거나 읽을 수 없을 때 쓴다 */
    static final PageSizeOption INITIAL_PAGE_SIZE = PageSizeOption.LETTER;
    static final double INITIAL_MARGIN_INCH = 1.0;
    static final BodyFont INITIAL_FONT = BodyFont.TIMES_NEW_ROMAN;
    static final double INITIAL_FONT_PT = 12;
    static final double INITIAL_LINE_SPACING = 1.0;
    static final double INITIAL_FONT_PT_MIN = 8;
    static final double INITIAL_FONT_PT_MAX = 14;
    static final double INITIAL_MARGIN_INCH_MIN = 0.5;
    static final double INITIAL_MARGIN_INCH_MAX = 1.5;

    /* 숫자 또는 영문 낱말. 낱말은 NUMBER_WORDS 에 있는 것만 숫자로 센다 */
    private static final Pattern NUMBER_TOKEN = Pattern.compile("(?<![\\d.])(\\d+(?:\\.\\d+)?|\\.\\d+)|\\b([a-z]+)\\b");
    private static final Pattern DECIMAL = Pattern.compile("(?<![\\d.])(\\d+\\.\\d+)");
    /* 단위 앞을 볼 때 숫자 앞에서 거슬러 보는 글자 수 */
    private static final int UNIT_LOOKBEHIND_CHARS = 40;

    /**
     * 사실 글의 숫자는 그 값의 단위가 붙은 것만 센다. "Letter (8.5x11)" 의 11 을 글자 크기로,
     * "Section 1" 의 1 을 여백으로 받지 않게 한다. 숫자 뒤에 단위가 오거나 숫자 앞에 그 값의 이름이 오면 센다.
     */
    enum Unit {
        POINT("\\s*-?\\s*(?:(?:pt|pts|point|points)\\b|포인트)",
                "(?:size|font|크기)\\s*(?:of|:|=|is)?\\s*$"),
        INCH("\\s*-?\\s*(?:(?:inch|inches)\\b|in\\.|in\\s+margins?\\b|\"|”|″|인치)",
                "(?:margins?|여백)\\s*(?:of|:|=|is|are|at)?\\s*(?:at least|minimum of|no less than|최소)?\\s*$"),
        PAGE("\\s*\\)?\\s*-?\\s*(?:(?:pages?|pgs?|pp)\\b|쪽|페이지|매)",
                "(?:page limit|limit|limited to|exceed|maximum of|max\\.?|up to|쪽수 제한|최대)\\s*(?:of|:|=|is)?\\s*$");

        private final Pattern after;
        private final Pattern before;

        Unit(String after, String before) {
            this.after = Pattern.compile(after);
            this.before = Pattern.compile(before);
        }
    }
    /* 공고 글에 숫자를 말로 적은 경우(one inch, twelve point, twenty pages) */
    private static final Map<String, Integer> NUMBER_WORDS = numberWords();

    private final SystemSettingService settings;

    /** 기본값과 받는 범위 (POL-046) */
    public record Defaults(PageSizeOption pageSize, double marginInch, BodyFont font, double fontPt, double lineSpacing,
                           double fontPtMin, double fontPtMax, double marginInchMin, double marginInchMax) {
    }

    /** 목차 저장의 문서 서식 검사 결과. stored 는 문서에 둘 값이고 errors 는 버린 값과 사유다 */
    public record Checked(Map<String, Object> stored, List<Map<String, Object>> errors) {
    }

    public Defaults defaults() {
        PageSizeOption pageSize = settings.findValue(KEY_PAGE_SIZE)
                .flatMap(v -> FormatOptions.parse(PageSizeOption.class, v)).orElse(INITIAL_PAGE_SIZE);
        BodyFont font = settings.findValue(KEY_FONT)
                .flatMap(v -> FormatOptions.parse(BodyFont.class, v)).orElse(INITIAL_FONT);
        double lineSpacing = decimal(KEY_LINE_SPACING).filter(v -> LineSpacing.of(v).isPresent())
                .orElse(INITIAL_LINE_SPACING);
        double fontPtMin = decimal(KEY_FONT_PT_MIN).filter(v -> v > 0).orElse(INITIAL_FONT_PT_MIN);
        double fontPtMax = decimal(KEY_FONT_PT_MAX).filter(v -> v >= fontPtMin).orElse(Math.max(INITIAL_FONT_PT_MAX, fontPtMin));
        double marginMin = decimal(KEY_MARGIN_INCH_MIN).filter(v -> v >= 0).orElse(INITIAL_MARGIN_INCH_MIN);
        double marginMax = decimal(KEY_MARGIN_INCH_MAX).filter(v -> v >= marginMin)
                .orElse(Math.max(INITIAL_MARGIN_INCH_MAX, marginMin));
        double fontPt = decimal(KEY_FONT_PT).filter(v -> v > 0).orElse(INITIAL_FONT_PT);
        double margin = decimal(KEY_MARGIN_INCH).filter(v -> v >= 0).orElse(INITIAL_MARGIN_INCH);
        return new Defaults(pageSize, margin, font, fontPt, lineSpacing, fontPtMin, fontPtMax, marginMin, marginMax);
    }

    /** 문서에 저장한 서식에 빈 칸을 기본값으로 채운다. 목차를 저장한 적이 없으면 모두 기본값이다 */
    public EffectiveFormat effective(BidDocument document) {
        return effective(document == null ? null : document.getSubmissionFormatJson());
    }

    public EffectiveFormat effective(Map<String, Object> stored) {
        Defaults d = defaults();
        Map<String, Object> s = stored == null ? Map.of() : stored;
        Map<?, ?> margins = s.get(MARGINS_INCH) instanceof Map<?, ?> m ? m : Map.of();
        Integer pageLimit = number(s.get(PAGE_LIMIT)).map(Double::intValue).filter(v -> v >= 1).orElse(null);
        Set<PageLimitExclude> excludes = EnumSet.noneOf(PageLimitExclude.class);
        if (pageLimit != null && s.get(PAGE_LIMIT_EXCLUDES) instanceof List<?> list) {
            list.forEach(v -> FormatOptions.parse(PageLimitExclude.class, v).ifPresent(excludes::add));
        }
        return new EffectiveFormat(
                FormatOptions.parse(PageSizeOption.class, s.get(PAGE_SIZE)).orElse(d.pageSize()),
                side(margins, "top", d), side(margins, "bottom", d), side(margins, "left", d), side(margins, "right", d),
                FormatOptions.parse(BodyFont.class, s.get(BODY_FONT)).orElse(d.font()),
                number(s.get(BODY_FONT_PT)).filter(v -> v > 0).orElse(d.fontPt()),
                number(s.get(TABLE_FONT_MIN_PT)).filter(v -> v > 0).orElse(null),
                number(s.get(LINE_SPACING)).filter(v -> LineSpacing.of(v).isPresent()).orElse(d.lineSpacing()),
                pageLimit, excludes,
                Boolean.TRUE.equals(s.get(TITLE_PAGE_REQUIRED)));
    }

    /**
     * 목차 설계가 보낸 문서 서식을 검사한다(BIZ-152). 값마다 받는 값, 범위, 근거 사실 이름, 그 사실 글의 값을 차례로 보고
     * 어긋나면 그 값만 버린다. 보낸 것이 없으면 모든 값이 빈 서식이 된다(다시 기획하면 앞 서식을 덮어쓴다).
     */
    public Checked check(Object raw, List<Map<String, Object>> noticeFacts) {
        List<Map<String, Object>> errors = new ArrayList<>();
        Map<String, Object> in;
        if (raw == null) {
            in = Map.of();
        } else if (raw instanceof Map<?, ?> m) {
            in = stringKeys(m);
        } else {
            errors.add(error("submissionFormat", raw, NOT_ALLOWED));
            in = Map.of();
        }
        Map<String, String> sources = in.get(SOURCES) instanceof Map<?, ?> m ? stringValues(m) : Map.of();
        Facts facts = new Facts(noticeFacts);
        Defaults d = defaults();
        Map<String, String> kept = new LinkedHashMap<>();
        Ctx ctx = new Ctx(sources, facts, errors, kept);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put(PAGE_SIZE, checkPageSize(in.get(PAGE_SIZE), ctx));
        out.put(MARGINS_INCH, checkMargins(in.get(MARGINS_INCH), d, ctx));
        out.put(BODY_FONT, checkFont(in.get(BODY_FONT), ctx));
        out.put(BODY_FONT_PT, checkSize(BODY_FONT_PT, in.get(BODY_FONT_PT), d, ctx));
        out.put(TABLE_FONT_MIN_PT, checkSize(TABLE_FONT_MIN_PT, in.get(TABLE_FONT_MIN_PT), d, ctx));
        out.put(LINE_SPACING, checkLineSpacing(in.get(LINE_SPACING), ctx));
        Integer pageLimit = checkPageLimit(in.get(PAGE_LIMIT), ctx);
        out.put(PAGE_LIMIT, pageLimit);
        out.put(PAGE_LIMIT_EXCLUDES, checkExcludes(in.get(PAGE_LIMIT_EXCLUDES), pageLimit != null, ctx));
        out.put(TITLE_PAGE_REQUIRED, checkTitlePage(in.get(TITLE_PAGE_REQUIRED), ctx));
        out.put(SOURCES, kept);
        return new Checked(out, errors);
    }

    private record Ctx(Map<String, String> sources, Facts facts, List<Map<String, Object>> errors,
                       Map<String, String> kept) {
    }

    private static String checkPageSize(Object raw, Ctx ctx) {
        if (raw == null) return null;
        Optional<PageSizeOption> size = FormatOptions.parse(PageSizeOption.class, raw);
        if (size.isEmpty()) {
            ctx.errors().add(error(PAGE_SIZE, raw, NOT_ALLOWED));
            return null;
        }
        return grounded(PAGE_SIZE, PAGE_SIZE, raw, ctx, text -> containsWord(text, size.get().factWords()))
                ? size.get().name() : null;
    }

    private static Map<String, Object> checkMargins(Object raw, Defaults d, Ctx ctx) {
        if (raw == null) return null;
        Map<String, Object> sides = new LinkedHashMap<>();
        if (raw instanceof Number || raw instanceof String) {
            MARGIN_SIDES.forEach(side -> sides.put(side, raw));
        } else if (raw instanceof Map<?, ?> m) {
            MARGIN_SIDES.forEach(side -> sides.put(side, m.get(side)));
        } else {
            ctx.errors().add(error(MARGINS_INCH, raw, NOT_ALLOWED));
            return null;
        }
        Map<String, Object> out = new LinkedHashMap<>();
        boolean any = false;
        for (String side : MARGIN_SIDES) {
            Object value = sides.get(side);
            Double kept = value == null ? null
                    : checkNumber(MARGINS_INCH + "." + side, MARGINS_INCH, value, d.marginInchMin(), d.marginInchMax(),
                            Unit.INCH, ctx);
            out.put(side, kept);
            any = any || kept != null;
        }
        if (!any) {
            ctx.kept().remove(MARGINS_INCH);
            return null;
        }
        return out;
    }

    private static String checkFont(Object raw, Ctx ctx) {
        if (raw == null) return null;
        Optional<BodyFont> font = FormatOptions.parse(BodyFont.class, raw.toString().trim().replace(' ', '_'));
        if (font.isEmpty()) {
            ctx.errors().add(error(BODY_FONT, raw, NOT_ALLOWED));
            return null;
        }
        return grounded(BODY_FONT, BODY_FONT, raw, ctx, text -> containsWord(text, font.get().factWords()))
                ? font.get().name() : null;
    }

    private static Double checkSize(String field, Object raw, Defaults d, Ctx ctx) {
        if (raw == null) return null;
        return checkNumber(field, field, raw, d.fontPtMin(), d.fontPtMax(), Unit.POINT, ctx);
    }

    /** 숫자, 범위, 근거, 사실 글에 그 단위로 적힌 숫자 */
    private static Double checkNumber(String field, String sourceField, Object raw, double min, double max, Unit unit,
                                      Ctx ctx) {
        Optional<Double> value = number(raw);
        if (value.isEmpty()) {
            ctx.errors().add(error(field, raw, NOT_ALLOWED));
            return null;
        }
        double v = value.get();
        if (v < min || v > max) {
            ctx.errors().add(error(field, raw, OUT_OF_RANGE));
            return null;
        }
        return grounded(field, sourceField, raw, ctx, text -> numbersIn(text, unit).stream().anyMatch(n -> same(n, v)))
                ? v : null;
    }

    /**
     * 줄 간격 1.0 과 2.0 은 single, double 같은 말로도 받는다. 숫자는 소수점을 적은 것만 본다.
     * 1 같은 정수는 여백이나 쪽 번호에도 흔해 줄 간격 지시인지 가를 수 없다
     */
    private static Double checkLineSpacing(Object raw, Ctx ctx) {
        if (raw == null) return null;
        Optional<LineSpacing> spacing = number(raw).flatMap(LineSpacing::of);
        if (spacing.isEmpty()) {
            ctx.errors().add(error(LINE_SPACING, raw, NOT_ALLOWED));
            return null;
        }
        double v = spacing.get().value();
        return grounded(LINE_SPACING, LINE_SPACING, raw, ctx, text -> containsWord(text, spacing.get().factWords())
                || decimalsIn(text).stream().anyMatch(n -> same(n, v))) ? v : null;
    }

    private static Integer checkPageLimit(Object raw, Ctx ctx) {
        if (raw == null) return null;
        Optional<Double> value = number(raw);
        if (value.isEmpty() || value.get() != Math.floor(value.get())) {
            ctx.errors().add(error(PAGE_LIMIT, raw, NOT_ALLOWED));
            return null;
        }
        int v = value.get().intValue();
        if (v < 1) {
            ctx.errors().add(error(PAGE_LIMIT, raw, OUT_OF_RANGE));
            return null;
        }
        return grounded(PAGE_LIMIT, PAGE_LIMIT, raw, ctx,
                text -> numbersIn(text, Unit.PAGE).stream().anyMatch(n -> same(n, v))) ? v : null;
    }

    /** 쪽수에서 빼는 것은 근거 사실 이름만 본다. 쪽수 제한이 남을 때만 받는다 */
    private static List<String> checkExcludes(Object raw, boolean hasPageLimit, Ctx ctx) {
        List<String> out = new ArrayList<>();
        if (raw == null) return out;
        if (!(raw instanceof List<?> list)) {
            ctx.errors().add(error(PAGE_LIMIT_EXCLUDES, raw, NOT_ALLOWED));
            return out;
        }
        if (list.isEmpty()) return out;
        if (!hasPageLimit) {
            ctx.errors().add(error(PAGE_LIMIT_EXCLUDES, raw, NO_PAGE_LIMIT));
            return out;
        }
        Set<String> values = new LinkedHashSet<>();
        for (Object item : list) {
            Optional<PageLimitExclude> exclude = FormatOptions.parse(PageLimitExclude.class, item);
            if (exclude.isEmpty()) {
                ctx.errors().add(error(PAGE_LIMIT_EXCLUDES, item, NOT_ALLOWED));
            } else {
                values.add(exclude.get().name());
            }
        }
        if (values.isEmpty() || !grounded(PAGE_LIMIT_EXCLUDES, PAGE_LIMIT_EXCLUDES, raw, ctx, text -> true)) {
            return out;
        }
        out.addAll(values);
        return out;
    }

    /** 표지 요구(있음)는 근거 사실 이름만 본다. 없음은 기본값과 같아 근거를 묻지 않는다 */
    private static Boolean checkTitlePage(Object raw, Ctx ctx) {
        if (raw == null) return null;
        Boolean value = raw instanceof Boolean b ? b
                : "true".equalsIgnoreCase(raw.toString().trim()) ? Boolean.TRUE
                : "false".equalsIgnoreCase(raw.toString().trim()) ? Boolean.FALSE : null;
        if (value == null) {
            ctx.errors().add(error(TITLE_PAGE_REQUIRED, raw, NOT_ALLOWED));
            return null;
        }
        if (!value) return false;
        return grounded(TITLE_PAGE_REQUIRED, TITLE_PAGE_REQUIRED, raw, ctx, text -> true) ? true : null;
    }

    /** 근거 사실 이름이 있고, 그 이름이 공고 사실에 있고, 그 사실 글에 값이 있는가 */
    private static boolean grounded(String field, String sourceField, Object raw, Ctx ctx,
                                    java.util.function.Predicate<String> inText) {
        String key = ctx.sources().get(sourceField);
        if (key == null || key.isBlank()) {
            ctx.errors().add(error(field, raw, NO_SOURCE));
            return false;
        }
        List<String> texts = ctx.facts().texts(key.trim());
        if (texts.isEmpty()) {
            ctx.errors().add(error(field, raw, UNKNOWN_FACT));
            return false;
        }
        if (texts.stream().noneMatch(inText)) {
            ctx.errors().add(error(field, raw, NOT_IN_FACT));
            return false;
        }
        ctx.kept().put(sourceField, key.trim());
        return true;
    }

    /** 공고 사실의 key 마다 글(value 와 sourceQuote) */
    private static final class Facts {
        private final Map<String, List<String>> byKey = new LinkedHashMap<>();

        Facts(List<Map<String, Object>> facts) {
            if (facts == null) return;
            for (Map<String, Object> fact : facts) {
                if (fact == null || fact.get("key") == null) continue;
                String key = fact.get("key").toString().trim();
                StringBuilder text = new StringBuilder();
                if (fact.get("value") != null) text.append(fact.get("value"));
                if (fact.get("sourceQuote") != null) text.append('\n').append(fact.get("sourceQuote"));
                byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(text.toString());
            }
        }

        List<String> texts(String key) {
            return byKey.getOrDefault(key, List.of());
        }
    }

    /** 사실 글에서 그 단위로 적힌 숫자. 숫자로 적은 것과 영문 낱말로 적은 것(twelve point) 모두 */
    static List<Double> numbersIn(String text, Unit unit) {
        String lower = text.toLowerCase(Locale.ROOT);
        List<Double> out = new ArrayList<>();
        Matcher m = NUMBER_TOKEN.matcher(lower);
        while (m.find()) {
            Double value;
            if (m.group(1) != null) {
                value = Double.valueOf(m.group(1));
            } else if (NUMBER_WORDS.containsKey(m.group(2))) {
                value = NUMBER_WORDS.get(m.group(2)).doubleValue();
            } else {
                continue;
            }
            boolean unitAfter = unit.after.matcher(lower).region(m.end(), lower.length()).lookingAt();
            boolean nameBefore = unit.before.matcher(
                    lower.substring(Math.max(0, m.start() - UNIT_LOOKBEHIND_CHARS), m.start())).find();
            if (unitAfter || nameBefore) out.add(value);
        }
        return out;
    }

    private static List<Double> decimalsIn(String text) {
        return matches(DECIMAL, text);
    }

    private static List<Double> matches(Pattern pattern, String text) {
        List<Double> out = new ArrayList<>();
        Matcher m = pattern.matcher(text);
        while (m.find()) {
            try {
                out.add(Double.parseDouble(m.group(1)));
            } catch (NumberFormatException ignored) {
                // 정규식이 숫자만 잡아 여기 오지 않는다
            }
        }
        return out;
    }

    private static boolean containsWord(String text, List<String> words) {
        String lower = text.toLowerCase(Locale.ROOT);
        return words.stream().anyMatch(w -> lower.contains(w.toLowerCase(Locale.ROOT)));
    }

    private static boolean same(double a, double b) {
        return Math.abs(a - b) < 1e-9;
    }

    private Optional<Double> decimal(String key) {
        return settings.findValue(key).flatMap(v -> {
            Optional<Double> parsed = number(v);
            if (parsed.isEmpty()) {
                log.warn("[CR-173] 문서 서식 설정값을 숫자로 읽지 못해 초기값을 씁니다: key={}, value={}", key, v);
            }
            return parsed;
        });
    }

    private static double side(Map<?, ?> margins, String side, Defaults d) {
        return number(margins.get(side)).filter(v -> v >= 0).orElse(d.marginInch());
    }

    static Optional<Double> number(Object raw) {
        if (raw instanceof Number n) {
            return Optional.of(n.doubleValue());
        }
        if (raw == null) {
            return Optional.empty();
        }
        try {
            return Optional.of(Double.parseDouble(raw.toString().trim()));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static Map<String, Object> error(String field, Object value, String reason) {
        Map<String, Object> e = new LinkedHashMap<>();
        e.put("field", field);
        e.put("value", value);
        e.put("reason", reason);
        return e;
    }

    private static Map<String, Object> stringKeys(Map<?, ?> m) {
        Map<String, Object> out = new LinkedHashMap<>();
        m.forEach((k, v) -> out.put(String.valueOf(k), v));
        return out;
    }

    private static Map<String, String> stringValues(Map<?, ?> m) {
        Map<String, String> out = new LinkedHashMap<>();
        m.forEach((k, v) -> {
            if (v != null) out.put(String.valueOf(k), v.toString());
        });
        return out;
    }

    private static Map<String, Integer> numberWords() {
        String[] ones = {"zero", "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten",
                "eleven", "twelve", "thirteen", "fourteen", "fifteen", "sixteen", "seventeen", "eighteen", "nineteen",
                "twenty"};
        Map<String, Integer> words = new LinkedHashMap<>();
        for (int i = 0; i < ones.length; i++) {
            words.put(ones[i], i);
        }
        String[] tens = {"thirty", "forty", "fifty", "sixty", "seventy", "eighty", "ninety"};
        for (int i = 0; i < tens.length; i++) {
            words.put(tens[i], (i + 3) * 10);
        }
        return Map.copyOf(words);
    }
}

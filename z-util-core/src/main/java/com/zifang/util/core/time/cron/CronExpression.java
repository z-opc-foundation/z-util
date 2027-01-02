package com.zifang.util.core.time.cron;

import java.io.Serializable;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.ZonedDateTime;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * cron 表达式解析 + 下次触发计算（收编 z-schedule / z-etl / z-team / z-bot 四份实现）。
 * <p>
 * 收编前四份实现分叉在两处，这里显式化成 {@link Dialect}：
 * <ul>
 *   <li>段数：POSIX 5 段（分 时 日 月 周）vs Quartz 6/7 段（秒 分 时 日 月 周 [年]）；</li>
 *   <li>周几编号：POSIX {@code 0=SUN..6=SAT}（兼容 {@code 7=SUN}）vs Quartz {@code 1=SUN..7=SAT}。</li>
 * </ul>
 * 四份实现在「日/周组合语义」上本来就一致，这里沿用：<b>日与周都受限时取或；任一为
 * {@code *}/{@code ?} 时取且</b>。
 * <p>
 * 不支持 {@code L} / {@code W} / {@code #}（解析期报错，不静默降级）。
 * <p>
 * 线程安全：解析在构造期一次完成，实例不可变，可跨线程共享。
 */
public final class CronExpression implements Serializable {

    private static final long serialVersionUID = 1L;

    /** 推进算法的兜底步数：任何表达式都不会死循环。 */
    private static final int MAX_STEPS = 200_000;

    /** 搜索上限年份（与 z-schedule 原实现的 MAX_YEAR 对齐）；超出即认为「永不匹配」，返回空。 */
    private static final int MAX_YEAR = 2299;

    private static final Map<String, Integer> MONTH_NAMES = new HashMap<>();
    private static final Map<String, Integer> DOW_NAMES_POSIX = new HashMap<>();
    private static final Map<String, Integer> DOW_NAMES_QUARTZ = new HashMap<>();
    private static final Map<String, Integer> DOW_NAMES_SPRING = new HashMap<>();

    static {
        String[] months = {"JAN", "FEB", "MAR", "APR", "MAY", "JUN",
                "JUL", "AUG", "SEP", "OCT", "NOV", "DEC"};
        for (int i = 0; i < months.length; i++) {
            MONTH_NAMES.put(months[i], i + 1);
        }
        String[] days = {"SUN", "MON", "TUE", "WED", "THU", "FRI", "SAT"};
        for (int i = 0; i < days.length; i++) {
            DOW_NAMES_POSIX.put(days[i], i);       // 0=SUN..6=SAT
            DOW_NAMES_QUARTZ.put(days[i], i + 1);  // 1=SUN..7=SAT
            DOW_NAMES_SPRING.put(days[i], i);      // 0=SUN..6=SAT
        }
    }

    private final String expression;
    private final Dialect dialect;
    private final Field seconds;
    private final Field minutes;
    private final Field hours;
    private final Field daysOfMonth;
    private final Field months;
    private final Field daysOfWeek;
    private final Field years;

    private CronExpression(String expression, Dialect dialect) {
        this.expression = expression;
        this.dialect = dialect;
        String[] parts = expression.trim().split("\\s+");

        if (dialect == Dialect.POSIX_5) {
            if (parts.length != 5) {
                throw new IllegalArgumentException("POSIX cron 必须是 5 段（分 时 日 月 周），实际 " + parts.length + " 段: " + expression);
            }
            this.seconds = singleValueField(0);
            this.minutes = Field.parse(parts[0], 0, 59, null, "分", -1);
            this.hours = Field.parse(parts[1], 0, 23, null, "时", -1);
            this.daysOfMonth = Field.parse(parts[2], 1, 31, null, "日", -1, false);
            this.months = Field.parse(parts[3], 1, 12, MONTH_NAMES, "月", -1);
            this.daysOfWeek = Field.parse(parts[4], 0, 7, DOW_NAMES_POSIX, "周", 7);
            this.years = null;
        } else if (dialect == Dialect.SPRING_6) {
            if (parts.length != 6) {
                throw new IllegalArgumentException("Spring cron 必须是 6 段（秒 分 时 日 月 周），实际 " + parts.length + " 段: " + expression);
            }
            this.seconds = Field.parse(parts[0], 0, 59, null, "秒", -1);
            this.minutes = Field.parse(parts[1], 0, 59, null, "分", -1);
            this.hours = Field.parse(parts[2], 0, 23, null, "时", -1);
            this.daysOfMonth = Field.parse(parts[3], 1, 31, null, "日", -1, true);
            this.months = Field.parse(parts[4], 1, 12, MONTH_NAMES, "月", -1);
            this.daysOfWeek = Field.parseSpringDayOfWeek(parts[5], DOW_NAMES_SPRING);
            this.years = null;
        } else {
            if (parts.length != 6 && parts.length != 7) {
                throw new IllegalArgumentException("Quartz cron 必须是 6 或 7 段（秒 分 时 日 月 周 [年]），实际 " + parts.length + " 段: " + expression);
            }
            this.seconds = Field.parse(parts[0], 0, 59, null, "秒", -1);
            this.minutes = Field.parse(parts[1], 0, 59, null, "分", -1);
            this.hours = Field.parse(parts[2], 0, 23, null, "时", -1);
            this.daysOfMonth = Field.parse(parts[3], 1, 31, null, "日", -1, true);
            this.months = Field.parse(parts[4], 1, 12, MONTH_NAMES, "月", -1);
            this.daysOfWeek = Field.parseQuartzDayOfWeek(parts[5], DOW_NAMES_QUARTZ);
            this.years = parts.length == 7 ? Field.parse(parts[6], 1970, 2299, null, "年", -1) : null;
        }
    }

    private static Field singleValueField(int value) {
        return Field.parse(String.valueOf(value), value, value, null, "秒", -1);
    }

    /** 按给定方言解析。 */
    public static CronExpression parse(String expression, Dialect dialect) {
        if (expression == null || expression.trim().isEmpty()) {
            throw new IllegalArgumentException("cron 表达式不能为空");
        }
        if (dialect == null) {
            throw new IllegalArgumentException("dialect 不能为 null");
        }
        return new CronExpression(expression, dialect);
    }

    /** POSIX 5 段（分 时 日 月 周）。 */
    public static CronExpression parsePosix(String expression) {
        return parse(expression, Dialect.POSIX_5);
    }

    /** Quartz 6/7 段（秒 分 时 日 月 周 [年]）。 */
    public static CronExpression parseQuartz(String expression) {
        return parse(expression, Dialect.QUARTZ);
    }

    /** Spring 6 段（秒 分 时 日 月 周，周几 0/7=SUN）。 */
    public static CronExpression parseSpring(String expression) {
        return parse(expression, Dialect.SPRING_6);
    }

    public String expression() {
        return expression;
    }

    public Dialect dialect() {
        return dialect;
    }

    /** 该时刻是否命中。 */
    public boolean matches(ZonedDateTime time) {
        if (time == null) {
            return false;
        }
        if (years != null && !years.isUnlimited() && !years.allows(time.getYear())) {
            return false;
        }
        return months.allows(time.getMonthValue())
                && dayMatches(time)
                && hours.allows(time.getHour())
                && minutes.allows(time.getMinute())
                && seconds.allows(time.getSecond());
    }

    /**
     * 严格晚于 {@code after} 的下一次触发时刻；搜索窗口内没有匹配则返回空。
     */
    public Optional<ZonedDateTime> nextFireAfter(ZonedDateTime after) {
        if (after == null) {
            return Optional.empty();
        }
        ZonedDateTime t = after.plusSeconds(1).withNano(0);
        int maxYear = MAX_YEAR;

        for (int step = 0; step < MAX_STEPS; step++) {
            if (t.getYear() > maxYear) {
                return Optional.empty();
            }
            if (years != null && !years.isUnlimited() && !years.allows(t.getYear())) {
                t = startOfYear(t.plusYears(1));
                continue;
            }
            if (!months.allows(t.getMonthValue())) {
                t = startOfMonth(t.plusMonths(1));
                continue;
            }
            if (!dayMatches(t)) {
                t = startOfDay(t.plusDays(1));
                continue;
            }
            if (!hours.allows(t.getHour())) {
                t = startOfHour(t.plusHours(1));
                continue;
            }
            if (!minutes.allows(t.getMinute())) {
                t = startOfMinute(t.plusMinutes(1));
                continue;
            }
            if (!seconds.allows(t.getSecond())) {
                t = t.plusSeconds(1).withNano(0);
                continue;
            }
            return Optional.of(t);
        }
        return Optional.empty();
    }

    /** 日/周组合：都受限时取或；任一不受限则取且。 */
    private boolean dayMatches(ZonedDateTime time) {
        boolean domLimited = !daysOfMonth.isUnlimited();
        boolean dowLimited = !daysOfWeek.isUnlimited();
        boolean domOk = !domLimited || daysOfMonth.allows(time.getDayOfMonth());
        boolean dowOk = !dowLimited || daysOfWeek.allows(dayOfWeekValue(time));
        if (domLimited && dowLimited) {
            return domOk || dowOk;
        }
        return domOk && dowOk;
    }

    private int dayOfWeekValue(ZonedDateTime time) {
        int iso = time.getDayOfWeek().getValue();   // MON=1 .. SUN=7
        return dialect == Dialect.QUARTZ ? (iso % 7) + 1 : iso % 7;
    }

    private static ZonedDateTime startOfYear(ZonedDateTime t) {
        return LocalDate.of(t.getYear(), 1, 1).atStartOfDay(t.getZone());
    }

    private static ZonedDateTime startOfMonth(ZonedDateTime t) {
        return LocalDate.of(t.getYear(), t.getMonthValue(), 1).atStartOfDay(t.getZone());
    }

    private static ZonedDateTime startOfDay(ZonedDateTime t) {
        return t.toLocalDate().atStartOfDay(t.getZone());
    }

    private static ZonedDateTime startOfHour(ZonedDateTime t) {
        return t.toLocalDate().atTime(LocalTime.of(t.getHour(), 0)).atZone(t.getZone());
    }

    private static ZonedDateTime startOfMinute(ZonedDateTime t) {
        return t.toLocalDate().atTime(LocalTime.of(t.getHour(), t.getMinute())).atZone(t.getZone());
    }

    @Override
    public String toString() {
        return dialect + ":" + expression;
    }
}

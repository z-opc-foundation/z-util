package com.zifang.util.core;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

/**
 * @author zifang
 */
public class Const {

    /**
     * 空字符串
     */
    public static final String STR_EMPTY = "";
    /**
     * 未登陆
     */
    public final static String SYS_NOLOGIN = "Nologin";
    /**
     * 成功
     */
    public final static String SYS_SUCCESS = "Success";
    /**
     * 失败
     */
    public final static String SYS_ERROR = "Error";
    /**
     * 异常
     */
    public final static String SYS_EXCEPTION = "Exception";
    /**
     * 无记录
     */
    public final static String SYS_NORECORD = "NoRecord";
    /**
     * 业务访问
     */
    public final static String BUSINESS_ACCESS = "ACCESS";
    /**
     * 业务插入
     */
    public final static String BUSINESS_INSERT = "INSERT";
    /**
     * 业务更新
     */
    public final static String BUSINESS_UPDATE = "UPDATE";
    /**
     * 业务删除
     */
    public final static String BUSINESS_DELETE = "DELETE";
    /**
     * 业务文件上传
     */
    public final static String BUSINESS_UPLOAD = "UPLOAD";
    public static final String HEX_CHAR_STR = "0123456789ABCDEF";
    static final byte BYTE_FALSE = (byte) 0;
    static final byte BYTE_TRUE = (byte) 1;
    static final byte FALSE = 0;
    static final byte TRUE = 1;
    /**
     * script template suffix
     * 脚本模板后缀
     */
    static final String SCRIPT_TEMPLATE_SUFFIX = ".template";
    /**
     * calculate method name
     * 校验脚本方法名
     */
    static final String CALCULATE_METHOD_NAME = "calculate";
    static final String FUNCTION_PARAM = "$0";
    static final String SIMPLE_FUNCTION_PARAM = "$";
    static final String INVOCABLE_KEY_FORMAT = "%s:%s:%s";
    static final String ZERO = "0";
    static final String ONE = "1";
    static final String EMPTY = "";
    static final String[] EMPTY_ARRAY = new String[0];
    static final String DEFAULT = "default";
    static final String LINE_BREAK = "\n";

    interface EnumCollectors<T> {
        List<T> getList();
    }

    public static class Symbol {
        public static final String AND = "&";
        public static final String EQUALS = "=";
        public static final String SPOT = ".";
        public static final String REGEX_SPOT = "\\.";
        public static final String COMMA = ",";
        public static final String MINUS = "-";
        public static final char MINUS_CHAR = '-';
        public static final String PLUS = "+";
        public static final char PLUS_CHAR = '+';
        public static final String UNDERLINE = "_";
        public static final String LEFT_SQ_BRACKET = "[";
        public static final String RIGHT_SQ_BRACKET = "]";
        public static final String SLASH = "/";
        public static final String POUND = "#";
        public static final String QUESTION_MARK = "?";
        public static final String HYPHEN = "|";
        public static final String DOUBLE_HYPHEN = "||";
        public static final String COLON = ":";
        public static final String SEMICOLON = ";";
        public static final String ASTERISK = "*";
        public static final String SINGLE_QUOTES = "'";
        public static final String SPACE = " ";
        public static final char SPACE_CHAR = ' ';
        public static final String PER_CENT = "%";
        public static final String PER_MILL = "‰";
        public static final String RIGHT_CURLY_BRACE = "}";
        public static final String LEFT_CURLY_BRACE = "{";
        public static final String CURLY_BRACE = "{}";
        public static final String AT = "@";
        public static final String DOLLAR = "$";
        /**
         * "方法。
         * * @param " ";类型参数
         *
         * @return static String LEFT_BRACKET =类型返回值
         */
        public static final String LEFT_BRACKET = "(";
        public static final String RIGHT_BRACKET = ")";
    }

    public static class OperateSystem implements EnumCollectors<OperateSystem> {

        private final String system;
        private final String lowerSystem;

        public static final OperateSystem WINDOWS = new OperateSystem("Windows", "windows");
        public static final OperateSystem Mac = new OperateSystem("Mac", "mac");
        public static final OperateSystem Unix = new OperateSystem("Unix", "x11");
        public static final OperateSystem LINUX = new OperateSystem("LINUX", "linux");
        public static final OperateSystem Android = new OperateSystem("Android", "android");
        public static final OperateSystem IPhone = new OperateSystem("IPhone", "iphone");
        public static final OperateSystem UnKnown = new OperateSystem("UnKnown", "unKnown");

        private static final List<OperateSystem> LIST = Collections.unmodifiableList(Arrays.asList(
                WINDOWS, Mac, Unix, LINUX, Android, IPhone, UnKnown));

        public static final OperateSystem LOCAL_OPERATE_SYSTEM =
                UnKnown.getOperateSystem(System.getProperty("os.name"));

        /**
         * OperateSystem方法。
         * * @param system String类型参数
         *
         * @param lowerSystem String类型参数
         */
        public OperateSystem(String system, String lowerSystem) {
            this.system = system;
            this.lowerSystem = lowerSystem;
        }

        /**
         * getSystem方法。
         *
         * @return String类型返回值
         */
        public String getSystem() {
            return system;
        }

        /**
         * getLowerSystem方法。
         *
         * @return String类型返回值
         */
        public String getLowerSystem() {
            return lowerSystem;
        }

        /**
         * getOperateSystem方法。
         * * @param info String类型参数
         *
         * @return OperateSystem类型返回值
         */
        public OperateSystem getOperateSystem(String info) {
            if (info == null) {
                return UnKnown;
            }
            String lowerInfo = info.toLowerCase(Locale.ROOT);
            return getList().stream()
                    .filter(system -> lowerInfo.contains(system.getLowerSystem().toLowerCase(Locale.ROOT)))
                    .findFirst()
                    .orElse(UnKnown);
        }

        @Override
        /**
         * getList方法。
         * @return List<OperateSystem>类型返回值
         */
        public List<OperateSystem> getList() {
            return LIST;
        }

        @Override
        /**
         * equals方法。
         *      * @param o Object类型参数
         * @return boolean类型返回值
         */
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            OperateSystem that = (OperateSystem) o;
            return java.util.Objects.equals(system, that.system) &&
                    java.util.Objects.equals(lowerSystem, that.lowerSystem);
        }

        @Override
        /**
         * hashCode方法。
         * @return int类型返回值
         */
        public int hashCode() {
            return java.util.Objects.hash(system, lowerSystem);
        }

        @Override
        /**
         * toString方法。
         * @return String类型返回值
         */
        public String toString() {
            return "OperateSystem{system=" + system + ", lowerSystem=" + lowerSystem + "}";
        }
    }

    public static class Statics {
        /**
         * Unicode 基本汉字编码范围0x4e00~0x9fa5 共 20902个
         */
        int CHINESE_CHARACTER_LENGTH = 20902;
        /**
         * 汉字起始值
         */
        int CHINESE_CHARACTER_START = 0x4e00;

        /**
         * getChineseCharacterLength方法。
         *
         * @return int类型返回值
         */
        public int getChineseCharacterLength() {
            return CHINESE_CHARACTER_LENGTH;
        }

        /**
         * getChineseCharacterStart方法。
         *
         * @return int类型返回值
         */
        public int getChineseCharacterStart() {
            return CHINESE_CHARACTER_START;
        }

        @Override
        /**
         * toString方法。
         * @return String类型返回值
         */
        public String toString() {
            return "Statics{CHINESE_CHARACTER_LENGTH=" + CHINESE_CHARACTER_LENGTH +
                    ", CHINESE_CHARACTER_START=" + CHINESE_CHARACTER_START + "}";
        }

        @Override
        /**
         * equals方法。
         *      * @param o Object类型参数
         * @return boolean类型返回值
         */
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Statics statics = (Statics) o;
            return CHINESE_CHARACTER_LENGTH == statics.CHINESE_CHARACTER_LENGTH &&
                    CHINESE_CHARACTER_START == statics.CHINESE_CHARACTER_START;
        }

        @Override
        /**
         * hashCode方法。
         * @return int类型返回值
         */
        public int hashCode() {
            return java.util.Objects.hash(CHINESE_CHARACTER_LENGTH, CHINESE_CHARACTER_START);
        }
    }

    public static class Charset {
        public static final String US_ASCII = "US-ASCII";
        public static final String ISO_8859_1 = "ISO-8859-1";
        public static final String UTF_8 = "UTF-8";
        public static final String UTF_16BE = "UTF-16BE";
        public static final String UTF_16LE = "UTF-16LE";
        public static final String UTF_16 = "UTF-16";
        public static final String GBK = "GBK";
        public static final String GB2312 = "GB2312";

        /**
         * Charset方法。
         */
        public Charset() {
        }

        @Override
        /**
         * toString方法。
         * @return String类型返回值
         */
        public String toString() {
            return "Charset{US_ASCII=" + US_ASCII + ", ISO_8859_1=" + ISO_8859_1 +
                    ", UTF_8=" + UTF_8 + ", UTF_16BE=" + UTF_16BE + ", UTF_16LE=" + UTF_16LE +
                    ", UTF_16=" + UTF_16 + ", GBK=" + GBK + ", GB2312=" + GB2312 + "}";
        }

        @Override
        /**
         * equals方法。
         *      * @param o Object类型参数
         * @return boolean类型返回值
         */
        public boolean equals(Object o) {
            if (this == o) return true;
            if (o == null || getClass() != o.getClass()) return false;
            Charset charset = (Charset) o;
            return true;
        }

        @Override
        /**
         * hashCode方法。
         * @return int类型返回值
         */
        public int hashCode() {
            return 0;
        }
    }

    /**
     * TimeFormat类。
     */
    public class TimeFormat {
        public static final String DATETIME_FORMAT = "yyyy-MM-dd HH:mm:ss";
        public static final String DATE_FORMAT = "yyyy-MM-dd";
        public static final String TIME_FORMAT = "HH:mm:ss";
    }
}
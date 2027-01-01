package com.zifang.util.core.lang.annotations;

import com.zifang.util.core.lang.annotations.AnnotationUtil;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;

/**
 * AnnotationUtilTest类。
 */
public class AnnotationUtilTest {

    @Test
    /**
     * test1方法。
     */
    public void test1() {
        Assertions.assertEquals("default-class-value", AnnotationUtil.getAnnotationValue(WholeBase.class, ClassInfo.class));
        Assertions.assertEquals("test", AnnotationUtil.getAnnotationValue(WholeBase.class, ClassInfo.class, "className"));
        Assertions.assertEquals("superInfo", AnnotationUtil.getAnnotationValue(WholeBase.class, SuperInfo.class, "superInfo"));
    }

    @ClassInfo(className = "test")
    static class WholeBase {

        @FieldInfo(name = "b-private", password = "b-private")
        public String b;
        @FieldInfo(name = "a-private", password = "a-private")
        private String a;

        @ConstructInfo(constructName = "wholeBase constructName")
        /**
         * WholeBase方法。
         *      * @param b" @ParameterInfo(setString类型参数
         */
        public WholeBase(@ParameterInfo(setString = "test b") String b) {
        }

        @ConstructInfo(constructName = "wholeBase private constructName---parameter a")
        private WholeBase(String a, @ParameterInfo(setString = "test b") String b) {
        }

        @Override
        @Deprecated
        @MethodInfo(author = "Pankaj", comments = "Main method", date = "Nov 17 2012", revision = 1)
        /**
         * toString方法。
         * @return String类型返回值
         */
        public String toString() {
            return "Overriden toString method";
        }

        @Deprecated
        @MethodInfo(author = "sddsd", comments = "aa private", date = "sdsadasdsadsadsa", revision = 1)
        private String aa() {
            return "aa private";
        }

    }
}



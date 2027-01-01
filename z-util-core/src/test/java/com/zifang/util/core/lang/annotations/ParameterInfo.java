package com.zifang.util.core.lang.annotations;

import java.lang.annotation.*;

@Retention(RetentionPolicy.RUNTIME)
@Target({ElementType.PARAMETER})
@Documented
@Inherited
@interface ParameterInfo {
    String setString();
}

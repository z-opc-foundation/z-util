package com.zifang.util.coder.bean;

import com.zifang.util.coder.core.model.TypeKind;
import com.zifang.util.coder.core.model.TypeModel;
import com.zifang.util.coder.core.spi.CoderHandler;
import com.zifang.util.coder.core.spi.HandlerContext;

import java.util.Set;

/**
 * {@code @ZEqualsAndHashCode} 的处理器。
 *
 * @author zifang
 */
final class EqualsHashCodeHandler implements CoderHandler {

    static final String Z_EQUALS_AND_HASH_CODE = "com.zifang.util.coder.annotation.ZEqualsAndHashCode";

    @Override
    public Set<String> supportedAnnotations() {
        return Set.of(Z_EQUALS_AND_HASH_CODE);
    }

    @Override
    public void handle(HandlerContext context) {
        TypeModel type = context.type();
        if (type.kind() == TypeKind.INTERFACE || type.kind() == TypeKind.ANNOTATION) {
            return;
        }
        EqualsHashCodes.generate(context.members(), type);
    }
}

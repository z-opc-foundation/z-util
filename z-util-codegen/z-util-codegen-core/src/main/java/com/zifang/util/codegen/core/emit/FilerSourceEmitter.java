package com.zifang.util.codegen.core.emit;

import com.zifang.util.codegen.core.spi.SourceEmitter;

import javax.annotation.processing.Filer;
import javax.lang.model.element.Element;
import javax.tools.JavaFileObject;
import java.io.IOException;
import java.io.PrintWriter;

/**
 * 基于 {@link Filer} 的源码生成实现。
 *
 * @author zifang
 */
public final class FilerSourceEmitter implements SourceEmitter {

    private final Filer filer;

    public FilerSourceEmitter(Filer filer) {
        this.filer = filer;
    }

    @Override
    public void generate(String qualifiedName, JavaSource source) {
        generate(qualifiedName, source, new Element[0]);
    }

    @Override
    public void generate(String qualifiedName, JavaSource source, Element... originating) {
        try {
            JavaFileObject file = originating == null || originating.length == 0
                    ? filer.createSourceFile(qualifiedName)
                    : filer.createSourceFile(qualifiedName, originating);
            try (PrintWriter writer = new PrintWriter(file.openWriter())) {
                writer.print(source.render());
            }
        } catch (IOException e) {
            throw new IllegalStateException("failed to generate source: " + qualifiedName, e);
        }
    }
}

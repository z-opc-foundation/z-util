package com.zifang.util.text.token;

import java.util.List;

/**
 * 分词器接口。
 * <p>
 * 收编背景：z-kb / z-vector / z-memory 各自写了一份中英混合分词（停用词表几乎逐字重复），
 * 收口到一处后只有一份口径。
 */
public interface Tokenizer {

    /**
     * 把文本切成 term 列表（空文本返回空列表，不返回 null）。
     */
    List<String> tokenize(String text);

    /**
     * 分词器标识（写进索引/向量元数据，换实现后按标识重建）。
     */
    String name();
}

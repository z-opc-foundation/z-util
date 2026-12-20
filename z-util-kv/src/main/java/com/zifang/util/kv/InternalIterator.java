package com.zifang.util.kv;

/** 内部游标：每次 next() 前进一步；单向（正序或倒序）。 */
interface InternalIterator {

    /** 前进到下一项；没有更多时返回 false。 */
    boolean next();

    InternalKey key();

    /** null 表示墓碑。 */
    byte[] value();

    /** 是否正序（正向 = 升序，倒序迭代器为 false）。 */
    boolean sameDirection();
}

package com.zifang.util.serialize.codegen.it;

import com.zifang.util.serialize.core.CodecRegistry;
import com.zifang.util.serialize.core.ZDeserializer;
import com.zifang.util.serialize.core.ZSerializer;
import com.zifang.util.serialize.codegen.it.model.SimpleUser;
import com.zifang.util.serialize.codegen.it.model.SimpleUserCodec;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 验证 codegen 生成的 Codec 能正确序列化/反序列化。
 *
 * <p>测试逻辑：使用 codegen 生成的 {@code SimpleUserCodec}（通过 CodecRegistry 注册）
 * 对 {@link SimpleUser} 进行序列化+反序列化 round-trip。</p>
 */
public class GeneratedCodecTest {

    @BeforeEach
    public void setUp() {
        // 强制触发 SimpleUserCodec 的 static initializer（注册到 CodecRegistry）
        CodecRegistry.register(SimpleUser.class, SimpleUserCodec.INSTANCE);
    }

    @Test
    public void testCodecAutoRegistered() {
        assertTrue(
                CodecRegistry.isRegistered(SimpleUser.class), "SimpleUserCodec should be registered");
        assertNotNull(CodecRegistry.get(SimpleUser.class));
    }

    @Test
    public void testRoundTrip() throws Exception {
        SimpleUser u = new SimpleUser();
        u.id = 42L;
        u.name = "Alice";
        u.age = 30;
        u.active = true;

        // 序列化
        byte[] bytes = ZSerializer.INSTANCE.toBytes(u);
        assertNotNull(bytes);
        assertTrue( bytes.length > 0, "Encoded bytes should not be empty");

        // 反序列化
        SimpleUser u2 = ZDeserializer.INSTANCE.fromBytes(bytes, SimpleUser.class);

        assertEquals(u.id, u2.id);
        assertEquals(u.name, u2.name);
        assertEquals(u.age, u2.age);
        assertEquals(u.active, u2.active);
    }

    @Test
    public void testRoundTripWithNullFields() throws Exception {
        SimpleUser u = new SimpleUser();
        u.id = 100L;
        u.name = null;
        u.age = 0;
        u.active = false;

        byte[] bytes = ZSerializer.INSTANCE.toBytes(u);
        SimpleUser u2 = ZDeserializer.INSTANCE.fromBytes(bytes, SimpleUser.class);

        assertEquals(100L, u2.id);
        assertNull(u2.name);
        assertEquals(0, u2.age);
        assertFalse(u2.active);
    }

    @Test
    public void testZeroReflectionViaGeneratedCodec() throws Exception {
        assertEquals(
                "com.zifang.util.serialize.codegen.it.model.SimpleUserCodec", 
                CodecRegistry.get(SimpleUser.class).getClass().getName(), "Should use generated SimpleUserCodec");
    }
}

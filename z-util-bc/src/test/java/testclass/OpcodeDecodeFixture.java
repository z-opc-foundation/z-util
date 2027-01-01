package testclass;

/**
 * 指令解码夹具：覆盖条件分支(if_icmp*)、iinc、invokedynamic、
 * tableswitch / lookupswitch、isub / lsub 等指令，供 SrcCreator 解码测试使用。
 */
public class OpcodeDecodeFixture {

    public int sub(int a, int b) {
        return a - b;
    }

    public long lsub(long a, long b) {
        return a - b;
    }

    public int inc(int x) {
        x++;
        return x;
    }

    public int branch(int a, int b) {
        if (a < b) {
            return -1;
        }
        return 1;
    }

    public int tableSwitch(int value) {
        switch (value) {
            case 0:
                return 10;
            case 1:
                return 20;
            case 2:
                return 30;
            default:
                return -1;
        }
    }

    public int lookupSwitch(int value) {
        switch (value) {
            case 100:
                return 1;
            case 1000:
                return 2;
            default:
                return 0;
        }
    }

    public Runnable lambda() {
        return () -> {
        };
    }
}

package com.oplus.aiunit.core.base;

import android.content.Context;

import com.oplus.aiunit.core.protocol.common.ErrorCode;

/** 编译占位：相机 7.006.430 内嵌的旧版 AIUnit FrameDetector（方法名混淆） */
public abstract class FrameDetector extends a {
    public FrameDetector(Context context, String name) {
        super();
    }

    public abstract k createInputSlot();

    public abstract l createOutputSlot();

    /** start(): 连接云端 unit 并分配共享内存 */
    public final int j() {
        return 0;
    }

    /** process(input, output): 同步请求 */
    public final ErrorCode f(k input, l output) {
        return null;
    }

    /** stop(): 关闭云端 unit 会话并释放共享内存 */
    public final void l() {
    }
}

package local.jiege.aiunit;

import android.content.Context;

import com.oplus.aiunit.core.base.FrameDetector;
import com.oplus.aiunit.core.base.k;
import com.oplus.aiunit.core.base.l;

public final class CloudDetector extends FrameDetector {
    public CloudDetector(Context context, String name) {
        super(context, name);
        setConfigMemoryPool(new int[]{1024, 1024, 3072, 3072, 8192, 8192});
    }

    @Override
    public k createInputSlot() {
        return new k(this);
    }

    @Override
    public l createOutputSlot() {
        return new l(this);
    }
}

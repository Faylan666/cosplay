package com.cos.common;

import android.os.Handler;
import android.os.Looper;
import java.util.*;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.annotation.LooperMode;
import static org.junit.Assert.*;
import static org.robolectric.Shadows.shadowOf;

@RunWith(RobolectricTestRunner.class)
@Config(manifest=Config.NONE,sdk={23,34})
@LooperMode(LooperMode.Mode.PAUSED)
public class StreamPreviewTest {
    @Test public void aStalledFrameOnlyDrawsTheNewestPreviewBeforeCompletion() throws Exception {
        Handler main=new Handler(Looper.getMainLooper());
        List<String> drawn=new ArrayList<>();
        ChatApi.Progress progress=ChatFlow.previews(main,drawn::add);
        progress.update("开头");
        shadowOf(Looper.getMainLooper()).idle();
        Thread network=new Thread(()->{
            for (int i=0;i<1000;i++) progress.update("片段"+i);
            main.post(()->drawn.add("结束"));
        });
        network.start();
        network.join();
        shadowOf(Looper.getMainLooper()).idle();
        assertEquals(Arrays.asList("开头","片段999","结束"),drawn);
    }
}

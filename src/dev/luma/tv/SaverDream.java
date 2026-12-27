package dev.luma.tv;

import android.content.Context;
import android.service.dreams.DreamService;

/** The same screensaver for the whole TV, when it is chosen in Android's settings: after a while without the remote in
 *  any app that is not playing a video. */
public final class SaverDream extends DreamService {
    private Saver saver;
    @Override protected void attachBaseContext(Context base){super.attachBaseContext(Lang.wrap(base));}
    @Override public void onAttachedToWindow(){
        super.onAttachedToWindow();setInteractive(false);setFullscreen(true);
        // Without Home running, the theme has not been read yet.
        Theme.now=Theme.ALL[Theme.index(getSharedPreferences("luma",MODE_PRIVATE).getString(Theme.KEY,""))];
        saver=new Saver(this);setContentView(saver);
    }
    @Override public void onDreamingStarted(){super.onDreamingStarted();if(saver!=null)saver.start();}
    @Override public void onDreamingStopped(){if(saver!=null)saver.stop();super.onDreamingStopped();}
    @Override public void onDetachedFromWindow(){if(saver!=null)saver.stop();saver=null;super.onDetachedFromWindow();}
}

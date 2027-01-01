package tw.nekomimi.nekogram.helpers;

import android.graphics.drawable.Drawable;

import androidx.core.content.ContextCompat;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.R;

import java.util.Objects;

public class TimeStringHelper {
    public static Drawable forwardsDrawable;
    public static Drawable channelDrawable;
    // region NagramMX: AyuGram deleted icon drawable
    public static Drawable deletedDrawable;

    public static Drawable getDeletedDrawable() {
        if (deletedDrawable == null) {
            Drawable d = ContextCompat.getDrawable(ApplicationLoader.applicationContext, R.drawable.msg_delete);
            if (d != null) {
                deletedDrawable = d.mutate();
            }
        }
        return deletedDrawable;
    }
    // endregion NagramMX

    public static Drawable getForwardsDrawable() {
        if (forwardsDrawable == null) {
            forwardsDrawable = Objects.requireNonNull(ContextCompat.getDrawable(ApplicationLoader.applicationContext, R.drawable.forwards_solar)).mutate();
        }
        return forwardsDrawable;
    }

    public static Drawable getChannelDrawable() {
        if (channelDrawable == null) {
            channelDrawable = Objects.requireNonNull(ContextCompat.getDrawable(ApplicationLoader.applicationContext, R.drawable.menu_broadcast)).mutate();
        }
        return channelDrawable;
    }
}

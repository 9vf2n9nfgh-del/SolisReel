package android.widget;

import android.content.Context;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public class Toast {
    public static final int LENGTH_SHORT = 0;
    public static final int LENGTH_LONG = 1;
    private static final List<String> RECENT_TOASTS = Collections.synchronizedList(new ArrayList<>());
    private final String text;

    private Toast(String text) { this.text = text; }

    public static Toast makeText(Context context, CharSequence text, int duration) {
        return new Toast(text == null ? "" : text.toString());
    }

    public static void beginCapture() {
        RECENT_TOASTS.clear();
    }

    public static String drainCapturedToasts() {
        synchronized (RECENT_TOASTS) {
            if (RECENT_TOASTS.isEmpty()) {
                return "";
            }
            String joined = String.join("；", RECENT_TOASTS);
            RECENT_TOASTS.clear();
            return joined;
        }
    }

    public void setGravity(int gravity, int xOffset, int yOffset) {}

    public void setMargin(float horizontalMargin, float verticalMargin) {}

    public void setDuration(int duration) {}

    public int getDuration() {
        return LENGTH_SHORT;
    }

    public void setView(android.view.View view) {}

    public android.view.View getView() {
        return null;
    }

    public void cancel() {}

    public void show() {
        if (!text.isEmpty()) {
            System.out.println("[SpiderToast] " + text);
            synchronized (RECENT_TOASTS) {
                RECENT_TOASTS.add(text);
                if (RECENT_TOASTS.size() > 8) {
                    RECENT_TOASTS.remove(0);
                }
            }
        }
    }
}

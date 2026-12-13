package android.app;

import android.content.Context;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ListAdapter;
import android.widget.ListView;
import android.widget.TextView;
import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

public class Dialog implements DialogInterface {
    private static final Object CAPTURE_LOCK = new Object();
    private static boolean capturing = false;
    private static final List<Dialog> CAPTURED = new ArrayList<>();
    private static final Map<String, Dialog> DIALOG_STORE = new LinkedHashMap<String, Dialog>(32, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Dialog> eldest) {
            return size() > 32;
        }
    };

    private final Context context;
    private final Window window = new Window();
    private String dialogId = "";
    private boolean showing = false;
    private boolean cancelable = true;
    private CharSequence title = "";
    private View contentView;
    private OnDismissListener onDismissListener;
    private OnCancelListener onCancelListener;
    private OnShowListener onShowListener;
    private OnKeyListener onKeyListener;

    public Dialog(Context context) {
        this.context = context;
    }

    public Dialog(Context context, int themeResId) {
        this.context = context;
    }

    public static void beginCapture() {
        synchronized (CAPTURE_LOCK) {
            capturing = true;
            CAPTURED.clear();
        }
    }

    public static Dialog peekLatestCaptured() {
        synchronized (CAPTURE_LOCK) {
            for (int i = CAPTURED.size() - 1; i >= 0; i--) {
                Dialog d = CAPTURED.get(i);
                if (d != null && d.isShowing()) {
                    return d;
                }
            }
            return null;
        }
    }

    public static Dialog drainLatestCaptured() {
        return drainLatestCaptured(false);
    }

    public static Dialog drainLatestCaptured(boolean keepCapturing) {
        synchronized (CAPTURE_LOCK) {
            Dialog latest = null;
            for (int i = CAPTURED.size() - 1; i >= 0; i--) {
                Dialog d = CAPTURED.get(i);
                if (d != null && d.isShowing()) {
                    latest = d;
                    break;
                }
            }
            capturing = keepCapturing;
            CAPTURED.clear();
            return latest;
        }
    }

    public static Dialog getStoredDialog(String id) {
        if (id == null || id.isEmpty()) return null;
        synchronized (CAPTURE_LOCK) {
            return DIALOG_STORE.get(id);
        }
    }

    public String getDialogId() {
        if (dialogId == null || dialogId.isEmpty()) {
            dialogId = UUID.randomUUID().toString();
        }
        return dialogId;
    }

    public Context getContext() { return context; }
    public Window getWindow() { return window; }
    public void requestWindowFeature(int featureId) { window.requestFeature(featureId); }

    public void show() {
        this.showing = true;
        synchronized (CAPTURE_LOCK) {
            DIALOG_STORE.put(getDialogId(), this);
            if (capturing) {
                CAPTURED.add(this);
            }
        }
        if (onShowListener != null) {
            onShowListener.onShow(this);
        }
    }

    @Override
    public void dismiss() {
        if (!this.showing) return;
        this.showing = false;
        if (onDismissListener != null) {
            onDismissListener.onDismiss(this);
        }
    }

    @Override
    public void cancel() {
        if (this.showing) {
            this.showing = false;
            if (onCancelListener != null) {
                onCancelListener.onCancel(this);
            }
            if (onDismissListener != null) {
                onDismissListener.onDismiss(this);
            }
        }
    }

    public boolean isShowing() { return showing; }
    public void setCancelable(boolean flag) { this.cancelable = flag; }
    public boolean isCancelable() { return cancelable; }
    public void setCanceledOnTouchOutside(boolean cancel) {}
    public void setTitle(CharSequence title) { this.title = title == null ? "" : title; }
    public void setTitle(int titleId) { this.title = String.valueOf(titleId); }
    public CharSequence getTitle() { return title; }
    public void setContentView(View view) { this.contentView = view; }
    public View getContentView() { return contentView; }
    public View findViewById(int id) { return contentView != null ? contentView.findViewById(id) : null; }
    public void setOnDismissListener(OnDismissListener listener) { this.onDismissListener = listener; }
    public void setOnCancelListener(OnCancelListener listener) { this.onCancelListener = listener; }
    public void setOnShowListener(OnShowListener listener) { this.onShowListener = listener; }
    public void setOnKeyListener(OnKeyListener listener) { this.onKeyListener = listener; }
    public OnKeyListener getOnKeyListener() { return onKeyListener; }

    protected View getCustomViewRoot() {
        return contentView;
    }

    protected static String extractTextFromView(View root) {
        if (root == null || root.getVisibility() == View.GONE) return "";
        StringBuilder sb = new StringBuilder();
        collectPlainText(root, sb);
        return sb.toString().trim();
    }

    private static void collectPlainText(View v, StringBuilder sb) {
        if (v == null || v.getVisibility() == View.GONE) return;
        if (v instanceof TextView && !(v instanceof EditText)) {
            String t = String.valueOf(((TextView) v).getText()).trim();
            if (!t.isEmpty()) {
                if (sb.length() > 0) sb.append(" ");
                sb.append(t);
            }
        } else if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                collectPlainText(vg.getChildAt(i), sb);
            }
        }
    }

    private static final class TreeState {
        int inputIdx = 0;
        int viewIdx = 0;
        int imgIdx = 0;
        int listIdx = 0;
        final JsonArray inputs = new JsonArray();
        final JsonArray blocks = new JsonArray();
    }

    protected void serializeViewTree(View root, JsonArray inputsOut, JsonArray blocksOut) {
        if (root == null) return;
        TreeState st = new TreeState();
        walkSerialize(root, st);
        for (int i = 0; i < st.inputs.size(); i++) inputsOut.add(st.inputs.get(i));
        for (int i = 0; i < st.blocks.size(); i++) blocksOut.add(st.blocks.get(i));
    }

    private static void walkSerialize(View v, TreeState st) {
        if (v == null || v.getVisibility() == View.GONE) return;
        if (v instanceof EditText) {
            EditText et = (EditText) v;
            String id = "in_" + (st.inputIdx++);
            JsonObject obj = new JsonObject();
            obj.addProperty("id", id);
            obj.addProperty("value", et.getText() == null ? "" : et.getText().toString());
            obj.addProperty("hint", et.getHint() == null ? "" : et.getHint().toString());
            obj.addProperty("input_type", et.getInputType());
            st.inputs.add(obj);
            return;
        }
        if (v instanceof ImageView) {
            ImageView iv = (ImageView) v;
            Bitmap bm = iv.getImageBitmap();
            if (bm != null && (bm.getWidth() > 1 || bm.getHeight() > 1)) {
                String dataUrl = bm.toPngDataUrl();
                if (!dataUrl.isEmpty()) {
                    String id = iv.isClickable() ? ("v_" + (st.viewIdx++)) : ("img_" + (st.imgIdx++));
                    JsonObject obj = new JsonObject();
                    obj.addProperty("id", id);
                    obj.addProperty("kind", "image");
                    obj.addProperty("data_url", dataUrl);
                    obj.addProperty("width", bm.getWidth());
                    obj.addProperty("height", bm.getHeight());
                    obj.addProperty("clickable", iv.isClickable());
                    st.blocks.add(obj);
                }
            }
            return;
        }
        if (v instanceof Button) {
            Button btn = (Button) v;
            String id = "v_" + (st.viewIdx++);
            JsonObject obj = new JsonObject();
            obj.addProperty("id", id);
            obj.addProperty("kind", "button");
            obj.addProperty("text", btn.getText() == null ? "" : btn.getText().toString());
            obj.addProperty("clickable", true);
            st.blocks.add(obj);
            return;
        }
        if (v instanceof TextView) {
            TextView tv = (TextView) v;
            String text = tv.getText() == null ? "" : tv.getText().toString().trim();
            boolean clickable = tv.isClickable();
            if (!text.isEmpty() || clickable) {
                String id = clickable ? ("v_" + (st.viewIdx++)) : ("t_" + st.blocks.size());
                JsonObject obj = new JsonObject();
                obj.addProperty("id", id);
                obj.addProperty("kind", "text");
                obj.addProperty("text", text);
                obj.addProperty("clickable", clickable);
                st.blocks.add(obj);
            }
            return;
        }
        if (v instanceof ListView) {
            ListView lv = (ListView) v;
            ListAdapter ad = lv.getAdapter();
            int lvNum = st.listIdx++;
            if (ad != null) {
                boolean hasClick = lv.getOnItemClickListener() != null;
                for (int i = 0; i < ad.getCount(); i++) {
                    Object item = ad.getItem(i);
                    JsonObject obj = new JsonObject();
                    obj.addProperty("id", "lv_" + lvNum + "_" + i);
                    obj.addProperty("kind", "list_item");
                    obj.addProperty("text", item == null ? "" : String.valueOf(item));
                    obj.addProperty("clickable", hasClick);
                    st.blocks.add(obj);
                }
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            if (vg.isClickable()) {
                String id = "v_" + (st.viewIdx++);
                String text = extractTextFromView(vg);
                JsonObject obj = new JsonObject();
                obj.addProperty("id", id);
                obj.addProperty("kind", "button");
                obj.addProperty("text", text.isEmpty() ? "操作" : text);
                obj.addProperty("clickable", true);
                st.blocks.add(obj);
                return;
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                walkSerialize(vg.getChildAt(i), st);
            }
        }
    }

    public void applyInputs(Map<String, String> inputs) {
        if (inputs == null || inputs.isEmpty()) return;
        View root = getCustomViewRoot();
        if (root == null) return;
        applyInputsWalk(root, inputs, new int[]{0});
    }

    private static void applyInputsWalk(View v, Map<String, String> inputs, int[] counter) {
        if (v == null || v.getVisibility() == View.GONE) return;
        if (v instanceof EditText) {
            String key = "in_" + (counter[0]++);
            if (inputs.containsKey(key)) {
                String val = inputs.get(key);
                ((EditText) v).setText(val == null ? "" : val);
            }
            return;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            for (int i = 0; i < vg.getChildCount(); i++) {
                applyInputsWalk(vg.getChildAt(i), inputs, counter);
            }
        }
    }

    protected boolean clickViewById(String targetId) {
        if (targetId == null || targetId.isEmpty()) return false;
        View root = getCustomViewRoot();
        if (root == null) return false;
        return clickViewWalk(root, targetId, new int[]{0}, new int[]{0}, new int[]{0});
    }

    private static boolean clickViewWalk(View v, String targetId, int[] viewIdx, int[] imgIdx, int[] listIdx) {
        if (v == null || v.getVisibility() == View.GONE) return false;
        if (v instanceof EditText) return false;
        if (v instanceof ImageView) {
            ImageView iv = (ImageView) v;
            Bitmap bm = iv.getImageBitmap();
            if (bm != null && (bm.getWidth() > 1 || bm.getHeight() > 1) && !bm.toPngDataUrl().isEmpty()) {
                if (iv.isClickable()) {
                    String id = "v_" + (viewIdx[0]++);
                    if (id.equals(targetId)) {
                        iv.performClick();
                        return true;
                    }
                } else {
                    imgIdx[0]++;
                }
            }
            return false;
        }
        if (v instanceof Button) {
            String id = "v_" + (viewIdx[0]++);
            if (id.equals(targetId)) {
                v.performClick();
                return true;
            }
            return false;
        }
        if (v instanceof TextView) {
            if (v.isClickable()) {
                String id = "v_" + (viewIdx[0]++);
                if (id.equals(targetId)) {
                    v.performClick();
                    return true;
                }
            }
            return false;
        }
        if (v instanceof ListView) {
            ListView lv = (ListView) v;
            int lvNum = listIdx[0]++;
            String prefix = "lv_" + lvNum + "_";
            if (targetId.startsWith(prefix)) {
                try {
                    int pos = Integer.parseInt(targetId.substring(prefix.length()));
                    lv.performItemClick(pos);
                    return true;
                } catch (NumberFormatException ignored) {
                }
            }
            return false;
        }
        if (v instanceof ViewGroup) {
            ViewGroup vg = (ViewGroup) v;
            if (vg.isClickable()) {
                String id = "v_" + (viewIdx[0]++);
                if (id.equals(targetId)) {
                    vg.performClick();
                    return true;
                }
                return false;
            }
            for (int i = 0; i < vg.getChildCount(); i++) {
                if (clickViewWalk(vg.getChildAt(i), targetId, viewIdx, imgIdx, listIdx)) {
                    return true;
                }
            }
        }
        return false;
    }

    public JsonObject toJsonObject() {
        JsonObject obj = new JsonObject();
        obj.addProperty("dialog_id", getDialogId());
        obj.addProperty("title", title == null ? "" : title.toString());
        obj.addProperty("message", "");
        obj.addProperty("choice_mode", "none");
        obj.addProperty("checked_item", -1);
        obj.addProperty("cancelable", cancelable);
        JsonArray inputs = new JsonArray();
        JsonArray blocks = new JsonArray();
        serializeViewTree(contentView, inputs, blocks);
        obj.add("items", new JsonArray());
        obj.add("inputs", inputs);
        obj.add("blocks", blocks);
        obj.add("buttons", new JsonObject());
        return obj;
    }

    public void handleReply(String eventType, int which, Boolean checked, String viewId) {
        if ("cancel".equals(eventType)) {
            cancel();
        } else if ("view_click".equals(eventType)) {
            clickViewById(viewId);
        }
    }
}

package net.uniz.inspector;

import android.accessibilityservice.AccessibilityService;
import android.graphics.Rect;
import android.view.accessibility.AccessibilityEvent;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityWindowInfo;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Lists system windows and their bounds (screens "Окна системы" and the status bar measurement).
 * Only while the person turns on "Запись интерфейса" does it also write down the element tree
 * (class, id, text, position) of the selected system apps. The record lives in memory and in the report; nothing is sent anywhere.
 */
public class InspectorAccessibilityService extends AccessibilityService {
    static volatile InspectorAccessibilityService instance;

    // ---- recording of the element tree of chosen apps
    static volatile boolean recording;
    /** Comma separated package names; empty = any app. */
    static volatile String filter = "com.chinatsp.dvrcamera,com.chinatsp.filemanager,com.chinatsp.dashboard";
    private static final List<String> snaps = new ArrayList<>();
    private static final List<String> clicks = new ArrayList<>();
    private static final Set<Integer> seen = new HashSet<>();
    private static long lastDump;

    @Override
    protected void onServiceConnected() {
        super.onServiceConnected();
        instance = this;
    }

    @Override
    public boolean onUnbind(android.content.Intent intent) {
        instance = null;
        return super.onUnbind(intent);
    }

    private static boolean matches(String pkg) {
        String f = filter;
        if (f == null || f.trim().isEmpty()) return true;
        if (pkg == null) return false;
        for (String p : f.split(",")) if (p.trim().equals(pkg)) return true;
        return false;
    }

    private static String now() {
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date());
    }

    private static String q(CharSequence c) {
        if (c == null) return "";
        String s = c.toString().replace('\n', ' ');
        return s.length() > 80 ? s.substring(0, 80) + "…" : s;
    }

    private static String shortName(CharSequence c) {
        if (c == null) return "?";
        String s = c.toString();
        int i = s.lastIndexOf('.');
        return i >= 0 ? s.substring(i + 1) : s;
    }

    private static void dump(AccessibilityNodeInfo n, int depth, StringBuilder sb, int[] cnt) {
        if (n == null || cnt[0] >= 1500 || depth > 40) return;
        cnt[0]++;
        Rect r = new Rect();
        n.getBoundsInScreen(r);
        for (int i = 0; i < depth; i++) sb.append("  ");
        sb.append(shortName(n.getClassName()));
        String id = n.getViewIdResourceName();
        if (id != null) sb.append(" #").append(id.substring(id.indexOf('/') + 1));
        if (n.getText() != null) sb.append(" «").append(q(n.getText())).append("»");
        if (n.getContentDescription() != null) sb.append(" desc«").append(q(n.getContentDescription())).append("»");
        StringBuilder fl = new StringBuilder();
        if (n.isClickable()) fl.append("C");
        if (n.isLongClickable()) fl.append("L");
        if (n.isScrollable()) fl.append("S");
        if (n.isCheckable()) fl.append(n.isChecked() ? "K+" : "K-");
        if (n.isSelected()) fl.append("sel");
        if (!n.isEnabled()) fl.append("OFF");
        if (!n.isVisibleToUser()) fl.append("hid");
        if (fl.length() > 0) sb.append(" {").append(fl).append("}");
        sb.append(" [").append(r.left).append(",").append(r.top).append("][").append(r.right).append(",").append(r.bottom).append("]\n");
        int cc = n.getChildCount();
        for (int i = 0; i < cc; i++) {
            AccessibilityNodeInfo ch = n.getChild(i);
            if (ch != null) {
                dump(ch, depth + 1, sb, cnt);
                try {
                    ch.recycle();
                } catch (Throwable ignore) {
                }
            }
        }
    }

    private static String typeName(int t) {
        switch (t) {
            case AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED:
                return "окно открылось/сменилось";
            case AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED:
                return "содержимое изменилось";
            case AccessibilityEvent.TYPE_WINDOWS_CHANGED:
                return "набор окон изменился";
            case AccessibilityEvent.TYPE_VIEW_CLICKED:
                return "нажатие";
            default:
                return "событие " + t;
        }
    }

    @Override
    public void onAccessibilityEvent(AccessibilityEvent event) {
        if (!recording || event == null) return;
        String pkg = event.getPackageName() == null ? null : event.getPackageName().toString();
        int type = event.getEventType();
        try {
            if (type == AccessibilityEvent.TYPE_VIEW_CLICKED) {
                if (!matches(pkg)) return;
                AccessibilityNodeInfo src = event.getSource();
                String line = now() + "  НАЖАТИЕ в " + pkg + ": класс " + shortName(event.getClassName());
                if (src != null) {
                    String id = src.getViewIdResourceName();
                    line += ", id " + id + ", текст «" + q(src.getText()) + "», описание «" + q(src.getContentDescription()) + "»";
                    try {
                        src.recycle();
                    } catch (Throwable ignore) {
                    }
                } else {
                    line += ", текст «" + q(event.getText().toString()) + "»";
                }
                synchronized (snaps) {
                    if (clicks.size() < 400) clicks.add(line);
                }
                return;
            }
            if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED && type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
                    && type != AccessibilityEvent.TYPE_WINDOWS_CHANGED) {
                return;
            }
            long t = System.currentTimeMillis();
            if (t - lastDump < 500 && type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return;
            lastDump = t;
            captureNow(typeName(type));
        } catch (Throwable ignore) {
        }
    }

    /** Dumps every window of the chosen apps right now (also used by the "снять сейчас" button). */
    static int captureNow(String why) {
        InspectorAccessibilityService svc = instance;
        if (svc == null) return 0;
        int added = 0;
        List<AccessibilityWindowInfo> ws = svc.getWindows();
        if (ws == null) return 0;
        for (AccessibilityWindowInfo w : ws) {
            AccessibilityNodeInfo root = w.getRoot();
            if (root == null) continue;
            String pkg = root.getPackageName() == null ? null : root.getPackageName().toString();
            if (matches(pkg)) {
                StringBuilder body = new StringBuilder();
                dump(root, 0, body, new int[]{0});
                String text = body.toString();
                int h = text.hashCode();
                synchronized (snaps) {
                    if (!seen.contains(h) && snaps.size() < 80) {
                        seen.add(h);
                        CharSequence title = w.getTitle();
                        snaps.add("--- " + now() + "  " + pkg + (title != null ? "  окно «" + title + "»" : "") + "  (" + why + ")\n" + text);
                        added++;
                    }
                }
            }
            try {
                root.recycle();
            } catch (Throwable ignore) {
            }
        }
        return added;
    }

    static String recorded() {
        StringBuilder sb = new StringBuilder();
        synchronized (snaps) {
            sb.append("Снимков интерфейса: ").append(snaps.size()).append(", нажатий: ").append(clicks.size())
                    .append(", запись ").append(recording ? "ВКЛЮЧЕНА" : "выключена").append(", фильтр: ")
                    .append(filter == null || filter.trim().isEmpty() ? "любые приложения" : filter).append("\n");
            sb.append("Обозначения: {C} нажимается, {L} долгое нажатие, {S} прокручивается, {K+/K-} флажок, {OFF} недоступен, {hid} не виден; [x1,y1][x2,y2] — положение на экране.\n\n");
            if (!clicks.isEmpty()) {
                sb.append("=== НАЖАТИЯ ===\n");
                for (String c : clicks) sb.append(c).append("\n");
                sb.append("\n");
            }
            for (String s : snaps) sb.append(s).append("\n");
        }
        return sb.toString();
    }

    static void clear() {
        synchronized (snaps) {
            snaps.clear();
            clicks.clear();
            seen.clear();
        }
    }

    @Override
    public void onInterrupt() {
    }
}

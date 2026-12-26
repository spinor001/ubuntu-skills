package cn.spinor.xgedit;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.media.MediaMetadataRetriever;
import android.os.Handler;
import android.os.Looper;
import android.view.MotionEvent;
import android.view.View;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

/** Source-time filmstrip. Only touches trigger the listener, never playback updates. */
public final class TrimBar extends View {
    public interface Listener {
        void change(long startMs, long endMs, long seekMs, boolean finished);
    }

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final int GREEN = 0xff61e5c0;
    private static final int NONE = 0, LEFT = 1, RIGHT = 2, SEEK = 3;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
    private final Path mask = new Path();
    private final RectF bounds = new RectF(), rect = new RectF();
    private final Rect sample = new Rect();
    private final float dp;
    private Listener listener;
    private String source;
    private long duration, start, end, position;
    private int drag;
    private float grab;
    private Future<?> task;
    private volatile int generation;
    private Bitmap[] frames = new Bitmap[0];

    public TrimBar(Context context) {
        super(context);
        dp = getResources().getDisplayMetrics().density;
        setClickable(true);
        setContentDescription("剪辑时间线，拖动两端选择区间，轻触画面定位");
    }

    public void setListener(Listener l) { listener = l; }

    public void setSource(String localPath, long durationMs, long startMs, long endMs) {
        String path = localPath == null || localPath.isEmpty() || durationMs <= 0 ? null : localPath;
        long length = path == null ? 0 : durationMs;
        boolean reload = length != duration || (path != null && !path.equals(source));
        source = path;
        duration = length;
        drag = NONE;
        setRange(startMs, endMs);
        position = start;
        if (reload) {
            cancelFrames();
            frames = new Bitmap[0];
            loadFrames();
        }
    }

    public void setPosition(long ms) {
        position = Math.max(0, Math.min(ms, duration));
        invalidate();
    }

    public void setRange(long startMs, long endMs) {
        long min = Math.min(300L, duration);
        start = Math.max(0, Math.min(startMs, duration - min));
        end = Math.max(start + min, Math.min(endMs, duration));
        invalidate();
    }

    @Override protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(Math.round(320 * dp), widthSpec),
                resolveSize(Math.round(76 * dp), heightSpec));
    }

    @Override protected void onSizeChanged(int w, int h, int oldW, int oldH) {
        float margin = Math.min(15 * dp, w / 4f);
        float vertical = Math.min(12 * dp, h / 5f);
        bounds.set(margin, vertical, w - margin, h - vertical);
        if (frames.length != slots()) {
            cancelFrames();
            frames = new Bitmap[0];
            loadFrames();
        }
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        loadFrames();
    }

    @Override protected void onDetachedFromWindow() {
        cancelFrames();
        frames = new Bitmap[0];
        drag = NONE;
        super.onDetachedFromWindow();
    }

    private int slots() {
        return Math.max(6, Math.min(18, Math.round(bounds.width() / (39 * dp))));
    }

    private void cancelFrames() {
        generation++;
        if (task != null) task.cancel(true);
        task = null;
    }

    private void loadFrames() {
        if (!isAttachedToWindow() || source == null || bounds.isEmpty() || task != null) return;
        final int id = generation, count = slots();
        final long total = duration;
        final String file = source;
        frames = new Bitmap[count];
        task = WORKER.submit(() -> {
            if (id != generation) return;
            MediaMetadataRetriever reader = new MediaMetadataRetriever();
            try {
                reader.setDataSource(file);
                for (int i = 0; i < count && id == generation; i++) {
                    final int index = i;
                    long us = Math.round((i + .5) * total * 1000.0 / count);
                    final Bitmap bitmap = reader.getScaledFrameAtTime(us,
                            total <= 60000 ? MediaMetadataRetriever.OPTION_CLOSEST
                                           : MediaMetadataRetriever.OPTION_CLOSEST_SYNC, 240, 240);
                    if (bitmap == null) continue;
                    MAIN.post(() -> {
                        if (id != generation) {
                            bitmap.recycle();
                            return;
                        }
                        frames[index] = bitmap;
                        invalidate();
                    });
                }
            } catch (RuntimeException ignored) {
                // A missing thumbnail must not disable trimming or seeking.
            } finally {
                try { reader.release(); } catch (Exception ignored) { }
            }
        });
    }

    private float x(long ms) {
        return bounds.left + (duration == 0 ? 0 : bounds.width() * ms / duration);
    }

    private void box(Canvas c, float l, float t, float r, float b, float radius, int color) {
        paint.setColor(color);
        rect.set(l,t,r,b);
        c.drawRoundRect(rect, radius, radius, paint);
    }

    private void handle(Canvas c, float x, boolean left) {
        float mid = x + (left ? -6 : 6) * dp;
        box(c, mid - 7*dp, bounds.top - 2*dp, mid + 7*dp, bounds.bottom + 2*dp, 4*dp, GREEN);
        box(c, mid - dp, bounds.centerY() - 8*dp, mid + dp, bounds.centerY() + 8*dp, dp, 0xff163a33);
    }

    @Override protected void onDraw(Canvas c) {
        super.onDraw(c);
        if (bounds.isEmpty()) return;
        float a = x(start), b = x(end), top = bounds.top, bottom = bounds.bottom;
        paint.setStyle(Paint.Style.FILL);
        mask.reset();
        mask.addRoundRect(bounds, 5*dp, 5*dp, Path.Direction.CW);
        c.save();
        c.clipPath(mask);
        c.drawColor(0xff202b34);
        int n = slots();
        float step = bounds.width() / n;
        for (int i = 0; i < n; i++) {
            float l = bounds.left + i*step;
            Bitmap bitmap = i < frames.length ? frames[i] : null;
            if (bitmap == null) {
                if (i % 2 == 0) box(c, l, top, l + step, bottom, 0, 0xff283540);
                continue;
            }
            int w = bitmap.getWidth(), h = bitmap.getHeight();
            float scale = Math.max(step / w, bounds.height() / h);
            int dx = (int)((w - step / scale) / 2), dy = (int)((h - bounds.height() / scale) / 2);
            sample.set(dx, dy, w - dx, h - dy);
            rect.set(l, top, l + step + 1, bottom);
            paint.setColor(0xffffffff);
            c.drawBitmap(bitmap, sample, rect, paint);
        }
        if (duration > 0) {
            box(c, bounds.left, top, a, bottom, 0, 0xad070c12);
            box(c, b, top, bounds.right, bottom, 0, 0xad070c12);
        }
        c.restore();
        if (duration == 0) return;
        box(c, a, top-2*dp, b, top+dp, 0, GREEN);
        box(c, a, bottom-dp, b, bottom+2*dp, 0, GREEN);
        handle(c,a,true);
        handle(c,b,false);
        float p = x(position);
        box(c,p-2*dp,top-8*dp,p+2*dp,bottom+8*dp,2*dp,0x55000000);
        box(c,p-dp,top-8*dp,p+dp,bottom+8*dp,dp,0xffffffff);
        box(c,p-4*dp,top-8*dp,p+4*dp,top-4*dp,2*dp,0xffffffff);
    }

    @Override public boolean onTouchEvent(MotionEvent e) {
        if (!isEnabled() || duration <= 0 || bounds.isEmpty()) return false;
        int action = e.getActionMasked();
        float px = e.getX();
        if (action == MotionEvent.ACTION_DOWN) {
            float dl = Math.abs(px - x(start) + 6*dp);
            float dr = Math.abs(px - x(end) - 6*dp);
            drag = Math.min(dl, dr) <= 17*dp ? (dl <= dr ? LEFT : RIGHT) : SEEK;
            grab = drag == SEEK ? 0 : px - x(drag == LEFT ? start : end);
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (drag == NONE) return false;
        if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) return true;
        boolean done = action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL;
        long ms = Math.round(((double)px - grab - bounds.left) / bounds.width() * duration);
        long min = Math.min(300L, duration);
        if (action != MotionEvent.ACTION_CANCEL) {
            if (drag == LEFT) position = start = Math.max(0, Math.min(ms, end - min));
            else if (drag == RIGHT) position = end = Math.min(duration, Math.max(ms, start + min));
            else position = Math.max(0, Math.min(duration, ms));
        }
        if (done) {
            if (action == MotionEvent.ACTION_UP && drag == SEEK) performClick();
            drag = NONE;
            if (getParent() != null) getParent().requestDisallowInterceptTouchEvent(false);
        }
        invalidate();
        if (listener != null) listener.change(start, end, position, done);
        return true;
    }

    @Override public boolean performClick() {
        super.performClick();
        return true;
    }
}

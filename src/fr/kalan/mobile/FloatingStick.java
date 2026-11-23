package fr.kalan.mobile;

import android.content.Context;
import android.graphics.*;
import android.os.SystemClock;
import android.view.*;

/** Small system overlay owned by the running mock-location service. Drag its top grip to move it. */
final class FloatingStick extends View {
    private final WindowManager manager;
    private final WindowManager.LayoutParams layout;
    private final Paint brush = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float unit;
    private boolean gripping, steering;
    private int initialX, initialY;
    private float downX, downY, east, north;
    private long last;
    private final Runnable tick = new Runnable() {
        public void run() {
            if (!steering) return;
            long now = SystemClock.elapsedRealtime();
            AtlasPoint.step(getContext(), east, north, (now - last) / 1000.0);
            last = now;
            postDelayed(this, 90);
        }
    };

    FloatingStick(Context context) {
        super(context);
        unit = getResources().getDisplayMetrics().density;
        setContentDescription("Joystick flottant. Déplacer la poignée du haut pour le repositionner. Fermer en haut à droite.");
        manager = context.getSystemService(WindowManager.class);
        layout = new WindowManager.LayoutParams(Math.round(100 * unit), Math.round(120 * unit),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY, WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT);
        layout.gravity = Gravity.TOP | Gravity.LEFT;
        layout.x = Math.round(16 * unit);
        layout.y = Math.round(175 * unit);
        manager.addView(this, layout);
    }

    @Override public void onDraw(Canvas canvas) {
        canvas.save();
        canvas.scale(unit, unit);
        brush.setColor(0xee25273b);
        canvas.drawRoundRect(1, 1, 99, 119, 27, 27, brush);
        brush.setColor(0xffbcbaca);
        canvas.drawRoundRect(34, 10, 66, 14, 2, 2, brush);
        brush.setStrokeWidth(2.2f);
        canvas.drawLine(81,8,89,16,brush);canvas.drawLine(89,8,81,16,brush);
        brush.setColor(0xff494b62);
        canvas.drawCircle(50, 68, 39, brush);
        brush.setColor(0xffd6ff74);
        canvas.drawCircle(50 + 23 * east, 68 - 23 * north, 16, brush);
        canvas.restore();
    }

    @Override public boolean onTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getRawX(); downY = event.getRawY();
                if(event.getX()>74*unit && event.getY()<26*unit){
                    post(MockPosition::toggleFloating);return true;
                }
                gripping = event.getY() < 26 * unit;
                initialX = layout.x; initialY = layout.y;
                steering = !gripping;
                update(event);
                if (steering) { last = SystemClock.elapsedRealtime(); post(tick); }
                return true;
            case MotionEvent.ACTION_MOVE:
                update(event); return true;
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                release(); return true;
            default: return true;
        }
    }

    private void update(MotionEvent event) {
        if (gripping) {
            android.util.DisplayMetrics screen = getResources().getDisplayMetrics();
            layout.x = Math.max(0, Math.min(screen.widthPixels - getWidth(), initialX + Math.round(event.getRawX() - downX)));
            layout.y = Math.max(0, Math.min(screen.heightPixels - getHeight(), initialY + Math.round(event.getRawY() - downY)));
            manager.updateViewLayout(this, layout);
        } else {
            east = (event.getX() / unit - 50) / 32;
            north = (68 - event.getY() / unit) / 32;
            float magnitude = Math.max(1f, (float)Math.hypot(east, north));
            east /= magnitude; north /= magnitude;
            invalidate();
        }
    }

    private void release() {
        steering = false; gripping = false; east = 0; north = 0;
        removeCallbacks(tick);
        invalidate();
        AtlasPoint.save();
    }

    void close() { release(); manager.removeView(this); }
}

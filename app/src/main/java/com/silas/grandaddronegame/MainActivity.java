package com.silas.grandaddronegame;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Shader;
import android.os.Bundle;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

/**
 * Grandad Drone Game — a gentle sky game.
 * Brand-new "dawn sky" style: teal-to-peach sky, coral drone, cream buttons.
 * No permissions, no ads, no accounts. Bumps bounce with sparks; nothing breaks.
 */
public class MainActivity extends Activity {

    private GameView game;
    private TextView scoreView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        FrameLayout root = new FrameLayout(this);
        game = new GameView(this);
        root.addView(game, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        scoreView = new TextView(this);
        scoreView.setTextSize(24f);
        scoreView.setTextColor(Color.rgb(18, 59, 79));
        scoreView.setPadding(36, 22, 36, 22);
        scoreView.setBackgroundColor(Color.argb(210, 255, 243, 214));
        FrameLayout.LayoutParams scoreParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        scoreParams.gravity = Gravity.TOP | Gravity.START;
        scoreParams.setMargins(24, 24, 0, 0);
        root.addView(scoreView, scoreParams);

        TextView title = new TextView(this);
        title.setText("Grandad Drone Game");
        title.setTextSize(22f);
        title.setTextColor(Color.rgb(18, 59, 79));
        title.setPadding(36, 22, 36, 22);
        title.setBackgroundColor(Color.argb(210, 255, 243, 214));
        FrameLayout.LayoutParams titleParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        titleParams.gravity = Gravity.TOP | Gravity.END;
        titleParams.setMargins(0, 24, 24, 0);
        root.addView(title, titleParams);

        LinearLayout controls = new LinearLayout(this);
        controls.setOrientation(LinearLayout.HORIZONTAL);
        controls.setGravity(Gravity.CENTER);
        controls.setPadding(16, 12, 16, 20);
        controls.setBackgroundColor(Color.argb(190, 14, 60, 74));

        controls.addView(steerButton("◀", -1, 0));
        controls.addView(steerButton("▲", 0, -1));
        controls.addView(steerButton("▼", 0, 1));
        controls.addView(steerButton("▶", 1, 0));

        Button restart = bigButton("Restart");
        restart.setOnClickListener(v -> game.restart());
        controls.addView(restart);

        FrameLayout.LayoutParams controlParams = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.WRAP_CONTENT);
        controlParams.gravity = Gravity.BOTTOM;
        root.addView(controls, controlParams);

        game.setScoreListener((score, best) ->
                scoreView.setText("Score " + score + "   Best " + best));
        game.pushScore();

        setContentView(root);
    }

    private Button bigButton(String label) {
        Button b = new Button(this);
        b.setText(label);
        b.setTextSize(26f);
        b.setTextColor(Color.rgb(18, 59, 79));
        b.setBackgroundColor(Color.rgb(255, 243, 214));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        p.setMargins(10, 6, 10, 6);
        b.setLayoutParams(p);
        b.setMinHeight(120);
        return b;
    }

    /** Big hold-to-steer button; a quick tap also gives a clear nudge. */
    private Button steerButton(String label, final int dx, final int dy) {
        Button b = bigButton(label);
        b.setOnTouchListener((v, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    game.setSteer(dx, dy, true);
                    game.nudge(dx, dy);
                    v.setPressed(true);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    game.setSteer(dx, dy, false);
                    v.setPressed(false);
                    return true;
                default:
                    return true;
            }
        });
        return b;
    }

    @Override
    protected void onPause() {
        super.onPause();
        if (game != null) game.saveState();
    }

    // ------------------------------------------------------------------

    interface ScoreListener { void onScore(int score, int best); }

    static class GameView extends View {
        private static final float ACCEL = 2600f;      // px/s^2 while holding
        private static final float NUDGE = 520f;       // px/s instant tap kick
        private static final float MAX_SPEED = 950f;
        private static final float DAMPING = 2.2f;     // velocity decay /s
        private static final float SCROLL = 260f;      // world drift px/s

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Random random = new Random();
        private final SharedPreferences prefs;

        private float droneX = -1, droneY = -1, velX = 0, velY = 0;
        private int steerX = 0, steerY = 0;
        private float dragTargetX = -1, dragTargetY = -1;
        private int score = 0, best = 0;
        private long lastFrameMs = 0;
        private float spawnTimer = 0;
        private float propeller = 0;
        private ScoreListener listener;

        private static class Item {
            float x, y; boolean ring; boolean scored;
            Item(float x, float y, boolean ring) { this.x = x; this.y = y; this.ring = ring; }
        }
        private static class Spark {
            float x, y, vx, vy, life;
            Spark(float x, float y, float vx, float vy) {
                this.x = x; this.y = y; this.vx = vx; this.vy = vy; this.life = 0.45f;
            }
        }
        private static class Cloud { float x, y, s; Cloud(float x, float y, float s) { this.x = x; this.y = y; this.s = s; } }

        private final List<Item> items = new ArrayList<>();
        private final List<Spark> sparks = new ArrayList<>();
        private final List<Cloud> clouds = new ArrayList<>();

        GameView(Context context) {
            super(context);
            prefs = context.getSharedPreferences("grandad-drone", Context.MODE_PRIVATE);
            best = prefs.getInt("best", 0);
            score = prefs.getInt("score", 0);
            for (int i = 0; i < 7; i++) {
                clouds.add(new Cloud(random.nextFloat() * 1600, 60 + random.nextFloat() * 320,
                        0.7f + random.nextFloat() * 0.9f));
            }
            setFocusable(true);
        }

        void setScoreListener(ScoreListener l) { listener = l; }
        void pushScore() { if (listener != null) listener.onScore(score, best); }

        void setSteer(int dx, int dy, boolean on) {
            if (dx != 0) steerX = on ? dx : (steerX == dx ? 0 : steerX);
            if (dy != 0) steerY = on ? dy : (steerY == dy ? 0 : steerY);
        }

        void nudge(int dx, int dy) {
            velX = clamp(velX + dx * NUDGE);
            velY = clamp(velY + dy * NUDGE);
        }

        void restart() {
            score = 0;
            items.clear();
            sparks.clear();
            velX = 0; velY = 0;
            if (getWidth() > 0) { droneX = getWidth() * 0.28f; droneY = getHeight() * 0.45f; }
            pushScore();
            saveState();
            invalidate();
        }

        void saveState() {
            prefs.edit().putInt("best", best).putInt("score", score).apply();
        }

        private float clamp(float v) { return Math.max(-MAX_SPEED, Math.min(MAX_SPEED, v)); }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                case MotionEvent.ACTION_MOVE:
                    dragTargetX = event.getX();
                    dragTargetY = event.getY();
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    dragTargetX = -1; dragTargetY = -1;
                    return true;
                default:
                    return super.onTouchEvent(event);
            }
        }

        private void step(float dt) {
            int w = getWidth(), h = getHeight();
            if (w == 0 || h == 0) return;
            if (droneX < 0) { droneX = w * 0.28f; droneY = h * 0.45f; }

            velX = clamp(velX + steerX * ACCEL * dt);
            velY = clamp(velY + steerY * ACCEL * dt);

            if (dragTargetX >= 0) {
                velX = clamp(velX + (dragTargetX - droneX) * 14f * dt);
                velY = clamp(velY + (dragTargetY - droneY) * 14f * dt);
            }

            float damp = (float) Math.exp(-DAMPING * dt);
            if (steerX == 0 && dragTargetX < 0) velX *= damp;
            if (steerY == 0 && dragTargetY < 0) velY *= damp;

            droneX += velX * dt;
            droneY += velY * dt;
            propeller += dt * 40f;

            float r = 46f, top = 90f, bottom = h - 190f;
            if (droneX < r) { droneX = r; bounce(1, 0); }
            if (droneX > w - r) { droneX = w - r; bounce(-1, 0); }
            if (droneY < top) { droneY = top; bounce(0, 1); }
            if (droneY > bottom) { droneY = bottom; bounce(0, -1); }

            spawnTimer -= dt;
            if (spawnTimer <= 0) {
                spawnTimer = 1.15f + random.nextFloat() * 0.7f;
                boolean ring = random.nextFloat() < 0.45f;
                float y = top + 60 + random.nextFloat() * Math.max(80, bottom - top - 120);
                items.add(new Item(w + 90, y, ring));
            }

            Iterator<Item> it = items.iterator();
            while (it.hasNext()) {
                Item item = it.next();
                item.x -= SCROLL * dt;
                float dx = item.x - droneX, dy = item.y - droneY;
                float dist = (float) Math.sqrt(dx * dx + dy * dy);
                if (!item.scored) {
                    if (item.ring && dist < 58f) {
                        item.scored = true;
                        addScore(25);
                        burst(item.x, item.y, 14);
                    } else if (!item.ring && dist < 62f) {
                        item.scored = true;
                        addScore(10);
                        burst(item.x, item.y, 10);
                        it.remove();
                        continue;
                    }
                }
                if (item.x < -110) it.remove();
            }

            for (Cloud c : clouds) {
                c.x -= (40f * c.s) * dt;
                if (c.x < -220) { c.x = w + 120; c.y = 60 + random.nextFloat() * 320; }
            }

            Iterator<Spark> sp = sparks.iterator();
            while (sp.hasNext()) {
                Spark s = sp.next();
                s.life -= dt;
                s.x += s.vx * dt; s.y += s.vy * dt; s.vy += 500f * dt;
                if (s.life <= 0) sp.remove();
            }
        }

        private void bounce(int nx, int ny) {
            if (nx != 0 && Math.abs(velX) > 180) burst(droneX, droneY, 8);
            if (ny != 0 && Math.abs(velY) > 180) burst(droneX, droneY, 8);
            if (nx != 0) velX = Math.abs(velX) * 0.45f * nx;
            if (ny != 0) velY = Math.abs(velY) * 0.45f * ny;
        }

        private void burst(float x, float y, int count) {
            for (int i = 0; i < count; i++) {
                double a = random.nextDouble() * Math.PI * 2;
                float speed = 120 + random.nextFloat() * 260;
                sparks.add(new Spark(x, y, (float) Math.cos(a) * speed, (float) Math.sin(a) * speed));
            }
        }

        private void addScore(int points) {
            score += points;
            if (score > best) best = score;
            pushScore();
            saveState();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            int w = getWidth(), h = getHeight();
            long now = System.currentTimeMillis();
            float dt = lastFrameMs == 0 ? 0.016f : Math.min(0.05f, (now - lastFrameMs) / 1000f);
            lastFrameMs = now;
            step(dt);

            paint.setShader(new LinearGradient(0, 0, 0, h,
                    Color.rgb(14, 124, 134), Color.rgb(255, 217, 160), Shader.TileMode.CLAMP));
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(0, 0, w, h, paint);
            paint.setShader(null);

            // Sun
            paint.setColor(Color.argb(220, 255, 236, 170));
            canvas.drawCircle(w * 0.84f, h * 0.20f, 62f, paint);

            // Clouds
            paint.setColor(Color.argb(215, 255, 250, 238));
            for (Cloud c : clouds) {
                canvas.drawCircle(c.x, c.y, 42f * c.s, paint);
                canvas.drawCircle(c.x + 46f * c.s, c.y + 8f * c.s, 34f * c.s, paint);
                canvas.drawCircle(c.x - 46f * c.s, c.y + 10f * c.s, 30f * c.s, paint);
            }

            // Rolling hills
            paint.setColor(Color.rgb(46, 139, 110));
            Path hills = new Path();
            hills.moveTo(0, h);
            hills.lineTo(0, h - 150);
            hills.quadTo(w * 0.25f, h - 230, w * 0.5f, h - 150);
            hills.quadTo(w * 0.75f, h - 80, w, h - 160);
            hills.lineTo(w, h);
            hills.close();
            canvas.drawPath(hills, paint);

            // Rings and stars
            for (Item item : items) {
                if (item.ring) {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(16f);
                    paint.setColor(item.scored ? Color.argb(120, 255, 200, 80)
                            : Color.rgb(255, 183, 49));
                    canvas.drawCircle(item.x, item.y, 58f, paint);
                    paint.setStyle(Paint.Style.FILL);
                } else {
                    drawStar(canvas, item.x, item.y, 34f, Color.rgb(255, 214, 64));
                }
            }

            drawDrone(canvas, droneX, droneY);

            paint.setColor(Color.rgb(255, 240, 180));
            for (Spark s : sparks) canvas.drawCircle(s.x, s.y, 6f, paint);

            paint.setColor(Color.argb(230, 18, 59, 79));
            paint.setTextSize(30f);
            canvas.drawText("Hold the big arrows, or drag the sky. Rings +25, stars +10.",
                    36f, 150f, paint);

            postInvalidateDelayed(16);
        }

        private void drawStar(Canvas canvas, float cx, float cy, float r, int color) {
            Path star = new Path();
            for (int i = 0; i < 10; i++) {
                double angle = -Math.PI / 2 + i * Math.PI / 5;
                float radius = (i % 2 == 0) ? r : r * 0.45f;
                float x = cx + (float) Math.cos(angle) * radius;
                float y = cy + (float) Math.sin(angle) * radius;
                if (i == 0) star.moveTo(x, y); else star.lineTo(x, y);
            }
            star.close();
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(color);
            canvas.drawPath(star, paint);
        }

        private void drawDrone(Canvas canvas, float cx, float cy) {
            float tilt = Math.max(-0.28f, Math.min(0.28f, velX / 2600f));
            canvas.save();
            canvas.translate(cx, cy);
            canvas.rotate((float) Math.toDegrees(tilt));

            // Arms
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(10f);
            paint.setColor(Color.rgb(255, 243, 214));
            canvas.drawLine(-58, -30, -18, -8, paint);
            canvas.drawLine(58, -30, 18, -8, paint);
            canvas.drawLine(-58, 26, -18, 10, paint);
            canvas.drawLine(58, 26, 18, 10, paint);
            paint.setStyle(Paint.Style.FILL);

            // Propeller discs (spin shimmer)
            float wobble = 8f + 6f * (float) Math.abs(Math.sin(propeller));
            paint.setColor(Color.argb(190, 255, 250, 238));
            canvas.drawOval(new RectF(-58 - 34, -38 - wobble / 2, -58 + 34, -38 + wobble / 2), paint);
            canvas.drawOval(new RectF(58 - 34, -38 - wobble / 2, 58 + 34, -38 + wobble / 2), paint);
            canvas.drawOval(new RectF(-58 - 34, 20 - wobble / 2, -58 + 34, 20 + wobble / 2), paint);
            canvas.drawOval(new RectF(58 - 34, 20 - wobble / 2, 58 + 34, 20 + wobble / 2), paint);

            // Body
            paint.setColor(Color.rgb(255, 107, 94));
            canvas.drawRoundRect(new RectF(-46, -24, 46, 28), 22f, 22f, paint);

            // Camera eye
            paint.setColor(Color.rgb(18, 59, 79));
            canvas.drawCircle(0, 2, 15f, paint);
            paint.setColor(Color.WHITE);
            canvas.drawCircle(5, -3, 5f, paint);

            // Smile lights
            paint.setColor(Color.rgb(255, 217, 160));
            canvas.drawCircle(-30, 14, 6f, paint);
            canvas.drawCircle(30, 14, 6f, paint);

            canvas.restore();
        }
    }
}

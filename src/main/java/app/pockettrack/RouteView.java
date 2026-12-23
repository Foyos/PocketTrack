package app.pockettrack;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PointF;
import android.view.View;

import java.util.List;

final class RouteView extends View {
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private List<PointF> points;
    private String emptyMessage = "";
    private float middleX;
    private float middleY;
    private float span;
    private int grid;

    RouteView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_YES);
    }

    void show(List<PointF> points, String emptyMessage) {
        this.points = points;
        this.emptyMessage = emptyMessage;
        float minX = 0, minY = 0, maxX = 0, maxY = 0;
        if (points != null) {
            for (PointF point : points) {
                minX = Math.min(minX, point.x);
                maxX = Math.max(maxX, point.x);
                minY = Math.min(minY, point.y);
                maxY = Math.max(maxY, point.y);
            }
        }
        middleX = (minX + maxX) / 2;
        middleY = (minY + maxY) / 2;
        span = Math.max(6, Math.max(maxX - minX, maxY - minY));
        float desiredGrid = span / 6;
        double power = Math.pow(10, Math.floor(Math.log10(desiredGrid)));
        double unit = desiredGrid / power;
        grid = (int) ((unit <= 1 ? 1 : unit <= 2 ? 2 : unit <= 5 ? 5 : 10) * power);
        setContentDescription(points == null || points.size() < 2 ? emptyMessage : "本次水平轨迹图");
        invalidate();
    }

    int gridMeters() { return grid; }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float width = getWidth();
        float height = getHeight();
        paint.setStyle(Paint.Style.FILL);
        paint.setColor(0xfff5f8f6);
        canvas.drawRoundRect(0, 0, width, height, 14 * density, 14 * density, paint);
        if (points == null || points.size() < 2) {
            paint.setColor(MainActivity.MUTED);
            paint.setTextAlign(Paint.Align.CENTER);
            paint.setTextSize(14 * getResources().getDisplayMetrics().scaledDensity);
            canvas.drawText(emptyMessage, width / 2, height / 2, paint);
            return;
        }
        float scale = (Math.min(width, height) - 42 * density) / span;
        if (scale <= 0) return;
        float originX = width / 2 - middleX * scale;
        float originY = height / 2 + middleY * scale;
        float spacing = grid * scale;
        paint.setColor(0xffdce6e0);
        paint.setStrokeWidth(density);
        float margin = 8 * density;
        for (float x = margin + positiveRemainder(originX - margin, spacing); x < width - margin; x += spacing) {
            canvas.drawLine(x, margin, x, height - margin, paint);
        }
        for (float y = margin + positiveRemainder(originY - margin, spacing); y < height - margin; y += spacing) {
            canvas.drawLine(margin, y, width - margin, y, paint);
        }
        Path line = new Path();
        line.moveTo(originX, originY);
        for (PointF point : points) line.lineTo(originX + point.x * scale, originY - point.y * scale);
        paint.setColor(MainActivity.TEAL);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(3 * density);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        canvas.drawPath(line, paint);
        paint.setStyle(Paint.Style.FILL);
        canvas.drawCircle(originX, originY, 6 * density, paint);
        paint.setColor(Color.WHITE);
        canvas.drawCircle(originX, originY, 2 * density, paint);
        PointF end = points.get(points.size() - 1);
        float x = originX + end.x * scale;
        float y = originY - end.y * scale;
        float radius = 5 * density;
        Path diamond = new Path();
        diamond.moveTo(x, y - radius);
        diamond.lineTo(x + radius, y);
        diamond.lineTo(x, y + radius);
        diamond.lineTo(x - radius, y);
        diamond.close();
        paint.setColor(MainActivity.END);
        canvas.drawPath(diamond, paint);
    }

    private float positiveRemainder(float value, float interval) {
        return (value % interval + interval) % interval;
    }
}

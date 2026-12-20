package local.play5.adb;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.util.AttributeSet;
import android.view.View;

import java.util.ArrayList;
import java.util.List;

/** 圆环占比图：多段圆环 + 中心百分比文字。 */
public final class DonutChartView extends View {

    public static final class Segment {
        public final float value;
        public final int color;

        public Segment(float value, int color) {
            this.value = value;
            this.color = color;
        }
    }

    private final Paint arcPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint labelPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final List<Segment> segments = new ArrayList<Segment>();

    private String centerTop = "";
    private String centerMain = "—";
    private String centerSub = "";
    private final int backgroundColor;

    public DonutChartView(Context context) {
        this(context, null);
    }

    public DonutChartView(Context context, AttributeSet attrs) {
        this(context, attrs, 0);
    }

    public DonutChartView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
        arcPaint.setStyle(Paint.Style.STROKE);
        arcPaint.setStrokeCap(Paint.Cap.BUTT);
        textPaint.setColor(getResources().getColor(R.color.text));
        textPaint.setTypeface(Typeface.DEFAULT_BOLD);
        textPaint.setTextAlign(Paint.Align.CENTER);
        labelPaint.setColor(getResources().getColor(R.color.text_dim));
        labelPaint.setTextAlign(Paint.Align.CENTER);
        backgroundColor = getResources().getColor(R.color.chart_free);
    }

    public void setData(List<Segment> data, String top, String main, String sub) {
        segments.clear();
        if (data != null) {
            segments.addAll(data);
        }
        centerTop = top == null ? "" : top;
        centerMain = main == null ? "—" : main;
        centerSub = sub == null ? "" : sub;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) {
            return;
        }
        float size = Math.min(w, h);
        float stroke = size * 0.16f;
        arcPaint.setStrokeWidth(stroke);
        float inset = stroke / 2f + size * 0.015f;
        rect.set((w - size) / 2f + inset, (h - size) / 2f + inset,
                (w + size) / 2f - inset, (h + size) / 2f - inset);

        float total = 0f;
        for (Segment s : segments) {
            if (s.value > 0f) {
                total += s.value;
            }
        }
        if (total <= 0f) {
            arcPaint.setColor(backgroundColor);
            canvas.drawArc(rect, -90f, 360f, false, arcPaint);
        } else {
            float start = -90f;
            for (Segment s : segments) {
                if (s.value <= 0f) {
                    continue;
                }
                float sweep = s.value / total * 360f;
                arcPaint.setColor(s.color);
                canvas.drawArc(rect, start, sweep, false, arcPaint);
                start += sweep;
            }
        }

        float cx = w / 2f;
        float cy = h / 2f;
        textPaint.setTextSize(size * 0.14f);
        labelPaint.setTextSize(size * 0.075f);
        Paint.FontMetrics tfm = textPaint.getFontMetrics();
        Paint.FontMetrics lfm = labelPaint.getFontMetrics();

        if (!centerTop.isEmpty()) {
            float topCenterY = cy - size * 0.195f;
            float topBaseline = topCenterY - (lfm.ascent + lfm.descent) / 2f;
            canvas.drawText(centerTop, cx, topBaseline, labelPaint);
        }
        float mainCenterY = cy - size * 0.005f;
        float mainBaseline = mainCenterY - (tfm.ascent + tfm.descent) / 2f;
        canvas.drawText(centerMain, cx, mainBaseline, textPaint);
        if (!centerSub.isEmpty()) {
            float subCenterY = cy + size * 0.155f;
            float subBaseline = subCenterY - (lfm.ascent + lfm.descent) / 2f;
            canvas.drawText(centerSub, cx, subBaseline, labelPaint);
        }
    }
}

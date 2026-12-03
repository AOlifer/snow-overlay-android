package ru.sugroby.p0;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.InputFilter;
import android.text.InputType;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** Ordinary Activity controls; none of these views is attached to the launcher overlay. */
final class CalibrationUi {
    private CalibrationUi() { }

    interface CommitValue {
        /** False means the captured target is no longer valid and the old value must remain. */
        boolean save(int value);
    }

    static final class DpControl extends LinearLayout {
        private final Activity activity;
        private final String label;
        private final int minimum, maximum;
        private final CommitValue commit;
        private final Runnable previewChanged;
        private final Button valueButton, minusButton, plusButton;
        private final SeekBar slider;
        private int value, committedValue;

        DpControl(Activity activity, String label, int minimum, int maximum, int initial,
                CommitValue commit, Runnable previewChanged) {
            super(activity);
            this.activity = activity;
            this.label = label;
            this.minimum = minimum;
            this.maximum = maximum;
            this.commit = commit;
            this.previewChanged = previewChanged;
            value = committedValue = clamp(initial);
            setOrientation(VERTICAL);

            LinearLayout heading = new LinearLayout(activity);
            heading.setOrientation(HORIZONTAL);
            heading.setGravity(android.view.Gravity.CENTER_VERTICAL);
            TextView title = new TextView(activity);
            title.setText(label);
            title.setTextSize(14);
            title.setTextColor(Color.rgb(20, 40, 55));
            heading.addView(title, new LinearLayout.LayoutParams(0, -2, 1));
            valueButton = new Button(activity);
            valueButton.setAllCaps(false);
            valueButton.setTextSize(14);
            valueButton.setMinHeight(dp(48));
            valueButton.setContentDescription("Ввести значение: " + label);
            heading.addView(valueButton, new LinearLayout.LayoutParams(dp(96), dp(48)));
            addView(heading);

            LinearLayout row = new LinearLayout(activity);
            row.setOrientation(HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            minusButton = stepButton("−1", "Уменьшить на 1 dp: " + label);
            row.addView(minusButton, new LinearLayout.LayoutParams(dp(56), dp(48)));
            slider = new SeekBar(activity);
            slider.setMax(maximum - minimum);
            slider.setProgress(value - minimum);
            slider.setContentDescription(label);
            row.addView(slider, new LinearLayout.LayoutParams(0, dp(48), 1));
            plusButton = stepButton("+1", "Увеличить на 1 dp: " + label);
            row.addView(plusButton, new LinearLayout.LayoutParams(dp(56), dp(48)));
            addView(row);

            minusButton.setOnClickListener(v -> commitValue(clamp(committedValue - 1)));
            plusButton.setOnClickListener(v -> commitValue(clamp(committedValue + 1)));
            valueButton.setOnClickListener(v -> enterNumber());
            slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
                @Override public void onProgressChanged(SeekBar s, int progress, boolean fromUser) {
                    value = minimum + progress;
                    updateLabel();
                    if (previewChanged != null) previewChanged.run();
                }
                @Override public void onStartTrackingTouch(SeekBar s) { }
                @Override public void onStopTrackingTouch(SeekBar s) { commitValue(value); }
            });
            updateLabel();
        }

        int value() { return value; }

        private int clamp(int candidate) { return Math.max(minimum, Math.min(maximum, candidate)); }

        private Button stepButton(String caption, String description) {
            Button button = new Button(activity);
            button.setText(caption);
            button.setTextSize(14);
            button.setAllCaps(false);
            button.setMinWidth(0);
            button.setMinimumWidth(0);
            button.setPadding(0, 0, 0, 0);
            button.setContentDescription(description);
            return button;
        }

        private void updateLabel() { valueButton.setText(value + " dp"); }

        private boolean commitValue(int candidate) {
            boolean accepted = commit.save(candidate);
            if (accepted) committedValue = candidate;
            value = committedValue;
            slider.setProgress(value - minimum);
            updateLabel();
            if (previewChanged != null) previewChanged.run();
            return accepted;
        }

        @Override public void setEnabled(boolean enabled) {
            super.setEnabled(enabled);
            if (slider == null) return;
            slider.setEnabled(enabled);
            valueButton.setEnabled(enabled);
            minusButton.setEnabled(enabled);
            plusButton.setEnabled(enabled);
            setAlpha(enabled ? 1f : 0.5f);
        }

        private void enterNumber() {
            EditText input = new EditText(activity);
            input.setSingleLine(true);
            input.setInputType(InputType.TYPE_CLASS_NUMBER
                    | (minimum < 0 ? InputType.TYPE_NUMBER_FLAG_SIGNED : 0));
            input.setFilters(new InputFilter[]{new InputFilter.LengthFilter(6)});
            input.setText(Integer.toString(committedValue));
            input.selectAll();
            LinearLayout body = new LinearLayout(activity);
            body.setOrientation(VERTICAL);
            body.setPadding(dp(24), dp(8), dp(24), 0);
            TextView limits = new TextView(activity);
            limits.setText("От " + minimum + " до " + maximum + " dp");
            body.addView(limits);
            body.addView(input);
            AlertDialog dialog = new AlertDialog.Builder(activity).setTitle(label).setView(body)
                    .setNegativeButton("Отмена", null).setPositiveButton("Сохранить", null).create();
            dialog.setOnShowListener(ignored -> {
                input.requestFocus();
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
                    try {
                        int candidate = Integer.parseInt(input.getText().toString().trim());
                        if (candidate < minimum || candidate > maximum) {
                            input.setError("Нужно значение от " + minimum + " до " + maximum);
                        } else if (commitValue(candidate)) {
                            dialog.dismiss();
                        } else {
                            input.setError("Данные изменились. Обновите список и повторите настройку.");
                        }
                    } catch (NumberFormatException error) {
                        input.setError("Введите целое число");
                    }
                });
            });
            if (dialog.getWindow() != null) dialog.getWindow().setSoftInputMode(
                    WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
            dialog.show();
        }

        private int dp(int input) {
            return Math.round(input * getResources().getDisplayMetrics().density);
        }
    }

    /** Schematic container and support; uses geometry already calculated by the model. */
    static final class SupportPreview extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private Geometry.Bounds bounds;
        private float left, right, y;
        private boolean supportEnabled;

        SupportPreview(Context context) {
            super(context);
            setMinimumHeight(dp(164));
            setContentDescription("Схема контейнера виджета и его опоры");
        }

        void update(Geometry.Bounds bounds, float left, float right, float y, boolean enabled) {
            this.bounds = bounds;
            this.left = left;
            this.right = right;
            this.y = y;
            supportEnabled = enabled;
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            if (bounds == null || !bounds.valid()) return;
            float margin = dp(18);
            float availableWidth = Math.max(1, getWidth() - 2 * margin);
            float availableHeight = Math.max(1, getHeight() - 2 * margin);
            float scale = Math.min(availableWidth / bounds.width(), availableHeight / bounds.height());
            float originX = (getWidth() - bounds.width() * scale) / 2f;
            float originY = (getHeight() - bounds.height() * scale) / 2f;
            paint.setStyle(Paint.Style.FILL);
            paint.setColor(0xFFF1F5F9);
            RectF rectangle = new RectF(originX, originY, originX + bounds.width() * scale,
                    originY + bounds.height() * scale);
            canvas.drawRect(rectangle, paint);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(dp(2));
            paint.setColor(0xFFFFB74D);
            canvas.drawRect(rectangle, paint);
            if (!supportEnabled) return;
            paint.setColor(0xFFD52F7E);
            paint.setStrokeWidth(dp(3));
            float x1 = originX + (left - bounds.left) * scale;
            float x2 = originX + (right - bounds.left) * scale;
            float lineY = originY + (y - bounds.top) * scale;
            canvas.drawLine(x1, lineY, x2, lineY, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawCircle(x1, lineY, dp(3), paint);
            canvas.drawCircle(x2, lineY, dp(3), paint);
        }

        private int dp(int input) {
            return Math.round(input * getResources().getDisplayMetrics().density);
        }
    }
}

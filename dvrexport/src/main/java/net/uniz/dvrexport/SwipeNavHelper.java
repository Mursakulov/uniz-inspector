package net.uniz.dvrexport;

import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.View;

/**
 * Свайп влево/вправо по фото/видео — переход к следующему/предыдущему файлу в текущем списке
 * (PhotoViewActivity, PlayerActivity), без выхода на список файлов. Запрошено Ceyhun 23.12
 * (сначала только для фото, затем расширено и на видео — см. задачу #22).
 *
 * Обычный тап (не свайп) тоже передаётся наружу — нужен PlayerActivity, чтобы по тапу
 * показать/спрятать панель управления, как было раньше.
 */
final class SwipeNavHelper {
    private SwipeNavHelper() {
    }

    interface Listener {
        void onSwipeNext();

        void onSwipePrev();

        void onTap();
    }

    private static final int MIN_DISTANCE_DP = 60;
    private static final int MIN_VELOCITY_DP = 150;

    static void attach(final View view, final Listener listener) {
        final float density = view.getResources().getDisplayMetrics().density;
        final float minDist = MIN_DISTANCE_DP * density;
        final float minVelocity = MIN_VELOCITY_DP * density;
        final GestureDetector detector = new GestureDetector(view.getContext(),
                new GestureDetector.SimpleOnGestureListener() {
                    @Override
                    public boolean onDown(MotionEvent e) {
                        // SimpleOnGestureListener.onDown() по умолчанию возвращает false — а
                        // view (VideoView/FrameLayout), на которую вешаем свайп, сама по себе не
                        // "кликабельна" (мы больше не зовём setOnClickListener на ней напрямую),
                        // поэтому её собственный onTouchEvent(ACTION_DOWN) тоже вернул бы false.
                        // Если ACTION_DOWN никем не "принят" (true), система не присылает этой
                        // view дальнейшие ACTION_MOVE/ACTION_UP того же жеста — и onFling() ниже
                        // никогда не вызывается. Это и была причина бага "видео не свайпается".
                        return true;
                    }

                    @Override
                    public boolean onSingleTapConfirmed(MotionEvent e) {
                        listener.onTap();
                        return true;
                    }

                    @Override
                    public boolean onFling(MotionEvent e1, MotionEvent e2, float velocityX, float velocityY) {
                        if (e1 == null) return false;
                        float dx = e2.getX() - e1.getX();
                        float dy = e2.getY() - e1.getY();
                        if (Math.abs(dx) > Math.abs(dy) && Math.abs(dx) > minDist
                                && Math.abs(velocityX) > minVelocity) {
                            if (dx < 0) listener.onSwipeNext();
                            else listener.onSwipePrev();
                            return true;
                        }
                        return false;
                    }
                });
        view.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent event) {
                return detector.onTouchEvent(event);
            }
        });
    }
}

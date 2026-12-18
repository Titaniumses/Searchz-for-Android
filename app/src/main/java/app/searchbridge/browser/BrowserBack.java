package app.searchbridge.browser;

import android.animation.ValueAnimator;
import android.annotation.TargetApi;
import android.app.Activity;
import android.graphics.Outline;
import android.os.Build;
import android.view.View;
import android.view.ViewOutlineProvider;
import android.view.animation.PathInterpolator;
import android.window.BackEvent;
import android.window.OnBackAnimationCallback;
import android.window.OnBackInvokedCallback;
import android.window.OnBackInvokedDispatcher;

import java.util.function.Consumer;
import java.util.function.Supplier;

@TargetApi(Build.VERSION_CODES.TIRAMISU)
final class BrowserBack {
    private final OnBackInvokedDispatcher dispatcher;
    private final OnBackInvokedCallback callback;
    private final Progress progress;
    private boolean registered;
    private int priority;

    BrowserBack(Activity host, Supplier<View> destination, BrowserIme ime,
                Supplier<View> focusedInput, Consumer<Boolean> commit) {
        dispatcher = host.getOnBackInvokedDispatcher();
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            progress = new Progress(destination);
            callback = Api34.callback(progress, ime, focusedInput, commit);
        } else {
            progress = null;
            callback = () -> commit.accept(false);
        }
    }

    void intercept(boolean enable, boolean beforeKeyboard) {
        int nextPriority = beforeKeyboard ? OnBackInvokedDispatcher.PRIORITY_OVERLAY
                : OnBackInvokedDispatcher.PRIORITY_DEFAULT;
        if (enable == registered && (!enable || priority == nextPriority)) return;
        registered = enable;
        priority = nextPriority;
        if (enable) {
            dispatcher.registerOnBackInvokedCallback(priority, callback);
        } else {
            dispatcher.unregisterOnBackInvokedCallback(callback);
            if (progress != null) progress.reset(false);
        }
    }

    private static final class Progress {
        private static final PathInterpolator SETTLE = new PathInterpolator(.18f, .82f, .24f, 1f);
        private final Supplier<View> destination;
        private View view;
        private ViewOutlineProvider previousOutline;
        private boolean previousClip;
        private ValueAnimator settle;
        private float fraction;
        private float radius;
        private float originalDepth;
        private int direction;
        private final ViewOutlineProvider roundedOutline = new ViewOutlineProvider() {
            @Override public void getOutline(View target, Outline outline) {
                if (radius == 0 && previousOutline != null) {
                    previousOutline.getOutline(target, outline);
                } else {
                    float minimum = previousClip && previousOutline == ViewOutlineProvider.BACKGROUND
                            ? previousRadius(target) : 0f;
                    outline.setRoundRect(0, 0, target.getWidth(), target.getHeight(),
                            Math.max(radius, minimum));
                    outline.setAlpha(.65f);
                }
            }
        };

        Progress(Supplier<View> destination) {
            this.destination = destination;
        }

        void start(int direction) {
            reset(false);
            if (!MotionUi.enabled()) return;
            view = destination.get();
            if (view == null) return;
            resetView(view);
            this.direction = direction;
            previousOutline = view.getOutlineProvider();
            previousClip = view.getClipToOutline();
            originalDepth = view.getTranslationZ();
            view.setOutlineProvider(roundedOutline);
            view.setClipToOutline(true);
        }

        void move(float amount) {
            if (view == null || !view.isAttachedToWindow()) return;
            float density = view.getResources().getDisplayMetrics().density;
            fraction = Math.max(0, Math.min(1, amount));
            float distance = direction * 16f * density * fraction;
            float size = 1f - .065f * fraction;
            view.setTranslationX(distance);
            view.setScaleX(size);
            view.setScaleY(size);
            view.setTranslationZ(originalDepth + 4f * density * fraction);
            radius = 30f * density * Math.min(fraction * 2f, 1f);
            view.invalidateOutline();
            view.setAlpha(1f - .10f * fraction);
        }

        void reset(boolean animate) {
            if (settle != null) {
                settle.removeAllListeners();
                settle.cancel();
                settle = null;
            }
            if (view == null) return;
            if (animate && view.isAttachedToWindow() && fraction > 0 && MotionUi.enabled()) {
                settle = ValueAnimator.ofFloat(fraction, 0f);
                settle.setDuration(175);
                settle.setInterpolator(SETTLE);
                settle.addUpdateListener(animation -> move((float) animation.getAnimatedValue()));
                settle.addListener(new android.animation.AnimatorListenerAdapter() {
                    @Override public void onAnimationEnd(android.animation.Animator animation) {
                        settle = null;
                        restore();
                    }
                });
                settle.start();
            } else {
                restore();
            }
        }

        private void restore() {
            View leaving = view;
            view = null;
            fraction = 0f;
            radius = 0f;
            leaving.setOutlineProvider(previousOutline);
            leaving.setClipToOutline(previousClip);
            leaving.setTranslationZ(originalDepth);
            previousOutline = null;
            resetView(leaving);
        }

        private static float previousRadius(View target) {
            if (target.getBackground() instanceof android.graphics.drawable.GradientDrawable background) {
                return Math.max(0, background.getCornerRadius());
            }
            return 0f;
        }

        private static void resetView(View view) {
            view.animate().cancel();
            view.setTranslationX(0);
            view.setTranslationY(0);
            view.setScaleX(1f);
            view.setScaleY(1f);
            view.setAlpha(1f);
        }
    }

    @TargetApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
    private static final class Api34 {
        static OnBackAnimationCallback callback(Progress progress, BrowserIme ime,
                                                 Supplier<View> focusedInput, Consumer<Boolean> commit) {
            return new OnBackAnimationCallback() {
                @Override public void onBackStarted(BackEvent event) {
                    progress.start(event.getSwipeEdge() == BackEvent.EDGE_RIGHT ? -1 : 1);
                    if (ime != null && MotionUi.enabled()) ime.startBack(focusedInput.get());
                }

                @Override public void onBackProgressed(BackEvent event) {
                    progress.move(event.getProgress());
                    if (ime != null) ime.progressBack(event.getProgress());
                }

                @Override public void onBackCancelled() {
                    progress.reset(true);
                    if (ime != null) ime.cancelBack();
                }

                @Override public void onBackInvoked() {
                    progress.reset(false);
                    if (ime == null || !ime.commitBack(focusedInput, commit)) commit.accept(false);
                }
            };
        }
    }
}

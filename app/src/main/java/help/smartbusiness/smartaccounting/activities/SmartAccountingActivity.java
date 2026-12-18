package help.smartbusiness.smartaccounting.activities;

import android.annotation.SuppressLint;
import android.graphics.drawable.ColorDrawable;
import android.os.Bundle;
import android.view.View;

import androidx.annotation.Nullable;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.ContextCompat;
import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

import com.google.firebase.analytics.FirebaseAnalytics;
import com.google.firebase.crashlytics.FirebaseCrashlytics;

import help.smartbusiness.smartaccounting.R;

/**
 * Created by gamerboy on 5/11/16.
 * Base activity for all classes to inherit.
 */
public abstract class SmartAccountingActivity extends AppCompatActivity {
    FirebaseAnalytics mFirebaseAnalytics;
    private ColorDrawable mStatusBarBackground;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        mFirebaseAnalytics = FirebaseAnalytics.getInstance(this);
    }

    @Override
    protected void onPostCreate(@Nullable Bundle savedInstanceState) {
        super.onPostCreate(savedInstanceState);
        keepContentClearOfSystemBars();
    }

    /**
     * On Android 15+ apps targeting SDK 35+ are drawn edge to edge: the content starts
     * behind the status bar and the window action bar, and runs under the navigation bar
     * and the keyboard, and the system no longer paints the status bar background.
     * <ul>
     * <li>Screens using the window action bar: pad the content so it starts below the
     * action bar and ends above the system bars and keyboard.</li>
     * <li>Screens with their own Toolbar already handle insets in their layouts
     * (fitsSystemWindows), so only the status bar background is restored.</li>
     * </ul>
     * On older Android versions the system already lays content out this way, so the
     * padding stays 0 and the painted status bar matches the system's colorPrimaryDark.
     */
    @SuppressLint("PrivateResource")
    private void keepContentClearOfSystemBars() {
        final View content = findViewById(android.R.id.content);
        if (content == null) {
            return;
        }
        final View actionBar = findViewById(androidx.appcompat.R.id.action_bar_container);
        if (actionBar == null) {
            content.addOnLayoutChangeListener((v, left, top, right, bottom,
                    oldLeft, oldTop, oldRight, oldBottom) -> paintStatusBarBehind(content));
            return;
        }
        View.OnLayoutChangeListener onLayout = (v, left, top, right, bottom,
                oldLeft, oldTop, oldRight, oldBottom) -> updateContentPadding(content, actionBar);
        content.addOnLayoutChangeListener(onLayout);
        actionBar.addOnLayoutChangeListener(onLayout);
        ViewCompat.setOnApplyWindowInsetsListener(content, (v, insets) -> {
            v.post(() -> updateContentPadding(content, actionBar));
            return insets;
        });
    }

    private void paintStatusBarBehind(View content) {
        WindowInsetsCompat windowInsets = ViewCompat.getRootWindowInsets(content);
        if (windowInsets == null) {
            return;
        }
        int statusBarHeight = windowInsets.getInsets(WindowInsetsCompat.Type.statusBars()
                | WindowInsetsCompat.Type.displayCutout()).top;
        int[] contentPos = new int[2];
        content.getLocationInWindow(contentPos);
        paintStatusBarArea(content.getRootView(), contentPos[1] < statusBarHeight ? statusBarHeight : 0);
    }

    private void updateContentPadding(View content, View actionBar) {
        WindowInsetsCompat windowInsets = ViewCompat.getRootWindowInsets(content);
        if (windowInsets == null) {
            return;
        }
        Insets bars = windowInsets.getInsets(WindowInsetsCompat.Type.systemBars()
                | WindowInsetsCompat.Type.displayCutout()
                | WindowInsetsCompat.Type.ime());
        View root = content.getRootView();
        int[] contentPos = new int[2];
        content.getLocationInWindow(contentPos);
        int[] barPos = new int[2];
        actionBar.getLocationInWindow(barPos);

        int contentLeft = contentPos[0];
        int contentTop = contentPos[1];
        int contentRight = contentLeft + content.getWidth();
        int contentBottom = contentTop + content.getHeight();
        int clearTop = actionBar.isShown()
                ? Math.max(bars.top, barPos[1] + actionBar.getHeight())
                : bars.top;

        // How far the content reaches into the bars; 0 when the system already keeps it clear.
        int top = Math.max(0, clearTop - contentTop);
        int bottom = Math.max(0, contentBottom - (root.getHeight() - bars.bottom));
        int left = Math.max(0, bars.left - contentLeft);
        int right = Math.max(0, contentRight - (root.getWidth() - bars.right));
        if (content.getPaddingLeft() != left || content.getPaddingTop() != top
                || content.getPaddingRight() != right || content.getPaddingBottom() != bottom) {
            content.setPadding(left, top, right, bottom);
        }
        paintStatusBarArea(root, top > 0 ? bars.top : 0);
    }

    private void paintStatusBarArea(View root, int height) {
        if (mStatusBarBackground == null) {
            if (height <= 0) {
                return;
            }
            mStatusBarBackground = new ColorDrawable(ContextCompat.getColor(this, R.color.colorPrimaryDark));
            root.getOverlay().add(mStatusBarBackground);
        }
        mStatusBarBackground.setBounds(0, 0, root.getWidth(), height);
    }

    public void logEvent(String name) {
        if (mFirebaseAnalytics != null) {
            mFirebaseAnalytics.logEvent(name, null);
        }
    }

    public void logEvent(String name, String key, String value) {
        if (mFirebaseAnalytics != null) {
            Bundle data = new Bundle();
            data.putString(key, value);
            mFirebaseAnalytics.logEvent(name, data);
        }
    }

    public void report(Exception e) {
        if (e != null) {
            FirebaseCrashlytics.getInstance().recordException(e);
        }
    }

    public void report(String message) {
        report(new Exception(message));
    }
}

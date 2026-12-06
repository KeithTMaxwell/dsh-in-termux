package cn.apeiria.dsh.android;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.KeyCharacterMap;
import android.view.KeyEvent;
import android.view.View;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.inputmethod.EditorInfo;
import android.view.inputmethod.InputConnection;
import android.view.inputmethod.InputConnectionWrapper;
import android.view.inputmethod.InputMethodManager;
import android.webkit.ConsoleMessage;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.Space;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;
import org.json.JSONObject;
import java.io.InputStream;
import java.lang.ref.WeakReference;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

public final class MainActivity extends Activity {
    static WeakReference<MainActivity> active = new WeakReference<>(null);
    private static final String TAG = "DshShell";
    private static final String ORIGIN = "http://127.0.0.1:3080/";
    private static final String TERMUX_HOME = "/data/data/com.termux/files/home";
    private static final String PYTHON = "/data/data/com.termux/files/usr/bin/python";
    private static final String PERMISSION = "com.termux.permission.RUN_COMMAND";
    private final Handler main = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private WebView web;
    private boolean terminalInput;
    private LinearLayout terminalKeys;
    private Button ctrlKey;
    private Button shiftKey;
    private final AtomicInteger pendingTerminalModifiers = new AtomicInteger();
    private boolean keyboardVisible;
    private static final String TERMINAL_FOCUS = "DshShell:terminal-focus:";
    private static final String WATCH_TERMINAL_FOCUS = """
        (() => {
            if (window.__dshShellTerminalFocus) return;
            window.__dshShellTerminalFocus = true;
            let previous;
            function sync() {
                const focused = document.activeElement?.matches('textarea.xterm-helper-textarea') === true;
                if (focused !== previous) {
                    previous = focused;
                    console.debug('DshShell:terminal-focus:' + focused);
                }
            }
            document.addEventListener('focusin', sync, true);
            document.addEventListener('focusout', () => queueMicrotask(sync), true);
            sync();
        })()
        """;
    private static final String ENABLE_SIDEBAR_TERMINAL_SCROLL = """
        (() => {
            if (document.getElementById('dsh-shell-terminal-scroll')) return;
            const style = document.createElement('style');
            style.id = 'dsh-shell-terminal-scroll';
            style.textContent = `
                [data-sidebar-terminal] .xterm:has(.xterm-scrollable-element) .xterm-screen {
                    touch-action: pan-x pinch-zoom;
                }
                [data-sidebar-terminal] .xterm .xterm-scrollable-element > .scrollbar.vertical {
                    width: var(--dsh-scrollbar-width, 5px) !important;
                }
                [data-sidebar-terminal] .xterm .xterm-scrollable-element > .scrollbar.vertical > .slider {
                    width: 100% !important;
                    border-radius: 999px;
                    background: var(--dsw-alias-scrollbar-bg-l2, var(--dsh-scrollbar-thumb, #888));
                }
                [data-sidebar-terminal] .xterm .xterm-scrollable-element > .scrollbar.vertical > .slider:is(:hover, .active) {
                    background: var(--dsw-alias-scrollbar-hover-l2, var(--dsh-scrollbar-thumb-hover, #aaa));
                }
            `;
            document.head.append(style);

            // The xterm viewport uses a virtual scrollback and only listens for wheel input.
            let drag;
            document.addEventListener('touchstart', event => {
                drag = null;
                if (event.touches.length !== 1) return;
                const screen = event.target.closest?.('[data-sidebar-terminal] .xterm-screen');
                const viewport = screen?.closest('.xterm').querySelector('.xterm-scrollable-element');
                if (!viewport) return;
                const { identifier, clientX, clientY } = event.touches[0];
                drag = { viewport, identifier, x: clientX, y: clientY, scrolling: false };
            }, { capture: true, passive: true });
            document.addEventListener('touchmove', event => {
                if (!drag || event.touches.length !== 1 || !drag.viewport.isConnected) return;
                const { identifier, clientX, clientY } = event.touches[0];
                if (identifier !== drag.identifier) return;
                const dy = drag.y - clientY;
                if (!drag.scrolling) {
                    const dx = Math.abs(drag.x - clientX);
                    if (Math.max(dx, Math.abs(dy)) < 8) return;
                    if (dx >= Math.abs(dy)) {
                        drag = null;
                        return;
                    }
                    drag.scrolling = true;
                }
                if (event.cancelable) event.preventDefault();
                // Dispatch directly to the scrollbar so the gesture stays in the local history.
                const wheel = new WheelEvent('wheel', { deltaY: dy, cancelable: true });
                // Chromium gives synthetic wheelDeltaY the opposite sign from a real wheel.
                Object.defineProperty(wheel, 'wheelDeltaY', { value: undefined });
                drag.viewport.dispatchEvent(wheel);
                drag.y = clientY;
            }, { capture: true, passive: false });
            for (const type of ['touchend', 'touchcancel']) {
                document.addEventListener(type, () => { drag = null; }, { capture: true, passive: true });
            }
        })()
        """;
    private ScrollView status;
    private TextView message;
    private ProgressBar spinner;
    private Button retry;
    private Button termux;
    private boolean busy, rendered, pendingStart, hasResumed;
    private int generation;
    private String replyAction;
    private PendingIntent reply;
    private ValueCallback<Uri[]> fileCallback;
    private long exitDeadline;
    private Toast exitHint;

    // DSH switches panels inside one document, without adding WebView history.
    private static final String BACK_TO_CHAT = """
        (() => {
            const find = selector => document.querySelector(selector);
            const drawer = find('[data-sidebar-drawer]:not([data-sidebar-collapsed]) [data-sidebar-mask]');
            if (drawer) drawer.click();
            const overlay = [...document.querySelectorAll('[role=dialog], [role=menu], [aria-modal=true]')]
                .find(el => !el.matches('[data-shortcut-modal=sidebar]') &&
                    el.getClientRects().length && getComputedStyle(el).visibility === 'visible');
            if (overlay) {
                (overlay.contains(document.activeElement) ? document.activeElement : overlay)
                    .dispatchEvent(new KeyboardEvent('keydown', {key:'Escape', code:'Escape', bubbles:true, cancelable:true}));
            }
            if (find('[data-global-panel]')) {
                const session = find('[data-sidebar-list-area] [role=treeitem][aria-selected=true]');
                if (!session) return 'home';
                session.click();
                return 'handled';
            }
            const right = find('[data-sidebar-right-session]:not([hidden]) [data-sidebar-right-open] [data-sidebar-right-toggle]');
            if (right) right.click();
            if (drawer || right || overlay) return 'handled';
            return find('[data-conversation-scroll]') ? 'chat' : 'home';
        })()
        """;

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        active = new WeakReference<>(this);
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.rgb(16, 21, 31));
        // Android 15+ enforces edge-to-edge. Keep DSH and its input above the IME.
        root.setOnApplyWindowInsetsListener((v, insets) -> {
            if (android.os.Build.VERSION.SDK_INT >= 30) {
                keyboardVisible = insets.isVisible(WindowInsets.Type.ime());
                android.graphics.Insets i = insets.getInsets(
                    WindowInsets.Type.systemBars() | WindowInsets.Type.ime());
                v.setPadding(i.left, i.top, i.right, i.bottom);
            } else {
                v.setPadding(insets.getSystemWindowInsetLeft(), insets.getSystemWindowInsetTop(),
                    insets.getSystemWindowInsetRight(), insets.getSystemWindowInsetBottom());
            }
            updateTerminalKeys();
            return insets;
        });
        if (android.os.Build.VERSION.SDK_INT < 30) {
            android.graphics.Rect visible = new android.graphics.Rect();
            root.getViewTreeObserver().addOnGlobalLayoutListener(() -> {
                root.getWindowVisibleDisplayFrame(visible);
                keyboardVisible = root.getRootView().getHeight() - visible.bottom > dp(100);
                updateTerminalKeys();
            });
        }
        web = new WebView(this) {
            @Override public InputConnection onCreateInputConnection(EditorInfo info) {
                InputConnection connection = super.onCreateInputConnection(info);
                if (terminalInput && connection != null
                        && (info.inputType & InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT) {
                    info.inputType &= ~(InputType.TYPE_MASK_VARIATION | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT
                        | InputType.TYPE_TEXT_FLAG_AUTO_COMPLETE | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
                        | InputType.TYPE_TEXT_FLAG_CAP_WORDS | InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS);
                    info.inputType |= InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD
                        | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS;
                    info.imeOptions |= EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING;
                    return new InputConnectionWrapper(connection, false) {
                        @Override public boolean commitText(CharSequence text, int cursor) {
                            return sendModifiedLetter(text) || super.commitText(text, cursor);
                        }
                        @Override public boolean sendKeyEvent(KeyEvent event) {
                            if (event.getAction() == KeyEvent.ACTION_DOWN &&
                                    queueModifiedTerminalKey(event.getKeyCode(), event.getMetaState())) return true;
                            return super.sendKeyEvent(event);
                        }
                    };
                }
                return connection;
            }
        };
        web.setBackgroundColor(Color.rgb(16, 21, 31));
        WebSettings settings = web.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(true); // Android's document picker URIs only.
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        settings.setMediaPlaybackRequiresUserGesture(true);
        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, false);
        web.setWebViewClient(new WebViewClient() {
            @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (isLocal(uri)) return false;
                if (request.isForMainFrame() && request.hasGesture()
                        && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()))) {
                    new AlertDialog.Builder(MainActivity.this).setTitle("打开外部链接")
                        .setMessage("将使用手机浏览器打开：\n" + uri.getHost())
                        .setPositiveButton("打开", (d, w) -> {
                            try { startActivity(new Intent(Intent.ACTION_VIEW, uri)); }
                            catch (Exception ignored) { fail("找不到可用的浏览器。"); }
                        }).setNegativeButton("取消", null).show();
                }
                return true;
            }
            @Override public void onPageFinished(WebView view, String url) {
                if (!isLocal(Uri.parse(url))) return;
                view.evaluateJavascript(WATCH_TERMINAL_FOCUS, null);
                view.evaluateJavascript(ENABLE_SIDEBAR_TERMINAL_SCROLL, null);
                view.evaluateJavascript("JSON.stringify({auth:/dsh web authentication required/i.test(document.body.innerText),root:!!document.getElementById('root')})", value -> {
                    if (isFinishing()) return;
                    if (value != null && value.contains("\\\"auth\\\":true")) {
                        fail("DSH 认证未完成，请重试。后端保持运行，不会重启。");
                        return;
                    }
                    rendered = true;
                    busy = false;
                    status.setVisibility(View.GONE);
                    web.setVisibility(View.VISIBLE);
                    CookieManager.getInstance().flush();
                    Log.i(TAG, "PAGE_READY");
                });
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) fail("暂时无法连接 DSH，请点击重试。");
            }
            @Override public void onReceivedHttpError(WebView v, WebResourceRequest r, WebResourceResponse e) {
                if (r.isForMainFrame() && e.getStatusCode() >= 500)
                    fail("DSH 返回服务错误，请在 Termux 中检查后端日志。");
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public boolean onConsoleMessage(ConsoleMessage event) {
                String message = event.message();
                if (!(TERMINAL_FOCUS + "true").equals(message)
                        && !(TERMINAL_FOCUS + "false").equals(message)) return super.onConsoleMessage(event);
                boolean focused = message.equals(TERMINAL_FOCUS + "true");
                if (terminalInput != focused) {
                    terminalInput = focused;
                    updateTerminalKeys();
                    // WebView may have connected the IME before it reported the DOM focus change.
                    getSystemService(InputMethodManager.class).restartInput(web);
                }
                return true;
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (fileCallback != null) fileCallback.onReceiveValue(null);
                fileCallback = cb;
                Intent picker = new Intent(Intent.ACTION_OPEN_DOCUMENT).setType("*/*")
                    .addCategory(Intent.CATEGORY_OPENABLE)
                    .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE);
                try { startActivityForResult(picker, 24); }
                catch (Exception e) { fileCallback.onReceiveValue(null); fileCallback = null; }
                return true;
            }
        });
        LinearLayout terminalLayout = new LinearLayout(this);
        terminalLayout.setOrientation(LinearLayout.VERTICAL);
        terminalLayout.addView(web, new LinearLayout.LayoutParams(-1, 0, 1));
        terminalKeys = new LinearLayout(this);
        terminalKeys.setOrientation(LinearLayout.VERTICAL);
        terminalKeys.setVisibility(View.GONE);
        terminalLayout.addView(terminalKeys, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout topKeys = addTerminalKeyRow();
        addTerminalKey(topKeys, "Esc", KeyEvent.KEYCODE_ESCAPE, 0);
        shiftKey = addTerminalModifier(topKeys, "Shift", KeyEvent.META_SHIFT_ON);
        addTerminalKey(topKeys, "~", KeyEvent.KEYCODE_GRAVE, KeyEvent.META_SHIFT_ON);
        addTerminalKey(topKeys, "-", KeyEvent.KEYCODE_MINUS, 0);
        addTerminalKey(topKeys, "Home", KeyEvent.KEYCODE_MOVE_HOME, 0);
        addTerminalKey(topKeys, "↑", KeyEvent.KEYCODE_DPAD_UP, 0);
        addTerminalKey(topKeys, "End", KeyEvent.KEYCODE_MOVE_END, 0);

        LinearLayout bottomKeys = addTerminalKeyRow();
        addTerminalKey(bottomKeys, "Tab", KeyEvent.KEYCODE_TAB, 0);
        ctrlKey = addTerminalModifier(bottomKeys, "Ctrl", KeyEvent.META_CTRL_ON);
        addTerminalKey(bottomKeys, "/", KeyEvent.KEYCODE_SLASH, 0);
        addTerminalKey(bottomKeys, "|", KeyEvent.KEYCODE_BACKSLASH, KeyEvent.META_SHIFT_ON);
        addTerminalKey(bottomKeys, "←", KeyEvent.KEYCODE_DPAD_LEFT, 0);
        addTerminalKey(bottomKeys, "↓", KeyEvent.KEYCODE_DPAD_DOWN, 0);
        addTerminalKey(bottomKeys, "→", KeyEvent.KEYCODE_DPAD_RIGHT, 0);
        root.addView(terminalLayout, new FrameLayout.LayoutParams(-1, -1));
        status = new ScrollView(this);
        status.setFillViewport(true);
        status.setBackgroundColor(Color.rgb(16, 21, 31));
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER_HORIZONTAL);
        content.setPadding(dp(28), dp(24), dp(28), dp(32));
        status.addView(content);
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, 0, 3));

        ImageView icon = new ImageView(this);
        icon.setImageDrawable(getApplicationInfo().loadIcon(getPackageManager()));
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        content.addView(icon, new LinearLayout.LayoutParams(dp(88), dp(88)));
        TextView title = new TextView(this);
        title.setText("DeepSeek Harness");
        title.setTextSize(26);
        title.setTextColor(Color.WHITE);
        title.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams heading = new LinearLayout.LayoutParams(-1, -2);
        heading.topMargin = dp(16);
        content.addView(title, heading);
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, 0, 4));

        spinner = new ProgressBar(this);
        LinearLayout.LayoutParams spin = new LinearLayout.LayoutParams(dp(24), dp(24));
        spin.topMargin = dp(24);
        content.addView(spinner, spin);
        message = new TextView(this);
        message.setTextColor(Color.rgb(199, 209, 228));
        message.setTextSize(16);
        message.setGravity(Gravity.CENTER);
        message.setMaxWidth(dp(380));
        LinearLayout.LayoutParams caption = new LinearLayout.LayoutParams(-2, -2);
        caption.topMargin = dp(12);
        caption.bottomMargin = dp(12);
        content.addView(message, caption);
        retry = new Button(this); retry.setText("重试");
        retry.setOnClickListener(v -> connect()); content.addView(retry);
        termux = new Button(this); termux.setText("打开 Termux");
        termux.setOnClickListener(v -> {
            Intent intent = getPackageManager().getLaunchIntentForPackage("com.termux");
            if (intent != null) startActivity(intent); else fail("请先安装并配置 Termux。");
        });
        content.addView(termux);
        content.addView(new Space(this), new LinearLayout.LayoutParams(1, 0, 1));
        root.addView(status, new FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            WindowInsetsController bars = getWindow().getInsetsController();
            bars.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
            bars.hide(WindowInsets.Type.statusBars());
        } else {
            getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
        if (android.os.Build.VERSION.SDK_INT >= 33)
            getOnBackInvokedDispatcher().registerOnBackInvokedCallback(0, this::navigateBack);
        connect();
    }

    private int dp(int value) { return Math.round(value * getResources().getDisplayMetrics().density); }
    private LinearLayout addTerminalKeyRow() {
        LinearLayout row = new LinearLayout(this);
        terminalKeys.addView(row, new LinearLayout.LayoutParams(-1, dp(40)));
        return row;
    }
    private void addTerminalKey(LinearLayout row, String label, int code, int modifiers) {
        addTerminalButton(row, label, v -> {
            int pending = pendingTerminalModifiers.getAndSet(0);
            updateTerminalModifiers();
            sendTerminalKey(code, modifiers | pending);
        });
    }
    private Button addTerminalModifier(LinearLayout row, String label, int modifier) {
        return addTerminalButton(row, label, v -> {
            pendingTerminalModifiers.getAndUpdate(current -> current ^ modifier);
            updateTerminalModifiers();
        });
    }
    private Button addTerminalButton(LinearLayout row, String label, View.OnClickListener listener) {
        Button button = new Button(this, null, android.R.attr.borderlessButtonStyle);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setTextColor(Color.WHITE);
        button.setPadding(0, 0, 0, 0);
        button.setFocusable(false);
        button.setOnClickListener(listener);
        row.addView(button, new LinearLayout.LayoutParams(0, -1, 1));
        return button;
    }
    private void updateTerminalKeys() {
        if (ctrlKey == null) return;
        boolean visible = terminalInput && keyboardVisible;
        terminalKeys.setVisibility(visible ? View.VISIBLE : View.GONE);
        if (!visible) {
            pendingTerminalModifiers.set(0);
            updateTerminalModifiers();
        }
    }
    private void updateTerminalModifiers() {
        int pending = pendingTerminalModifiers.get();
        updateTerminalModifier(shiftKey, "Shift", (pending & KeyEvent.META_SHIFT_ON) != 0);
        updateTerminalModifier(ctrlKey, "Ctrl", (pending & KeyEvent.META_CTRL_ON) != 0);
    }
    private void updateTerminalModifier(Button button, String label, boolean selected) {
        button.setSelected(selected);
        button.setTextColor(selected ? Color.CYAN : Color.WHITE);
        button.setText(selected ? label + "✓" : label);
    }
    private boolean sendModifiedLetter(CharSequence text) {
        if (text == null || text.length() != 1) return false;
        char original = text.charAt(0);
        char c = Character.toLowerCase(original);
        if (c < 'a' || c > 'z') return false;
        return queueModifiedTerminalKey(KeyEvent.KEYCODE_A + c - 'a',
            c == original ? 0 : KeyEvent.META_SHIFT_ON);
    }
    private boolean queueModifiedTerminalKey(int code, int modifiers) {
        int pending = pendingTerminalModifiers.getAndSet(0);
        if (pending == 0) return false;
        main.post(() -> {
            updateTerminalModifiers();
            sendTerminalKey(code, modifiers | pending);
        });
        return true;
    }
    private void sendTerminalKey(int code, int modifiers) {
        if (!terminalInput) return;
        long now = SystemClock.uptimeMillis();
        KeyEvent down = new KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, modifiers,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, android.view.InputDevice.SOURCE_KEYBOARD);
        web.dispatchKeyEvent(down);
        web.dispatchKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP));
    }
    static boolean isLocal(Uri uri) {
        return "http".equals(uri.getScheme()) && "127.0.0.1".equals(uri.getHost())
            && uri.getPort() == 3080 && uri.getUserInfo() == null;
    }
    private void showStarting() {
        message.setText("正在启动中"); spinner.setVisibility(View.VISIBLE); retry.setVisibility(View.GONE);
        termux.setVisibility(View.GONE);
        status.setVisibility(View.VISIBLE);
    }
    private void fail(String text) {
        busy = false; replyAction = null;
        if (reply != null) { reply.cancel(); reply = null; }
        message.setText(text); spinner.setVisibility(View.GONE); retry.setVisibility(View.VISIBLE);
        termux.setVisibility(View.VISIBLE);
        status.setVisibility(View.VISIBLE);
        Log.i(TAG, "CONNECTION_NEEDS_ATTENTION");
    }

    private void connect() {
        if (busy || isFinishing()) return;
        busy = true;
        final int ticket = ++generation;
        if (!rendered || status.getVisibility() == View.VISIBLE) showStarting();
        final String cookies = CookieManager.getInstance().getCookie(ORIGIN);
        worker.execute(() -> {
            int result = probe(cookies);
            if (result == -1) {
                try { Thread.sleep(700); } catch (InterruptedException e) { return; }
                result = probe(cookies);
            }
            final int code = result;
            main.post(() -> {
                if (ticket != generation || isFinishing()) return;
                if (code == 200) {
                    Log.i(TAG, "BACKEND_READY_NO_START");
                    if (rendered) { busy = false; status.setVisibility(View.GONE); }
                    else web.loadUrl(ORIGIN);
                } else if (code == 401 || code == 403) {
                    Log.i(TAG, "BACKEND_ALIVE_AUTH_ONLY");
                    bridge(false);
                } else if (code == -1) {
                    bridge(true);
                } else fail("本机端口有响应，但不是可用的 DSH 页面。请检查 Termux 中的后端，不会自动重启现有进程。");
            });
        });
        main.postDelayed(() -> {
            if (busy && generation == ticket) fail("连接等待超时。可点击重试，或打开 Termux 查看后端提示。");
        }, 240000);
    }

    // A failed TCP/HTTP connection is different from an authentication failure.
    private int probe(String cookie) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(ORIGIN).openConnection(Proxy.NO_PROXY);
            c.setConnectTimeout(2500); c.setReadTimeout(4000); c.setInstanceFollowRedirects(false);
            if (cookie != null) c.setRequestProperty("Cookie", cookie);
            int code = c.getResponseCode();
            if (code == 200 || code == 401 || code == 403) {
                InputStream stream = code == 200 ? c.getInputStream() : c.getErrorStream();
                byte[] bytes = new byte[8192]; int count = stream == null ? 0 : stream.read(bytes);
                String body = count > 0 ? new String(bytes, 0, count, StandardCharsets.UTF_8).toLowerCase() : "";
                return body.contains("dsh") || body.contains("deepseek") ? code : 0;
            }
            return 0;
        } catch (java.io.IOException e) {
            return -1;
        } finally { if (c != null) c.disconnect(); }
    }

    private Intent command(String... arguments) {
        return new Intent("com.termux.RUN_COMMAND")
            .setClassName("com.termux", "com.termux.app.RunCommandService")
            .putExtra("com.termux.RUN_COMMAND_PATH", PYTHON)
            .putExtra("com.termux.RUN_COMMAND_ARGUMENTS", arguments)
            .putExtra("com.termux.RUN_COMMAND_WORKDIR", TERMUX_HOME)
            .putExtra("com.termux.RUN_COMMAND_BACKGROUND", true)
            .putExtra("com.termux.RUN_COMMAND_COMMAND_LABEL", "DeepSeek Harness");
    }
    private void bridge(boolean start) {
        pendingStart = start;
        showStarting();
        if (checkSelfPermission(PERMISSION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{PERMISSION}, 23);
            return;
        }
        try {
            if (start) {
                startService(command(TERMUX_HOME + "/.local/share/dsh-phone/manager.py", "serve"));
                Log.i(TAG, "BACKEND_START_REQUESTED");
            }
            replyAction = getPackageName() + ".bridge." + UUID.randomUUID();
            Intent callback = new Intent(this, BridgeResultReceiver.class).setAction(replyAction);
            reply = PendingIntent.getBroadcast(this, 0, callback,
                PendingIntent.FLAG_CANCEL_CURRENT | PendingIntent.FLAG_ONE_SHOT | PendingIntent.FLAG_MUTABLE);
            Intent intent = command(TERMUX_HOME + "/.local/share/dsh-phone/app-bridge.py");
            intent.putExtra("com.termux.RUN_COMMAND_PENDING_INTENT", reply);
            startService(intent);
        } catch (Exception e) {
            fail("无法调用 Termux。请确认已安装 Termux、允许外部命令，并授予本 App 的 Termux 命令权限。");
        }
    }

    void onBridgeResult(Intent intent) {
        if (replyAction == null || !replyAction.equals(intent.getAction())) return;
        replyAction = null; reply = null;
        Bundle result = intent.getBundleExtra("result");
        if (result == null || result.getInt("exitCode", -1) != 0 || result.getInt("err", -1) != -1) {
            fail("Termux 未能准备好 DSH。请打开 Termux 检查启动配置，再点击重试。");
            return;
        }
        try {
            JSONObject data = new JSONObject(result.getString("stdout", "").trim());
            Uri uri = Uri.parse(data.getString("url"));
            if (!isLocal(uri) || !"/".equals(uri.getPath()) || uri.getQuery() == null
                    || data.getInt("port") != 3080) throw new IllegalArgumentException();
            // This URL is a credential. Never log it or persist it to shared storage.
            web.loadUrl(uri.toString());
            Log.i(TAG, "AUTH_HANDOFF_RECEIVED");
        } catch (Exception e) { fail("收到的 DSH 认证信息无效，请检查本机桥接脚本。"); }
    }

    @Override public void onRequestPermissionsResult(int request, String[] names, int[] grants) {
        super.onRequestPermissionsResult(request, names, grants);
        if (request == 23) {
            if (grants.length > 0 && grants[0] == PackageManager.PERMISSION_GRANTED) bridge(pendingStart);
            else fail("尚未允许调用 Termux。请在应用权限中允许“在 Termux 环境中运行命令”，然后重试。");
        }
    }
    @Override protected void onActivityResult(int request, int result, Intent data) {
        super.onActivityResult(request, result, data);
        if (request == 24 && fileCallback != null) {
            fileCallback.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(result, data));
            fileCallback = null;
        }
    }
    @Override protected void onResume() {
        super.onResume(); web.onResume();
        if (hasResumed && !busy) connect();
        hasResumed = true;
    }
    @Override protected void onPause() {
        clearExitHint();
        CookieManager.getInstance().flush(); web.onPause(); super.onPause();
    }
    @Override public void onBackPressed() {
        navigateBack();
    }
    private void navigateBack() {
        if (status.getVisibility() == View.VISIBLE) {
            moveTaskToBack(true);
            return;
        }
        long pressedAt = SystemClock.elapsedRealtime();
        web.evaluateJavascript(BACK_TO_CHAT, result -> {
            if (!hasWindowFocus() || isFinishing() || isDestroyed()) return;
            if ("\"chat\"".equals(result)) {
                if (pressedAt <= exitDeadline && exitHint != null) {
                    clearExitHint();
                    moveTaskToBack(true);
                } else {
                    clearExitHint();
                    exitDeadline = pressedAt + 2000;
                    exitHint = Toast.makeText(this, "再按一次返回退出", Toast.LENGTH_SHORT);
                    exitHint.show();
                }
            } else {
                clearExitHint();
                if ("\"home\"".equals(result)) web.loadUrl(ORIGIN);
            }
        });
    }
    private void clearExitHint() {
        exitDeadline = 0;
        if (exitHint != null) exitHint.cancel();
        exitHint = null;
    }
    @Override protected void onDestroy() {
        if (active.get() == this) active.clear();
        if (reply != null) reply.cancel();
        if (fileCallback != null) fileCallback.onReceiveValue(null);
        worker.shutdownNow(); main.removeCallbacksAndMessages(null);
        web.destroy(); super.onDestroy();
    }
}

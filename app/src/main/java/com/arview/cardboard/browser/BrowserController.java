package com.arview.cardboard.browser;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.StateListDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.JavascriptInterface;
import android.webkit.WebResourceRequest;
import android.widget.Button;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.arview.cardboard.R;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import org.json.JSONObject;

/**
 * A real Android WebView rendered into an off-screen virtual display. The VR
 * renderer reads RGBA frames from the supplied ImageReader and paints them on
 * a world-anchored browser panel. Touch input is synthesized from the VR hand
 * pointer and dispatched directly to the browser's view hierarchy.
 */
public final class BrowserController {
    private static final String TAG = "ARViewBrowser";
    public static final int WIDTH = 1280;
    public static final int HEIGHT = 800;
    private static final int DENSITY_DPI = 240;

    private static final int BACKGROUND = 0xFF141416;
    private static final int FIELD = 0xFF26262A;
    private static final int KEY = 0xFF2C2C30;
    private static final int KEY_STRONG = 0xFF3A3A40;
    private static final int PRESSED = 0xFF5A5A62;
    private static final int TEXT = 0xFFF7F7F8;
    private static final int TEXT_2 = 0xFFA8A8B0;

    private static final String HOME_URL = "https://arview.local/home";
    private static final String HELP_URL = "https://arview.local/help";
    private static final String SEARCH_URL = "https://www.google.com/search?q=";

    private final Context activityContext;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    private ImageReader imageReader;
    private VirtualDisplay virtualDisplay;
    private Presentation presentation;
    private WebView webView;
    private View rootView;
    private TextView addressView;
    private LinearLayout keyboardContainer;
    private TextView editView;
    private final StringBuilder editBuffer = new StringBuilder();
    private boolean keyboardVisible;
    private boolean editingField;
    private boolean fieldPassword;
    private boolean fieldMultiline;
    private boolean shiftActive;
    private boolean pendingFieldKeyboard;
    private String pendingFieldTag;
    private String pendingFieldType;
    private String pendingFieldValue;
    private ImageButton shiftButton;
    private LinearLayout keys;
    private boolean russian = true;
    private boolean symbols;
    private final List<Button> letterButtons = new ArrayList<>();
    private String currentUrl = HOME_URL;
    private long touchDownTime;
    private boolean touchActive;
    private float density = 1f;

    private static final String PAGE_HEAD =
            "<!doctype html><html><head>"
                    + "<meta name='viewport' content='width=device-width, initial-scale=1'><style>"
                    + "*{box-sizing:border-box}"
                    + "html,body{margin:0;min-height:100%;background:#141416;color:#f7f7f8;"
                    + "font-family:sans-serif;-webkit-tap-highlight-color:transparent}"
                    + "a{color:inherit;text-decoration:none}a:active{opacity:.6}"
                    + "main{max-width:620px;margin:0 auto;padding:0 24px}"
                    + ".search{display:block;margin:88px 0 22px;padding:20px 28px;font-size:21px;"
                    + "border-radius:99px;background:#26262a;color:#a8a8b0}"
                    + ".tiles{display:grid;grid-template-columns:repeat(4,1fr);gap:14px}"
                    + ".tiles a{padding:26px 0;border-radius:22px;background:#1e1e21;"
                    + "text-align:center;font-size:18px}"
                    + "h1{font-size:28px;font-weight:500;margin:34px 0 12px}"
                    + "dl{margin:0 0 30px}dl div{display:flex;gap:20px;padding:15px 0;"
                    + "border-top:1px solid #2a2a2e;font-size:18px;line-height:1.4}"
                    + "dt{width:220px;flex:none;font-weight:500}dd{margin:0;color:#a8a8b0}"
                    + "</style></head><body><main>";

    private static final String HOME_HTML = PAGE_HEAD
            + "<a class='search' href='https://arview.local/search'>Поиск или адрес</a>"
            + "<div class='tiles'>"
            + "<a href='https://ya.ru'>Яндекс</a>"
            + "<a href='https://www.google.com'>Google</a>"
            + "<a href='https://m.youtube.com'>YouTube</a>"
            + "<a href='https://ru.wikipedia.org'>Википедия</a>"
            + "</div></main></body></html>";

    private static String row(String what, String how) {
        return "<div><dt>" + what + "</dt><dd>" + how + "</dd></div>";
    }

    private static final String HELP_HTML = PAGE_HEAD
            + "<h1>Жесты</h1><dl>"
            + row("Навести", "Поверни кисть: курсор продолжает линию ладони.")
            + row("Нажать", "Сведи большой и указательный пальцы.")
            + row("Листать и тянуть", "Сведи пальцы и веди рукой.")
            + row("Скрыть меню", "Подержи вместе большой палец и мизинец. "
            + "Тот же жест вернёт меню туда, куда ты смотришь.")
            + "</dl><h1>Без рук</h1><dl>"
            + row("В очках", "Посмотри на кнопку и коснись экрана или нажми «Громкость +».")
            + row("Без очков", "Нажимай прямо на экран телефона.")
            + row("Громкость −", "Коротко — окна перед собой, долго — выход.")
            + "</dl><h1>Окна</h1><dl>"
            + row("Переместить", "Потяни за полоску под меню.")
            + row("Размер браузера", "Потяни за кружок у правого верхнего угла.")
            + "</dl><h1>Если неудобно смотреть</h1><dl>"
            + row("Двоится", "Настройки → Линзы → Сведение.")
            + row("Двоится по вертикали", "Настройки → Линзы → Высота глаз.")
            + row("Прямые линии гнутся", "Настройки → Линзы → Искажение.")
            + row("Глубина вывернута", "Настройки → Линзы → Поменять глаза.")
            + "</dl><h1>Приложения</h1><dl>"
            + row("Кубики", "Сведи пальцы на кубике, чтобы взять. Разведи, чтобы бросить.")
            + row("Тир", "Щипок стреляет. Время идёт, пока ты двигаешься.")
            + row("Рисование", "Щипок рисует. Отменить можно четыре последних действия.")
            + row("Гора", "Сожми кулак на уступе и тяни вниз. "
            + "Отпустишь обе руки — упадёшь.")
            + "</dl></main></body></html>";

    private static final String SHIFT = "shift";
    private static final String ERASE = "erase";
    private static final String ENTER = "enter";
    private static final String SPACE = "space";
    private static final String LANGUAGE = "language";
    private static final String SYMBOLS = "symbols";

    private static final String[] RUSSIAN = {"йцукенгшщзхъ", "фывапролджэё", "ячсмитьбю"};
    private static final String[] ENGLISH = {"qwertyuiop", "asdfghjkl", "zxcvbnm"};
    private static final String[] SIGNS = {"1234567890", "@#$%&-+()/", "*\"':;!?=_"};

    private static final String INPUT_JS =
            "(function(){\n"
                    + "  if (window.__arviewInputReady) return;\n"
                    + "  window.__arviewInputReady = true;\n"
                    + "  window.__arviewField = null;\n"
                    + "  function editable(el) {\n"
                    + "    if (!el) return false;\n"
                    + "    var tag = el.tagName;\n"
                    + "    if (el.isContentEditable) return true;\n"
                    + "    if (tag === 'TEXTAREA') return !el.readOnly;\n"
                    + "    if (tag !== 'INPUT') return false;\n"
                    + "    if (el.readOnly) return false;\n"
                    + "    var type = (el.type || 'text').toLowerCase();\n"
                    + "    return !(type === 'checkbox' || type === 'radio' || type === 'button'\n"
                    + "      || type === 'submit' || type === 'reset' || type === 'file'\n"
                    + "      || type === 'image' || type === 'range' || type === 'color'\n"
                    + "      || type === 'hidden' || type === 'date' || type === 'time'\n"
                    + "      || type === 'datetime-local' || type === 'month' || type === 'week');\n"
                    + "  }\n"
                    + "  function valueOf(el) {\n"
                    + "    return el.isContentEditable ? (el.textContent || '') : (el.value || '');\n"
                    + "  }\n"
                    + "  function notify(el) {\n"
                    + "    if (!window.ARViewInput) return;\n"
                    + "    var tag = el.isContentEditable ? 'contenteditable' : el.tagName.toLowerCase();\n"
                    + "    window.ARViewInput.onFieldFocus(tag, (el.type || '').toLowerCase(), valueOf(el));\n"
                    + "  }\n"
                    + "  function hostOf(el) {\n"
                    + "    if (!el) return null;\n"
                    + "    if (el.isContentEditable) {\n"
                    + "      var ce = el.closest ? el.closest('[contenteditable]') : null;\n"
                    + "      return ce || el;\n"
                    + "    }\n"
                    + "    var f = el.closest ? el.closest('input, textarea') : null;\n"
                    + "    return f || el;\n"
                    + "  }\n"
                    + "  var lastNotifyAt = 0;\n"
                    + "  function activate(el) {\n"
                    + "    var host = hostOf(el); if (!host || !editable(host)) return;\n"
                    + "    var now = Date.now();\n"
                    + "    if (host === window.__arviewField && now - lastNotifyAt < 800) return;\n"
                    + "    window.__arviewField = host;\n"
                    + "    lastNotifyAt = now;\n"
                    + "    notify(host);\n"
                    + "  }\n"
                    + "  document.addEventListener('focusin', function(e) {\n"
                    + "    var el = e.target;\n"
                    + "    if (!editable(el)) return;\n"
                    + "    activate(el);\n"
                    + "  }, true);\n"
                    + "  document.addEventListener('pointerdown', function(e) {\n"
                    + "    activate(e.target);\n"
                    + "  }, true);\n"
                    + "  document.addEventListener('touchstart', function(e) {\n"
                    + "    activate(e.target);\n"
                    + "  }, true);\n"
                    + "  window.__arviewSetField = function(value) {\n"
                    + "    var el = window.__arviewField; if (!el) return;\n"
                    + "    try {\n"
                    + "      if (el.isContentEditable) {\n"
                    + "        el.textContent = value;\n"
                    + "      } else {\n"
                    + "        var proto = el.tagName === 'TEXTAREA' ? HTMLTextAreaElement.prototype : HTMLInputElement.prototype;\n"
                    + "        var desc = Object.getOwnPropertyDescriptor(proto, 'value');\n"
                    + "        if (desc && desc.set) desc.set.call(el, value); else el.value = value;\n"
                    + "      }\n"
                    + "      try {\n"
                    + "        el.dispatchEvent(new InputEvent('input', {bubbles:true, inputType:'insertText', data:null}));\n"
                    + "      } catch (e) {\n"
                    + "        el.dispatchEvent(new Event('input', {bubbles:true}));\n"
                    + "      }\n"
                    + "      el.dispatchEvent(new Event('change', {bubbles:true}));\n"
                    + "      if (!el.isContentEditable) {\n"
                    + "        try { el.setSelectionRange(value.length, value.length); } catch (e) {}\n"
                    + "      }\n"
                    + "    } catch (e) {}\n"
                    + "  };\n"
                    + "  window.__arviewBlurField = function() {\n"
                    + "    var el = window.__arviewField;\n"
                    + "    window.__arviewField = null;\n"
                    + "    if (el) { try { el.blur(); } catch (e) {} }\n"
                    + "  };\n"
                    + "  window.__arviewEnterField = function() {\n"
                    + "    var el = window.__arviewField; if (!el) return;\n"
                    + "    try {\n"
                    + "      var ev = new KeyboardEvent('keydown', {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true, cancelable:true});\n"
                    + "      var proceed = el.dispatchEvent(ev);\n"
                    + "      el.dispatchEvent(new KeyboardEvent('keyup', {key:'Enter', code:'Enter', keyCode:13, which:13, bubbles:true, cancelable:true}));\n"
                    + "      if (proceed && el.form) {\n"
                    + "        if (el.form.requestSubmit) el.form.requestSubmit(); else el.form.submit();\n"
                    + "      }\n"
                    + "    } catch (e) {}\n"
                    + "  };\n"
                    + "  window.__arviewRevealField = function() {\n"
                    + "    var el = window.__arviewField;\n"
                    + "    if (el) { try { el.scrollIntoView({block:'center'}); } catch (e) {} }\n"
                    + "  };\n"
                    + "  if (document.activeElement && editable(document.activeElement)) {\n"
                    + "    window.__arviewField = document.activeElement;\n"
                    + "    notify(window.__arviewField);\n"
                    + "  }\n"
                    + "})();\n";

    public BrowserController(Context activityContext) throws Exception {
        this.activityContext = activityContext;
        try {
            imageReader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 3);
            DisplayManager displayManager =
                    (DisplayManager) activityContext.getSystemService(Context.DISPLAY_SERVICE);
            if (displayManager == null) {
                throw new IllegalStateException("DisplayManager unavailable");
            }
            virtualDisplay = displayManager.createVirtualDisplay(
                    "ARViewBrowser",
                    WIDTH,
                    HEIGHT,
                    DENSITY_DPI,
                    imageReader.getSurface(),
                    DisplayManager.VIRTUAL_DISPLAY_FLAG_OWN_CONTENT_ONLY
                            | DisplayManager.VIRTUAL_DISPLAY_FLAG_PRESENTATION);
            if (virtualDisplay == null) {
                throw new IllegalStateException("VirtualDisplay creation failed");
            }
            presentation = new Presentation(activityContext, virtualDisplay.getDisplay());
            presentation.requestWindowFeature(Window.FEATURE_NO_TITLE);
            Window window = presentation.getWindow();
            if (window != null) {
                window.setFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN,
                        WindowManager.LayoutParams.FLAG_FULLSCREEN);
                window.setLayout(ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT);
            }
            presentation.setCanceledOnTouchOutside(false);
            density = presentation.getContext().getResources()
                    .getDisplayMetrics().density;
            rootView = buildUi(presentation.getContext());
            presentation.setContentView(rootView);
            presentation.show();
            loadHomePage();
        } catch (Throwable t) {
            closeResources();
            if (t instanceof Exception) {
                throw (Exception) t;
            }
            throw new Exception("Could not start browser", t);
        }
    }

    public ImageReader getImageReader() {
        return imageReader;
    }

    public int getWidth() {
        return WIDTH;
    }

    public int getHeight() {
        return HEIGHT;
    }

    /** Must be called on the UI thread. */
    public void pause() {
        if (webView != null) {
            webView.onPause();
            webView.pauseTimers();
        }
    }

    /** Must be called on the UI thread. */
    public void resume() {
        if (webView != null) {
            webView.onResume();
            webView.resumeTimers();
        }
    }

    public void dispatchTouch(float x, float y, int action) {
        mainHandler.post(() -> dispatchTouchOnMain(clamp(x, 0f, WIDTH - 1f),
                clamp(y, 0f, HEIGHT - 1f), action));
    }

    public void cancelTouch() {
        mainHandler.post(() -> {
            if (touchActive) {
                dispatchTouchOnMain(WIDTH * 0.5f, HEIGHT * 0.5f, MotionEvent.ACTION_CANCEL);
            }
        });
    }

    private void dispatchTouchOnMain(float x, float y, int action) {
        if (rootView == null) {
            return;
        }
        long now = SystemClock.uptimeMillis();
        if (action == MotionEvent.ACTION_DOWN) {
            touchDownTime = now;
            touchActive = true;
        } else if (!touchActive) {
            return;
        }
        MotionEvent event = MotionEvent.obtain(touchDownTime, now, action, x, y, 0);
        event.setSource(InputDevice.SOURCE_TOUCHSCREEN);
        try {
            rootView.dispatchTouchEvent(event);
        } catch (Throwable t) {
            Log.w(TAG, "Browser touch dispatch failed", t);
        } finally {
            event.recycle();
        }
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            touchActive = false;
            if (pendingFieldKeyboard) {
                pendingFieldKeyboard = false;
                String tag = pendingFieldTag == null ? "" : pendingFieldTag;
                String type = pendingFieldType == null ? "" : pendingFieldType;
                String value = pendingFieldValue == null ? "" : pendingFieldValue;
                pendingFieldTag = null;
                pendingFieldType = null;
                pendingFieldValue = null;
                showFieldKeyboard(tag, type, value);
            }
        }
    }

    /** Must be called on the UI thread. */
    public void destroy() {
        mainHandler.removeCallbacksAndMessages(null);
        if (webView != null) {
            try {
                webView.stopLoading();
                webView.loadUrl("about:blank");
            } catch (Throwable ignored) {
            }
        }
        closeResources();
    }

    private void closeResources() {
        if (webView != null) {
            try {
                ViewGroup parent = (ViewGroup) webView.getParent();
                if (parent != null) {
                    parent.removeView(webView);
                }
                webView.destroy();
            } catch (Throwable t) {
                Log.w(TAG, "WebView destroy failed", t);
            }
            webView = null;
        }
        if (presentation != null) {
            try {
                presentation.dismiss();
            } catch (Throwable t) {
                Log.w(TAG, "Presentation dismiss failed", t);
            }
            presentation = null;
        }
        if (virtualDisplay != null) {
            try {
                virtualDisplay.release();
            } catch (Throwable t) {
                Log.w(TAG, "VirtualDisplay release failed", t);
            }
            virtualDisplay = null;
        }
        if (imageReader != null) {
            try {
                imageReader.close();
            } catch (Throwable t) {
                Log.w(TAG, "ImageReader close failed", t);
            }
            imageReader = null;
        }
        rootView = null;
    }

    private View buildUi(Context ui) {
        LinearLayout root = new LinearLayout(ui);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BACKGROUND);

        LinearLayout toolbar = new LinearLayout(ui);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(dp(ui, 14), dp(ui, 8), dp(ui, 14), dp(ui, 8));
        root.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ui, 68)));

        ImageButton back = iconButton(ui, R.drawable.ic_back, Color.TRANSPARENT);
        back.setOnClickListener(v -> {
            if (keyboardVisible) {
                dismissKeyboard();
            } else if (webView != null && webView.canGoBack()) {
                webView.goBack();
            }
        });
        ImageButton forward = iconButton(ui, R.drawable.ic_forward, Color.TRANSPARENT);
        forward.setOnClickListener(v -> {
            dismissKeyboard();
            if (webView != null && webView.canGoForward()) {
                webView.goForward();
            }
        });
        ImageButton home = iconButton(ui, R.drawable.ic_home, Color.TRANSPARENT);
        home.setOnClickListener(v -> {
            dismissKeyboard();
            loadHomePage();
        });
        ImageButton reload = iconButton(ui, R.drawable.ic_reload, Color.TRANSPARENT);
        reload.setOnClickListener(v -> {
            dismissKeyboard();
            if (isHelpUrl(currentUrl)) {
                loadHelpPage();
            } else if (isHomeUrl(currentUrl)) {
                loadHomePage();
            } else if (webView != null) {
                webView.reload();
            }
        });

        addressView = new TextView(ui);
        addressView.setSingleLine(true);
        addressView.setEllipsize(TextUtils.TruncateAt.END);
        addressView.setTextSize(17f);
        addressView.setGravity(Gravity.CENTER);
        addressView.setPadding(dp(ui, 20), 0, dp(ui, 20), 0);
        addressView.setBackground(pressable(FIELD, 26f));
        addressView.setOnClickListener(v -> onAddressBarClicked());
        LinearLayout.LayoutParams addressParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        addressParams.setMargins(dp(ui, 10), 0, dp(ui, 10), 0);

        LinearLayout.LayoutParams square = new LinearLayout.LayoutParams(dp(ui, 56),
                ViewGroup.LayoutParams.MATCH_PARENT);
        toolbar.addView(back, square);
        toolbar.addView(forward, square);
        toolbar.addView(addressView, addressParams);
        toolbar.addView(reload, square);
        toolbar.addView(home, square);

        webView = new WebView(ui);
        webView.setBackgroundColor(BACKGROUND);
        webView.addJavascriptInterface(new InputBridge(), "ARViewInput");
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setSupportZoom(true);
        settings.setBuiltInZoomControls(false);
        settings.setSupportMultipleWindows(false);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageStarted(WebView view, String url, android.graphics.Bitmap favicon) {
                pendingFieldKeyboard = false;
                pendingFieldTag = null;
                pendingFieldType = null;
                pendingFieldValue = null;
                if (keyboardVisible) {
                    hideKeyboardUi();
                }
                currentUrl = url;
                updateAddressBar();
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                currentUrl = url;
                updateAddressBar();
                view.evaluateJavascript(INPUT_JS, null);
            }

            @Override
            public void onPageCommitVisible(WebView view, String url) {
                view.evaluateJavascript(INPUT_JS, null);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (loadLocalUrl(url)) {
                    return true;
                }
                return false;
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                String url = request.getUrl() == null ? null : request.getUrl().toString();
                if (loadLocalUrl(url)) {
                    return true;
                }
                return false;
            }
        });
        root.addView(webView, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.0f));

        keyboardContainer = new LinearLayout(ui);
        keyboardContainer.setOrientation(LinearLayout.VERTICAL);
        keyboardContainer.setVisibility(View.GONE);
        keyboardContainer.setPadding(dp(ui, 12), dp(ui, 8), dp(ui, 12), dp(ui, 14));

        LinearLayout header = new LinearLayout(ui);
        editView = new TextView(ui);
        editView.setSingleLine(true);
        editView.setEllipsize(TextUtils.TruncateAt.START);
        editView.setTextSize(20f);
        editView.setGravity(Gravity.CENTER_VERTICAL);
        editView.setPadding(dp(ui, 22), 0, dp(ui, 22), 0);
        editView.setBackground(pressable(FIELD, 26f));
        header.addView(editView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        ImageButton close = iconButton(ui, R.drawable.ic_close, Color.TRANSPARENT);
        close.setOnClickListener(v -> dismissKeyboard());
        header.addView(close, new LinearLayout.LayoutParams(dp(ui, 60),
                ViewGroup.LayoutParams.MATCH_PARENT));
        keyboardContainer.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.85f));
        keys = new LinearLayout(ui);
        keys.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams keysParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 4f);
        keysParams.topMargin = dp(ui, 6);
        keyboardContainer.addView(keys, keysParams);
        buildKeys();
        root.addView(keyboardContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.6f));
        return root;
    }

    /** Fills the keyboard for the current language or for the signs. */
    private void buildKeys() {
        Context ui = keys.getContext();
        keys.removeAllViews();
        letterButtons.clear();
        String[] rows = symbols ? SIGNS : russian ? RUSSIAN : ENGLISH;
        for (int i = 0; i < 3; i++) {
            LinearLayout row = newRow(ui);
            if (i == 2 && !symbols) {
                shiftButton = keyIcon(ui, R.drawable.ic_shift, KEY_STRONG);
                shiftButton.setOnClickListener(v -> onKeyPressed(SHIFT));
                row.addView(shiftButton, keyParams(ui, 1.4f));
            }
            for (char letter : rows[i].toCharArray()) {
                String key = String.valueOf(letter);
                Button button = keyButton(ui, key, key, KEY);
                if (!symbols) {
                    letterButtons.add(button);
                }
                row.addView(button, keyParams(ui, 1f));
            }
            if (i == 2) {
                ImageButton erase = keyIcon(ui, R.drawable.ic_backspace, KEY_STRONG);
                erase.setOnClickListener(v -> onKeyPressed(ERASE));
                row.addView(erase, keyParams(ui, 1.4f));
            }
        }
        LinearLayout row = newRow(ui);
        row.addView(keyButton(ui, symbols ? "АБВ" : "123", SYMBOLS, KEY_STRONG),
                keyParams(ui, 1.4f));
        row.addView(keyButton(ui, russian ? "EN" : "РУ", LANGUAGE, KEY_STRONG),
                keyParams(ui, 1.1f));
        row.addView(keyButton(ui, "/", "/", KEY), keyParams(ui, 0.9f));
        row.addView(keyButton(ui, "", SPACE, KEY), keyParams(ui, 4.4f));
        row.addView(keyButton(ui, ",", ",", KEY), keyParams(ui, 0.9f));
        row.addView(keyButton(ui, ".", ".", KEY), keyParams(ui, 0.9f));
        ImageButton enter = keyIcon(ui, R.drawable.ic_enter, TEXT);
        enter.setColorFilter(BACKGROUND);
        enter.setOnClickListener(v -> onKeyPressed(ENTER));
        row.addView(enter, keyParams(ui, 1.6f));
        setShift(shiftActive);
    }

    private LinearLayout newRow(Context ui) {
        LinearLayout row = new LinearLayout(ui);
        keys.addView(row, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        return row;
    }

    private LinearLayout.LayoutParams keyParams(Context ui, float weight) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, weight);
        int gap = dp(ui, 3);
        params.setMargins(gap, gap, gap, gap);
        return params;
    }

    private Button keyButton(Context ui, String label, String key, int color) {
        Button button = new Button(ui);
        button.setText(label);
        button.setTextSize(21f);
        button.setTextColor(TEXT);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(0, 0, 0, 0);
        button.setStateListAnimator(null);
        button.setBackground(pressable(color, 12f));
        button.setFocusable(false);
        button.setOnClickListener(v -> onKeyPressed(key));
        return button;
    }

    /** Icons come from the app itself: the virtual display has its own context. */
    private ImageButton iconButton(Context ui, int icon, int color) {
        ImageButton button = new ImageButton(ui);
        button.setImageDrawable(activityContext.getDrawable(icon).mutate());
        button.setScaleType(ImageView.ScaleType.FIT_CENTER);
        int inset = dp(ui, 12);
        button.setPadding(inset, inset, inset, inset);
        button.setBackground(pressable(color, color == Color.TRANSPARENT ? 28f : 12f));
        button.setFocusable(false);
        return button;
    }

    private ImageButton keyIcon(Context ui, int icon, int color) {
        ImageButton button = iconButton(ui, icon, color);
        int inset = dp(ui, 16);
        button.setPadding(inset, inset, inset, inset);
        return button;
    }

    private StateListDrawable pressable(int color, float radiusDp) {
        StateListDrawable states = new StateListDrawable();
        states.addState(new int[]{android.R.attr.state_pressed}, rounded(PRESSED, radiusDp));
        states.addState(new int[0], rounded(color, radiusDp));
        return states;
    }

    private GradientDrawable rounded(int color, float radiusDp) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radiusDp * density);
        return drawable;
    }

    private int dp(Context ui, float value) {
        return Math.round(value * ui.getResources().getDisplayMetrics().density);
    }

    private void onAddressBarClicked() {
        if (keyboardVisible && !editingField) {
            return;
        }
        if (editingField) {
            dismissKeyboard();
        }
        showAddressKeyboard();
    }

    private void showAddressKeyboard() {
        if (keyboardContainer == null) {
            return;
        }
        if (editingField) {
            dismissKeyboard();
        }
        editingField = false;
        fieldPassword = false;
        fieldMultiline = false;
        keyboardVisible = true;
        editBuffer.setLength(0);
        setShift(false);
        updateEditView();
        if (webView != null) {
            webView.setVisibility(View.GONE);
        }
        keyboardContainer.setVisibility(View.VISIBLE);
    }

    private void showFieldKeyboard(String tag, String type, String value) {
        if (keyboardContainer == null) {
            return;
        }
        editingField = true;
        fieldPassword = "password".equalsIgnoreCase(type);
        fieldMultiline = "textarea".equalsIgnoreCase(tag)
                || "contenteditable".equalsIgnoreCase(tag);
        editBuffer.setLength(0);
        if (value != null) {
            editBuffer.append(value);
        }
        keyboardVisible = true;
        setShift(false);
        updateEditView();
        if (webView != null) {
            webView.setVisibility(View.VISIBLE);
            final WebView view = webView;
            view.postDelayed(() -> {
                if (view == webView && editingField) {
                    view.evaluateJavascript(
                            "window.__arviewRevealField && window.__arviewRevealField();", null);
                }
            }, 150L);
        }
        keyboardContainer.setVisibility(View.VISIBLE);
    }

    private void setShift(boolean active) {
        shiftActive = active;
        if (shiftButton != null) {
            shiftButton.setBackground(pressable(active ? TEXT : KEY_STRONG, 12f));
            shiftButton.setColorFilter(active ? BACKGROUND : TEXT);
        }
        for (Button button : letterButtons) {
            String label = button.getText().toString();
            button.setText(active ? label.toUpperCase(Locale.ROOT)
                    : label.toLowerCase(Locale.ROOT));
        }
    }

    private void dismissKeyboard() {
        if (editingField && webView != null) {
            webView.evaluateJavascript(
                    "window.__arviewBlurField && window.__arviewBlurField();", null);
        }
        hideKeyboardUi();
    }

    /** Hide any browser keyboard before a VR overlay (settings) takes over. */
    public void dismissKeyboardForOverlay() {
        mainHandler.post(this::dismissKeyboard);
    }

    private void hideKeyboardUi() {
        keyboardVisible = false;
        editingField = false;
        fieldPassword = false;
        fieldMultiline = false;
        if (keyboardContainer != null) {
            keyboardContainer.setVisibility(View.GONE);
        }
        if (webView != null) {
            webView.setVisibility(View.VISIBLE);
        }
        editBuffer.setLength(0);
        setShift(false);
    }

    private void updateEditView() {
        if (editView == null) {
            return;
        }
        boolean empty = editBuffer.length() == 0;
        String text;
        if (empty) {
            text = !editingField ? "Поиск или адрес" : fieldPassword ? "Пароль" : "Текст";
        } else if (editingField && fieldPassword) {
            text = TextUtils.join("", Collections.nCopies(editBuffer.length(), "•"));
        } else {
            text = editBuffer.toString();
        }
        editView.setText(text);
        editView.setTextColor(empty ? TEXT_2 : TEXT);
    }

    private void onKeyPressed(String key) {
        switch (key) {
            case SHIFT:
                setShift(!shiftActive);
                return;
            case LANGUAGE:
                russian = !russian;
                symbols = false;
                buildKeys();
                return;
            case SYMBOLS:
                symbols = !symbols;
                buildKeys();
                return;
            case ENTER:
                if (editingField) {
                    submitField();
                } else {
                    submitAddress();
                }
                return;
            case ERASE:
                if (editBuffer.length() == 0) {
                    return;
                }
                editBuffer.setLength(editBuffer.offsetByCodePoints(editBuffer.length(), -1));
                break;
            case SPACE:
                editBuffer.append(' ');
                break;
            default:
                editBuffer.append(shiftActive ? key.toUpperCase(Locale.ROOT) : key);
                break;
        }
        if (shiftActive) {
            setShift(false);
        }
        updateEditView();
        if (editingField) {
            applyFieldValue();
        }
    }

    private void submitField() {
        if (fieldMultiline) {
            editBuffer.append('\n');
            if (shiftActive) {
                setShift(false);
            }
            updateEditView();
            applyFieldValue();
            return;
        }
        if (webView != null) {
            webView.evaluateJavascript(
                    "window.__arviewEnterField && window.__arviewEnterField();", null);
        }
    }

    private void applyFieldValue() {
        if (!editingField || webView == null) {
            return;
        }
        try {
            webView.evaluateJavascript(
                    "window.__arviewSetField && window.__arviewSetField("
                            + JSONObject.quote(editBuffer.toString()) + ");", null);
        } catch (Throwable t) {
            Log.w(TAG, "Could not update page field", t);
        }
    }

    public final class InputBridge {
        @JavascriptInterface
        public void onFieldFocus(final String tag, final String type, final String value) {
            mainHandler.post(() -> {
                if (webView == null) {
                    return;
                }
                if (touchActive) {
                    pendingFieldKeyboard = true;
                    pendingFieldTag = tag == null ? "" : tag;
                    pendingFieldType = type == null ? "" : type;
                    pendingFieldValue = value == null ? "" : value;
                } else {
                    showFieldKeyboard(tag == null ? "" : tag,
                            type == null ? "" : type,
                            value == null ? "" : value);
                }
            });
        }
    }

    private void submitAddress() {
        String raw = editBuffer.toString().trim();
        if (raw.isEmpty()) {
            hideKeyboardUi();
            return;
        }
        String url;
        if (raw.startsWith("http://") || raw.startsWith("https://")) {
            url = raw;
        } else if (raw.contains(" ")
                || (!raw.contains(".") && !raw.startsWith("localhost"))) {
            try {
                url = SEARCH_URL + URLEncoder.encode(raw, "UTF-8");
            } catch (Exception e) {
                url = SEARCH_URL + raw.replace(' ', '+');
            }
        } else {
            url = "https://" + raw;
        }
        hideKeyboardUi();
        loadUrl(url);
    }

    private void loadHomePage() {
        currentUrl = HOME_URL;
        updateAddressBar();
        if (webView != null) {
            webView.loadDataWithBaseURL(HOME_URL, HOME_HTML, "text/html", "utf-8", null);
        }
    }

    /** Called from the VR dock. Safe to call from the GL thread. */
    public void showHelpPage() {
        mainHandler.post(this::loadHelpPage);
    }

    private void loadHelpPage() {
        if (webView == null) {
            return;
        }
        dismissKeyboard();
        currentUrl = HELP_URL;
        updateAddressBar();
        webView.loadDataWithBaseURL(HELP_URL, HELP_HTML, "text/html", "utf-8", null);
    }

    private boolean loadLocalUrl(String url) {
        if (url == null) {
            return false;
        }
        if (url.startsWith(HELP_URL)) {
            loadHelpPage();
            return true;
        }
        if (url.startsWith("https://arview.local/search")) {
            showAddressKeyboard();
            return true;
        }
        if (url.startsWith("https://arview.local/")) {
            loadHomePage();
            return true;
        }
        return false;
    }

    private void loadUrl(String url) {
        if (webView != null) {
            webView.loadUrl(url);
        }
    }

    private boolean isHomeUrl(String url) {
        return url != null && (url.startsWith("https://arview.local/")
                || url.startsWith("data:") || "about:blank".equals(url));
    }

    private boolean isHelpUrl(String url) {
        return url != null && url.startsWith(HELP_URL);
    }

    private void updateAddressBar() {
        if (addressView == null) {
            return;
        }
        boolean local = isHelpUrl(currentUrl) || isHomeUrl(currentUrl);
        String text = currentUrl;
        if (isHelpUrl(currentUrl)) {
            text = "Справка";
        } else if (local) {
            text = "Поиск или адрес";
        } else {
            // The site is what matters; the rest of a long address is noise.
            String host = Uri.parse(currentUrl).getHost();
            if (host != null) {
                text = host.startsWith("www.") ? host.substring(4) : host;
            }
        }
        addressView.setText(text);
        addressView.setTextColor(local ? TEXT_2 : TEXT);
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}

package com.arview.cardboard.browser;

import android.app.Presentation;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.hardware.display.DisplayManager;
import android.hardware.display.VirtualDisplay;
import android.media.ImageReader;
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
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.URLEncoder;
import java.util.ArrayList;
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
    private Button shiftButton;
    private final List<Button> letterButtons = new ArrayList<>();
    private final List<String> letterBases = new ArrayList<>();
    private String currentUrl = HOME_URL;
    private long touchDownTime;
    private boolean touchActive;
    private float density = 1f;

    private static final String HOME_HTML =
            "<!doctype html><html><head><meta name='viewport' content='width=device-width, initial-scale=1'>"
                    + "<style>"
                    + "html,body{margin:0;background:#0a1122;color:#e9f1ff;font-family:sans-serif;}"
                    + "main{padding:36px 42px;}"
                    + "h1{font-size:34px;margin:0 0 8px;}"
                    + "p{color:#b4c4e0;font-size:18px;line-height:1.45;margin:0 0 24px;}"
                    + "a{display:block;background:#131c31;border:2px solid #2b3b5c;border-radius:18px;"
                    + "padding:18px 22px;margin:12px 0;color:#e9f1ff;text-decoration:none;font-size:24px;}"
                    + "a small{display:block;color:#8fa4c6;font-size:15px;margin-top:4px;}"
                    + "</style></head><body><main>"
                    + "<h1>AR Browser</h1>"
                    + "<p>Нажмите на строку адреса вверху, чтобы ввести адрес сайта или поисковый запрос.</p>"
                    + "<a href='https://www.google.com'>Google<small>Поиск</small></a>"
                    + "<a href='https://ya.ru'>Яндекс<small>Поиск</small></a>"
                    + "<a href='https://ru.wikipedia.org'>Википедия<small>Энциклопедия</small></a>"
                    + "<a href='https://m.youtube.com'>YouTube<small>Видео</small></a>"
                    + "</main></body></html>";

    private static final String HELP_HTML =
            "<!doctype html><html><head><meta name='viewport' content='width=device-width, initial-scale=1'>"
                    + "<style>"
                    + "html,body{margin:0;background:#0a1122;color:#e9f1ff;font-family:sans-serif;}"
                    + "main{padding:34px 42px 46px;} h1{font-size:34px;margin:0 0 18px;}"
                    + "h2{font-size:23px;margin:26px 0 8px;color:#5ce1e6;}"
                    + "p{font-size:18px;line-height:1.45;margin:6px 0;color:#c9d6ee;}"
                    + "a{display:inline-block;margin-top:26px;background:#131c31;border:2px solid #2b3b5c;"
                    + "border-radius:16px;padding:14px 22px;color:#e9f1ff;text-decoration:none;font-size:21px;}"
                    + "</style></head><body><main>"
                    + "<h1>Помощь</h1>"
                    + "<h2>Курсор</h2>"
                    + "<p>Курсор — это луч от кисти. Он вынесен вперёд, поэтому палец не закрывает цель.</p>"
                    + "<h2>Нажатие</h2>"
                    + "<p>Щипок большим и указательным пальцем. Пока щипок удерживается, луч не двигается; "
                    + "если потянуть рукой дальше, начнётся перетаскивание или прокрутка.</p>"
                    + "<h2>Меню</h2>"
                    + "<p>Нижняя узкая панель закреплена в пространстве. Потяните за верхнюю часть с полосками, "
                    + "чтобы переместить её вместе с окном браузера.</p>"
                    + "<p>Спрятать или показать нижнюю панель: соедини большой и мизинец "
                    + "(ладонью к камере). Когда на ладони появится круг, жест сработает; "
                    + "при касании меню скроется или покажется.</p>"
                    + "<h2>Браузер</h2>"
                    + "<p>Щипок — нажать. Удерживайте щипок и ведите рукой, чтобы прокрутить страницу.</p>"
                    + "<p>Нажмите на строку адреса сверху, чтобы открыть клавиатуру. Ввод запускает адрес "
                    + "или поисковый запрос.</p>"
                    + "<h2>Кнопки</h2>"
                    + "<p>«Громкость +» или нажатие на экран — скрыть/показать браузер. "
                    + "«Громкость −» — сброс взгляда, долгое нажатие — выход.</p>"
                    + "<p>Кнопка «1 экран» переключает стерео для очков и плоский монорежим: "
                    + "одна картинка на весь экран без линзовой дисторсии, удобно для AR с телефона.</p>"
                    + "<p>Кнопка «Центр» переносит меню и экраны к лицу и выравнивает рабочую "
                    + "зону по текущему взгляду. Пол при этом остаётся горизонтальным.</p>"
                    + "<h2>Настройки и окружение</h2>"
                    + "<p>Шестерёнка в нижней панели открывает отдельную панель со всеми настройками. "
                    + "Трекинг рук и ARCore применятся после перезапуска AR, остальное — сразу.</p>"
                    + "<p>Кнопка AR/VR в нижней панели сразу переключает окружение между камерой и "
                    + "виртуальным пространством.</p>"
                    + "<p>Кнопка «Фон» открывает отдельную панель PBR-фонов VR: там можно выбрать "
                    + "природную карту окружения или космос и ползунком затемнить фон.</p>"
                    + "<h2>Пол и калибровка</h2>"
                    + "<p>Виртуальный пол и стол выравниваются по гравитации, даже если телефон был "
                    + "наклонён при запуске. ARCore сначала тратит около 2,5 секунд на калибровку "
                    + "пространства, затем показывает окна.</p>"
                    + "<h2>Экраны и линзы</h2>"
                    + "<p>В панели настроек и на главном экране можно менять расстояние экранов, "
                    + "их размер, сдвиг влево-вправо и вверх-вниз. Эти настройки применяются сразу "
                    + "и действуют на меню, браузер, приложения и стену для рисования.</p>"
                    + "<p>У окна браузера есть уголок внизу справа. Потяни его щипком, чтобы "
                    + "изменить размер окна; размер сохраняется после перезапуска.</p>"
                    + "<p>Виртуальные окна и панели закреплены в пространстве по вертикали: "
                    + "при наклоне или повороте головы они не кренятся вслед за ней. "
                    + "При перемещении экран поворачивается к лицу по горизонтали, оставаясь вертикальным. "
                    + "Кнопка «Центр» переносит их перед лицом; смотреть на них можно под "
                    + "углом, как на физический экран.</p>"
                    + "<p>В AR-режиме обычная камера показывается целиком, без обрезки под "
                    + "формат экрана. Поэтому сверху и снизу могут оставаться чёрные поля; "
                    + "виртуальные окна и руки рисуются в том же кадре, чтобы совпадать с "
                    + "камерой. В VR-окружении камера не используется, и экран снова занимает "
                    + "всю высоту.</p>"
                    + "<p>IPD, коррекция и масштаб линз подгоняют картинку под очки. Если стерео "
                    + "двоится по вертикали, используй «Выравнивание глаз по вертикали»; если "
                    + "глубина вывернута — «Поменять глаза».</p>"
                    + "<h2>IPD</h2>"
                    + "<p>IPD (Inter Pupillary Distance) — расстояние между зрачками. Он меняет "
                    + "стерео-глубину виртуальных объектов.</p>"
                    + "<p>Если даже с IPD не получается добиться комфортного стерео, попробуй "
                    + "«Выравнивание глаз по вертикали» и «Поменять глаза» в разделе «Экраны и глаза».</p>"
                    + "<p>«Сведение кадров» — отдельная физическая подстройка: оно двигает оба кадра "
                    + "к центру или от центра, включая камеру и интерфейс. Если одним глазом всё "
                    + "чётко, а двумя двоится, подбирай именно его.</p>"
                    + "<h2>Поля на сайтах</h2>"
                    + "<p>Нажмите на поле ввода в браузере — клавиатура откроется сама. "
                    + "Клавиша «↑» даёт заглавные буквы, «Ввод» отправляет форму. "
                    + "Закрыть клавиатуру — крестик над ней.</p>"
                    + "<p>Сложные редакторы и поля внутри iframe могут не поддерживаться.</p>"
                    + "<!--GAME-->"
                    + "<a href='https://arview.local/home'>На главную</a>"
                    + "</main></body></html>";

    private static final String HELP_GAME_INTRO =
            "<h2>Приложения</h2>"
                    + "<p>Кнопка «Приложения» в нижней панели открывает выбор: "
                    + "«Песочница», «Шутер», «Рисование» и «Гора». "
                    + "Это отдельные режимы одного AR View.</p>";

    private static final String HELP_GAME_SANDBOX =
            "<h2>Игра «Песочница»</h2>"
                    + "<p>«Приложения» → «Песочница» открывает стол с кубиками.</p>"
                    + "<p>Наведи руку на кубик и сделай щипок — кубик возьмётся в руку. "
                    + "Удерживая щипок, двигай рукой; разожми — кубик упадёт или полетит. "
                    + "Курсор для этого не используется.</p>"
                    + "<p>В игре курсор скрыт и появляется только над нижней панелью. "
                    + "Щипок по ней — выйти из игры или открыть другую панель.</p>";

    private static final String HELP_GAME_SHOOTER =
            "<h2>Игра «Шутер»</h2>"
                    + "<p>«Приложения» → «Шутер» открывает тир. Пистолет прикреплён к руке.</p>"
                    + "<p>Наведи руку на красную мишень и сделай щипок — выстрел. "
                    + "Время идёт, только пока двигаешь рукой или головой. Замри — мишени замирают. "
                    + "Это аналог SUPERHOT, а не сама игра. Счёт — в плашке слева сверху.</p>"
                    + "<p>В игре курсор скрыт и появляется только над нижней панелью. "
                    + "Щипок по ней — выйти из игры или открыть другую панель.</p>";

    private static final String HELP_DRAWING =
            "<h2>Рисование на стене</h2>"
                    + "<p>«Приложения» → «Рисование» открывает стену-холст перед тобой. "
                    + "Наведи щипок на стену и веди рукой — получится штрих.</p>"
                    + "<p>В верхней части стены переключаются пять цветов, «Ластик» и «Очистить». "
                    + "Коснись нужной кнопки щипком. Рисунок сохраняется в приложении "
                    + "и остаётся после перезапуска.</p>"
                    + "<p>Кнопка «Центр» переносит стену и меню к лицу.</p>";

    private static final String HELP_CLIMB =
            "<h2>Игра «Гора»</h2>"
                    + "<p>«Приложения» → «Гора» запускает полный VR: природное небо, "
                    + "скала и отдельные деревянные ручки на ней.</p>"
                    + "<p>Гора статичная. Две руки отслеживаются. Сожми руку в кулак "
                    + "на подсвеченной ручке. Двигай кулак вниз — поднимаешься, "
                    + "вверх — опускаешься. Высота плавно следует за движением руки.</p>"
                    + "<p>Можно висеть на одной руке. Если обе руки разжаты, ты "
                    + "падаешь вниз; во время падения можно схватиться за ручку.</p>"
                    + "<p>Высота и число держащихся рук показаны в плашке сверху. "
                    + "Наверху — вершина маршрута.</p>"
                    + "<p>Если рука вышла из кадра или трекинг руки пропал, рука "
                    + "остаётся на месте до восстановления трекинга; захват и прогресс "
                    + "не сбрасываются.</p>";

    private static final String[][] KEY_ROWS = {
            {"q", "w", "e", "r", "t", "y", "u", "i", "o", "p"},
            {"a", "s", "d", "f", "g", "h", "j", "k", "l"},
            {"↑", "z", "x", "c", "v", "b", "n", "m"},
            {"1", "2", "3", "4", "5", "6", "7", "8", "9", "0"},
            {"!", "#", "$", "%", "&", "*", "(", ")", "-", "_"},
            {"/", ".", ":", "@", "?", "=", "Пробел", "Стереть", "Ввод"}
    };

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
            imageReader = ImageReader.newInstance(WIDTH, HEIGHT, PixelFormat.RGBA_8888, 2);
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
        root.setBackgroundColor(0xFF0A1122);

        LinearLayout toolbar = new LinearLayout(ui);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setBackgroundColor(0xFF0F172A);
        toolbar.setPadding(dp(ui, 6), dp(ui, 6), dp(ui, 6), dp(ui, 6));
        root.addView(toolbar, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(ui, 58)));

        Button back = makeButton(ui, "Назад", 14f);
        Button forward = makeButton(ui, "Вперёд", 14f);
        Button reload = makeButton(ui, "Обновить", 14f);
        Button home = makeButton(ui, "Домой", 14f);
        back.setOnClickListener(v -> {
            if (keyboardVisible) {
                dismissKeyboard();
            } else if (webView != null && webView.canGoBack()) {
                webView.goBack();
            }
        });
        forward.setOnClickListener(v -> {
            if (keyboardVisible) {
                dismissKeyboard();
            }
            if (webView != null && webView.canGoForward()) {
                webView.goForward();
            }
        });
        reload.setOnClickListener(v -> {
            if (webView != null) {
                if (keyboardVisible) {
                    dismissKeyboard();
                }
                if (isHelpUrl(currentUrl)) {
                    loadHelpPage();
                } else if (isHomeUrl(currentUrl)) {
                    loadHomePage();
                } else {
                    webView.reload();
                }
            }
        });
        home.setOnClickListener(v -> {
            dismissKeyboard();
            loadHomePage();
        });
        toolbar.addView(back, toolbarButtonParams(ui));
        toolbar.addView(forward, toolbarButtonParams(ui));
        toolbar.addView(reload, toolbarButtonParams(ui));
        toolbar.addView(home, toolbarButtonParams(ui));

        addressView = new TextView(ui);
        addressView.setSingleLine(true);
        addressView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        addressView.setTextColor(0xFFE9F1FF);
        addressView.setTextSize(15f);
        addressView.setGravity(Gravity.CENTER_VERTICAL);
        addressView.setPadding(dp(ui, 12), 0, dp(ui, 12), 0);
        addressView.setBackground(rounded(0xFF131C31, 10f));
        addressView.setClickable(true);
        addressView.setFocusable(false);
        addressView.setOnClickListener(v -> onAddressBarClicked());
        LinearLayout.LayoutParams addressParams = new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        addressParams.setMarginStart(dp(ui, 8));
        toolbar.addView(addressView, addressParams);

        webView = new WebView(ui);
        webView.setBackgroundColor(Color.BLACK);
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
        keyboardContainer.setBackgroundColor(0xFF0F172A);
        keyboardContainer.setVisibility(View.GONE);
        keyboardContainer.setPadding(dp(ui, 4), dp(ui, 4), dp(ui, 4), dp(ui, 4));

        LinearLayout keyboardHeader = new LinearLayout(ui);
        keyboardHeader.setOrientation(LinearLayout.HORIZONTAL);
        keyboardHeader.setGravity(Gravity.CENTER_VERTICAL);
        editView = new TextView(ui);
        editView.setSingleLine(true);
        editView.setEllipsize(TextUtils.TruncateAt.START);
        editView.setTextSize(18f);
        editView.setTextColor(0xFFE9F1FF);
        editView.setGravity(Gravity.CENTER_VERTICAL);
        editView.setPadding(dp(ui, 12), 0, dp(ui, 12), 0);
        editView.setBackground(rounded(0xFF131C31, 8f));
        editView.setFocusable(false);
        keyboardHeader.addView(editView, new LinearLayout.LayoutParams(
                0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        Button closeKeyboard = makeButton(ui, "×", 26f);
        closeKeyboard.setOnClickListener(v -> dismissKeyboard());
        LinearLayout.LayoutParams closeParams = new LinearLayout.LayoutParams(dp(ui, 54),
                ViewGroup.LayoutParams.MATCH_PARENT);
        closeParams.setMarginStart(dp(ui, 6));
        keyboardHeader.addView(closeKeyboard, closeParams);
        keyboardContainer.addView(keyboardHeader, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 0.75f));

        for (String[] rowKeys : KEY_ROWS) {
            LinearLayout row = new LinearLayout(ui);
            row.setOrientation(LinearLayout.HORIZONTAL);
            for (String key : rowKeys) {
                Button button = makeButton(ui, key, 18f);
                button.setOnClickListener(v -> onKeyPressed(key));
                if ("↑".equals(key)) {
                    shiftButton = button;
                } else if (key.length() == 1 && Character.isLetter(key.charAt(0))) {
                    letterButtons.add(button);
                    letterBases.add(key);
                }
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
                params.setMargins(dp(ui, 2), dp(ui, 2), dp(ui, 2), dp(ui, 2));
                row.addView(button, params);
            }
            keyboardContainer.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        }
        root.addView(keyboardContainer, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1.15f));
        return root;
    }

    private Button makeButton(Context ui, String text, float sizeSp) {
        Button button = new Button(ui);
        button.setText(text);
        button.setTextSize(sizeSp);
        button.setTextColor(0xFFE9F1FF);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setMinHeight(0);
        button.setMinimumHeight(0);
        button.setPadding(dp(ui, 4), 0, dp(ui, 4), 0);
        button.setBackground(rounded(0xFF1C2740, 8f));
        button.setFocusable(false);
        return button;
    }

    private LinearLayout.LayoutParams toolbarButtonParams(Context ui) {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.MATCH_PARENT);
        params.setMarginEnd(dp(ui, 5));
        return params;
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
            shiftButton.setTextColor(active ? 0xFFFFC857 : 0xFFE9F1FF);
        }
        for (int i = 0; i < letterButtons.size() && i < letterBases.size(); i++) {
            String base = letterBases.get(i);
            letterButtons.get(i).setText(active ? base.toUpperCase(Locale.ROOT) : base);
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
        if (editingField && fieldPassword) {
            if (editBuffer.length() == 0) {
                editView.setText("Пароль");
                editView.setTextColor(0xFF8FA4C6);
            } else {
                StringBuilder bullets = new StringBuilder(editBuffer.length());
                for (int i = 0; i < editBuffer.length(); i++) {
                    bullets.append('•');
                }
                editView.setText(bullets);
                editView.setTextColor(0xFFE9F1FF);
            }
        } else if (editingField) {
            if (editBuffer.length() == 0) {
                editView.setText("Введите текст");
                editView.setTextColor(0xFF8FA4C6);
            } else {
                editView.setText(editBuffer.toString());
                editView.setTextColor(0xFFE9F1FF);
            }
        } else if (editBuffer.length() == 0) {
            editView.setText("Введите адрес или запрос");
            editView.setTextColor(0xFF8FA4C6);
        } else {
            editView.setText(editBuffer.toString());
            editView.setTextColor(0xFFE9F1FF);
        }
    }

    private void onKeyPressed(String key) {
        if ("↑".equals(key)) {
            setShift(!shiftActive);
            return;
        }
        if ("Ввод".equals(key)) {
            if (editingField) {
                submitField();
            } else {
                submitAddress();
            }
            return;
        }
        if ("Стереть".equals(key)) {
            if (editBuffer.length() > 0) {
                editBuffer.deleteCharAt(editBuffer.length() - 1);
                updateEditView();
                if (editingField) {
                    applyFieldValue();
                }
            }
            return;
        }
        String insert = key;
        if (shiftActive && key.length() == 1) {
            insert = key.toUpperCase(Locale.ROOT);
        }
        if ("Пробел".equals(key)) {
            editBuffer.append(' ');
        } else {
            editBuffer.append(insert);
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
        String gameSection = HELP_GAME_INTRO + HELP_GAME_SANDBOX + HELP_GAME_SHOOTER
                + HELP_DRAWING + HELP_CLIMB;
        String html = HELP_HTML.replace("<!--GAME-->", gameSection);
        webView.loadDataWithBaseURL(HELP_URL, html, "text/html", "utf-8", null);
    }

    private boolean loadLocalUrl(String url) {
        if (url == null) {
            return false;
        }
        if (url.startsWith(HELP_URL)) {
            loadHelpPage();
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
        if (isHelpUrl(currentUrl)) {
            addressView.setText("Справка");
        } else if (isHomeUrl(currentUrl)) {
            addressView.setText("Главная");
        } else {
            addressView.setText(currentUrl);
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(max, value));
    }
}

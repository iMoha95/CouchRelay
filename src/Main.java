package app.couchrelay.tv;

import android.app.*;
import android.content.*;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;

public final class Main extends Activity {
  final Handler h = new Handler(Looper.getMainLooper());
  LinearLayout root;
  TextView state, detail;
  Button scan, manual, player, origin, confirm, reset;
  boolean ar;

  String tr(String en, String arabic) {
    return ar ? arabic : en;
  }

  String code(String id) {
    return id.substring(0, 8).toUpperCase(java.util.Locale.ROOT);
  }

  int dp(int v) {
    return (int) (v * getResources().getDisplayMetrics().density + .5f);
  }

  EditText field(LinearLayout box, String hint) {
    EditText e = new EditText(this);
    e.setSaveEnabled(false);
    e.setSingleLine(true);
    e.setFilters(new android.text.InputFilter[] {new android.text.InputFilter.LengthFilter(8193)});
    e.setTextDirection(View.TEXT_DIRECTION_LTR);
    e.setInputType(
        android.text.InputType.TYPE_CLASS_TEXT
            | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
            | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
    e.setImeOptions(
        android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
            | android.view.inputmethod.EditorInfo.IME_FLAG_NO_EXTRACT_UI
            | android.view.inputmethod.EditorInfo.IME_ACTION_NEXT);
    e.setImportantForAutofill(View.IMPORTANT_FOR_AUTOFILL_NO_EXCLUDE_DESCENDANTS);
    e.setHint(hint);
    e.setHintTextColor(0xffb6caff);
    e.setTextColor(Color.WHITE);
    e.setTextSize(16);
    e.setTypeface(Typeface.DEFAULT);
    e.setMinimumHeight(dp(50));
    box.addView(e);
    return e;
  }

  void existing(String key) {
    Server s = RelayService.server;
    if (s == null || !s.base.isEmpty()) return;
    if (s.testing) {
      Toast.makeText(
              this, tr("Wait for the speed test", "انتظر انتهاء اختبار السرعة"), Toast.LENGTH_SHORT)
          .show();
      return;
    }
    ScrollView scroll = new ScrollView(this);
    LinearLayout box = new LinearLayout(this);
    box.setOrientation(LinearLayout.VERTICAL);
    box.setPadding(dp(24), dp(6), dp(24), dp(10));
    scroll.addView(box);
    TextView note = new TextView(this);
    note.setTextSize(16);
    note.setTextColor(0xffcde4ff);
    note.setText(
        (key.isEmpty() ? "" : tr("Match code  ", "طابق الرمز  ") + code(key) + "\n")
            + tr(
                "Stremio → Installed → Share addon → Copy. Paste private links here only.",
                "من الإضافات المثبّتة في Stremio اختر مشاركة ثم نسخ. الصق الروابط هنا فقط."));
    box.addView(note);
    EditText local = field(box, "1   CouchRelay 4x    ·    127.0.0.1:17641");
    if (!key.isEmpty()) {
      local.setText(Server.address(key));
      local.setVisibility(View.GONE);
    }
    EditText a = field(box, "AIOStreams   A");
    EditText b =
        field(box, tr("AIOStreams   B    ·    optional", "AIOStreams   B    ·    اختياري"));
    TextView msg = new TextView(this);
    msg.setTextSize(15);
    msg.setTextColor(0xffffdc97);
    msg.setText(tr("Only add B if you have two sources.", "أضف B فقط إذا كان عندك مصدر ثانٍ."));
    box.addView(msg);
    AlertDialog dlg =
        new AlertDialog.Builder(this)
            .setTitle(tr("Link this TV", "ربط هذه الشاشة"))
            .setView(scroll)
            .setNegativeButton(tr("Cancel", "إلغاء"), null)
            .setPositiveButton(tr("Verify & save", "تحقق واحفظ"), null)
            .create();
    dlg.getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    dlg.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
    dlg.setOnDismissListener(
        x -> {
          local.setText("");
          a.setText("");
          b.setText("");
        });
    dlg.show();
    Button ok = dlg.getButton(AlertDialog.BUTTON_POSITIVE);
    ok.setOnClickListener(
        v -> {
          String route = local.getText().toString().trim(),
              one = a.getText().toString().trim(),
              two = b.getText().toString().trim();
          try {
            Server.sharedId(route);
          } catch (Exception e) {
            msg.setText(
                tr(
                    "Check the CouchRelay add-on link.",
                    "تأكد من رابط CouchRelay الموجود في حسابك."));
            local.requestFocus();
            return;
          }
          try {
            Server.parseLink(one);
          } catch (Exception e) {
            msg.setText(tr("Check the AIOStreams link in A.", "تحقق من رابط AIOStreams الأول."));
            a.requestFocus();
            return;
          }
          if (!two.isEmpty())
            try {
              if (Server.parseLink(two).equals(Server.parseLink(one))) throw new Exception();
            } catch (Exception e) {
              msg.setText(
                  tr(
                      "B must be different or empty.",
                      "استخدم رابطًا ثانيًا مختلفًا أو اترك B فارغًا."));
              b.requestFocus();
              return;
            }
          ok.setEnabled(false);
          dlg.setCancelable(false);
          dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(false);
          for (EditText f : new EditText[] {local, a, b}) f.setEnabled(false);
          msg.setText(tr("Checking the sources…", "جارٍ التحقق من الإضافات على التلفزيون…"));
          new Thread(
                  () -> {
                    try {
                      s.importExisting(route, one, two, u -> Server.json(new java.net.URL(u)));
                      h.post(
                          () -> {
                            if (!isDestroyed() && !isFinishing()) {
                              dlg.dismiss();
                              Toast.makeText(this, tr("TV linked", "تم الربط"), Toast.LENGTH_LONG)
                                  .show();
                            }
                          });
                    } catch (Exception e) {
                      String fail =
                          s.result.endsWith(" 2")
                              ? tr(
                                  "Check B and your connection.",
                                  "تحقق من رابط الإضافة الثانية واتصال الشبكة.")
                              : tr(
                                  "Check A and your connection.",
                                  "تحقق من رابط الإضافة الأولى واتصال الشبكة.");
                      s.result = "Setup incomplete";
                      h.post(
                          () -> {
                            if (!isDestroyed() && dlg.isShowing()) {
                              ok.setEnabled(true);
                              dlg.setCancelable(true);
                              dlg.getButton(AlertDialog.BUTTON_NEGATIVE).setEnabled(true);
                              for (EditText f : new EditText[] {local, a, b}) f.setEnabled(true);
                              msg.setText(fail);
                            }
                          });
                    }
                  })
              .start();
        });
    (key.isEmpty() ? local : a).requestFocus();
  }

  TextView label(String s, int sp, int color) {
    TextView t = new TextView(this);
    t.setText(s);
    t.setTextSize(sp);
    t.setTextColor(color);
    t.setPadding(0, 6, 0, 6);
    root.addView(t);
    return t;
  }

  Button button(LinearLayout row, String name, Runnable r) {
    Button b = new Button(this);
    b.setAllCaps(false);
    b.setTextSize(15);
    b.setText(name);
    b.setOnClickListener(v -> r.run());
    b.setPadding(dp(14), dp(6), dp(14), dp(6));
    b.setMinHeight(dp(50));
    b.setOnFocusChangeListener((v, on) -> paint(b, on));
    paint(b, false);
    LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
    p.setMargins(0, dp(6), dp(8), dp(4));
    row.addView(b, p);
    return b;
  }

  void paint(Button b, boolean on) {
    android.graphics.drawable.GradientDrawable bg =
        new android.graphics.drawable.GradientDrawable();
    bg.setCornerRadius(dp(12));
    bg.setColor(on ? 0xff93f5d2 : 0xff222d49);
    b.setBackground(bg);
    b.setTextColor(on ? 0xff102537 : Color.WHITE);
  }

  void open(String name) {
    Intent i = getPackageManager().getLeanbackLaunchIntentForPackage(name);
    if (i == null) i = getPackageManager().getLaunchIntentForPackage(name);
    try {
      if (i == null) throw new ActivityNotFoundException();
      startActivity(i);
    } catch (Exception e) {
      Toast.makeText(
              this,
              tr("Open your player from Home", "افتح المشغّل من الشاشة الرئيسية"),
              Toast.LENGTH_LONG)
          .show();
    }
  }

  void refresh() {
    Server s = RelayService.server;
    if (s == null) {
      state.setText(RelayService.failure);
      return;
    }
    s.visible = true;
    boolean ready = !s.base.isEmpty(), search = s.searching();
    String found = s.found();
    boolean match = !found.isEmpty();
    boolean first = scan.getVisibility() != View.VISIBLE && !ready;
    boolean focusConfirm = match && confirm.getVisibility() != View.VISIBLE;
    boolean focusPlayer = ready && scan.getVisibility() == View.VISIBLE;
    scan.setVisibility(ready ? View.GONE : View.VISIBLE);
    manual.setVisibility(ready ? View.GONE : View.VISIBLE);
    reset.setVisibility(ready ? View.VISIBLE : View.GONE);
    confirm.setVisibility(match ? View.VISIBLE : View.GONE);
    scan.setText(search ? tr("Cancel search", "إلغاء البحث") : tr("Find add-on", "اكتشاف الإضافة"));
    if (ready) {
      state.setText(
          tr("Linked   ·   ", "تم الربط   ·   ")
              + code(s.id)
              + "     /     "
              + s.sources().length
              + tr(" linked", " مرتبطة"));
      detail.setText(
          tr(
                  "Choose a result starting with 4× in your player.",
                  "اختر مصدرًا يبدأ بعلامة 4× في المشغّل.")
              + "\n"
              + s.result
              + "    ·    "
              + s.transfer.active
              + " / 4    ·    "
              + s.transfer.delivered.get() / Transfer.M
              + " MiB");
    } else if (match) {
      state.setText(tr("Compare the code   ", "طابق الرمز   ") + code(found));
      detail.setText(
          tr(
              "Check the code on your computer or linked TV.\nOnly continue if it matches.",
              "قارن الرمز مع أداة الكمبيوتر أو الشاشة المرتبطة.\nتابع فقط إذا كان الرمز مطابقًا."));
    } else if (search) {
      state.setText(
          tr("Listening on this TV for 5 minutes", "بانتظار طلب من المشغّل لمدة ٥ دقائق"));
      detail.setText(
          tr(
              "Open a movie or episode in Stremio. Wait for the sources.\n"
                  + "Return to CouchRelay from Home to compare the code.",
              "افتح فيلمًا أو حلقة في ستريميو وانتظر ظهور المصادر.\n"
                  + "ارجع إلى CouchRelay من الشاشة الرئيسية لمطابقة الرمز."));
    } else {
      state.setText(tr("First time here?", "أول مرة تستخدم التطبيق؟"));
      detail.setText(
          tr(
              "Install CouchRelay 4x once per account using the desktop setup.\n"
                  + "Already installed? Choose Find add-on.",
              "ثبّت الإضافة مرة واحدة لكل حساب من أداة الكمبيوتر.\n"
                  + "إذا كانت مثبّتة، اختر اكتشاف الإضافة."));
    }
    if (focusConfirm) confirm.requestFocus();
    else if (first) scan.requestFocus();
    else if (focusPlayer) origin.requestFocus();
  }

  protected void onCreate(Bundle b) {
    super.onCreate(b);
    ar = "ar".equals(java.util.Locale.getDefault().getLanguage());
    getWindow().addFlags(WindowManager.LayoutParams.FLAG_SECURE);
    root = new LinearLayout(this);
    root.setOrientation(LinearLayout.VERTICAL);
    root.setGravity(Gravity.CENTER_VERTICAL);
    root.setLayoutDirection(ar ? View.LAYOUT_DIRECTION_RTL : View.LAYOUT_DIRECTION_LTR);
    root.setBackgroundColor(0xff10142b);
    int d = getResources().getDisplayMetrics().widthPixels / 16;
    root.setPadding(d, dp(16), d, dp(16));
    ScrollView page = new ScrollView(this);
    page.setFillViewport(true);
    page.addView(root);
    setContentView(page);
    label("COUCHRELAY    /    0.2.0     •     ANDROID TV", 14, 0xff91d6fe);
    label("TorBox   4×", 35, Color.WHITE).setTypeface(Typeface.DEFAULT_BOLD);
    state = label("", 20, 0xff96f3cb);
    detail = label("", 16, 0xffc8cef8);
    detail.setMinLines(2);
    LinearLayout row = new LinearLayout(this);
    root.addView(row);
    confirm =
        button(
            row,
            tr("Code matches", "الرمز مطابق"),
            () -> {
              Server s = RelayService.server;
              if (s == null) return;
              String key = s.found();
              if (!key.isEmpty()) existing(key);
            });
    scan =
        button(
            row,
            "",
            () -> {
              Server s = RelayService.server;
              if (s == null) return;
              if (s.searching()) s.cancelDiscovery();
              else s.discover();
              refresh();
              if (s.searching()) origin.requestFocus();
              else scan.requestFocus();
            });
    manual = button(row, tr("Paste links manually", "لصق الروابط يدويًا"), () -> existing(""));
    for (Button v : new Button[] {scan, manual, confirm}) v.setVisibility(View.GONE);
    LinearLayout apps = new LinearLayout(this);
    root.addView(apps);
    origin = button(apps, "Origin", () -> open("app.stremioorigin.tv"));
    player = button(apps, "Stremio", () -> open("com.stremio.one"));
    button(
        apps,
        tr("Speed test", "اختبار السرعة"),
        () ->
            new AlertDialog.Builder(this)
                .setMessage(
                    tr("Run an 80 MiB network test?", "تشغيل اختبار شبكة يستهلك نحو ٨٠ ميبيبايت؟"))
                .setPositiveButton(
                    tr("Run", "ابدأ"),
                    (a, i) -> {
                      if (RelayService.server != null) RelayService.server.bench();
                    })
                .setNegativeButton(tr("Cancel", "إلغاء"), null)
                .show());
    button(
        apps,
        tr("Stop", "إيقاف"),
        () -> {
          stopService(new Intent(this, RelayService.class));
          finish();
        });
    reset =
        button(
            apps,
            tr("Forget", "إلغاء الربط"),
            () ->
                new AlertDialog.Builder(this)
                    .setMessage(
                        tr(
                            "Remove saved links from this TV and stop?",
                            "مسح الروابط من هذه الشاشة وإيقاف الوسيط؟"))
                    .setPositiveButton(
                        tr("Forget", "مسح"),
                        (a, i) -> {
                          stopService(new Intent(this, RelayService.class));
                          getSharedPreferences("source", 0).edit().clear().commit();
                          finish();
                        })
                    .setNegativeButton(tr("Cancel", "إلغاء"), null)
                    .show());
    reset.setVisibility(View.GONE);
    label("github.com/iMoha95/CouchRelay", 13, 0xff91aace);
    startForegroundService(new Intent(this, RelayService.class));
  }

  final Runnable tick =
      new Runnable() {
        public void run() {
          refresh();
          Server s = RelayService.server;
          if (s != null && s.testing) state.setText(s.result);
          else if (s != null && s.base.isEmpty() && s.result.startsWith("Test"))
            state.setText(s.result);
          h.postDelayed(this, 700);
        }
      };

  protected void onResume() {
    super.onResume();
    h.post(tick);
  }

  protected void onPause() {
    h.removeCallbacks(tick);
    if (RelayService.server != null) RelayService.server.visible = false;
    super.onPause();
  }
}

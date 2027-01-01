package sa.urtv.home;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.os.Bundle;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import sa.urtv.home.phone.QrCode;
import sa.urtv.home.phone.QrView;

/**
 * Bugami/AB_myTV «اتصال من الجوال»: the QR code of the phone's call page with this TV's secret name (CallTopic), to scan once with each
 * phone (Android or iPhone, in the browser, nothing to install); «رمز جديد» makes another name (the phones scan again), and
 * «استقبال الاتصال» turns it off or on. Opened from «تحكم من الجوال»; only with a family PIN, and only after it is typed here (as
 * RemotePairActivity): whoever has the code can show his picture and voice on the TV without asking.
 */
public class CallPairActivity extends Activity {
    @Override protected void attachBaseContext(android.content.Context b) { super.attachBaseContext(S.wrap(b)); }

    private int GOLD, TEXT, DIM, RED;
    private GlassStyle.Look look;
    private LinearLayout col;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        ScrollView scroll = new ScrollView(this);
        look = GlassSource.page(this, scroll);
        GOLD = look.accent; TEXT = look.text; DIM = look.sub; RED = look.warn;
        scroll.setVerticalScrollBarEnabled(false);
        FrameLayout frame = new FrameLayout(this);
        scroll.addView(frame);
        col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, dp(40), 0, dp(40));
        frame.addView(col, new FrameLayout.LayoutParams(dp(760), -2, Gravity.CENTER_HORIZONTAL));
        scroll.setLayoutDirection(Dir.layout());
        setContentView(scroll);
        if (!Parental.pin(this).isSet()) { noPin(); return; }
        Parental.confirm(this, Parental.adhanFirst(this), S.t("اتصال من الجوال"), new Runnable() {
            @Override public void run() { render(); }
        }, new Runnable() { @Override public void run() { finish(); } });
    }

    /** no family PIN: the code is not shown (anyone at home could scan it and appear on the TV) */
    private void noPin() {
        col.removeAllViews();
        col.addView(text(S.t("اتصال من الجوال"), 26, "Medium", TEXT, Dir.start()), lp(dp(8)));
        col.addView(text(S.t("يحتاج رقمًا سريًا للرقابة الأبوية أولًا: لا يرى رمز الاتصال إلا من يعرفه."), 16, "Regular", GOLD, Dir.start()), lp(dp(18)));
        View go = button(S.t("الرقابة الأبوية"), TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) { startActivity(new Intent(CallPairActivity.this, ParentalActivity.class)); finish(); }
        });
        col.addView(go, buttonLp());
        go.requestFocus();
    }

    private void render() {
        col.removeAllViews();
        col.addView(text(S.t("اتصال من الجوال"), 26, "Medium", TEXT, Dir.start()), lp(dp(8)));
        col.addView(text(S.t("تتصل من جوالك بالصوت والصورة، فيظهر الاتصال على التلفزيون وحده بدون رد، من أي مكان. امسح الرمز مرة واحدة بكل جوال، ثم أضف الصفحة إلى الشاشة الرئيسية."),
                15, "Regular", DIM, Dir.start()), lp(dp(18)));
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout side = new LinearLayout(this);
        side.setOrientation(LinearLayout.VERTICAL);
        final boolean on = CallTopic.on(this);
        side.addView(text(on ? S.t("الاستقبال يعمل") : S.t("الاستقبال متوقف"), 17, "Medium", on ? GOLD : RED, Dir.start()), lp(dp(14)));
        View toggle = button(on ? S.t("إيقاف الاستقبال") : S.t("تشغيل الاستقبال"), on ? RED : GOLD, new View.OnClickListener() {
            @Override public void onClick(View v) { CallTopic.setOn(CallPairActivity.this, !on); Relay.restart(CallPairActivity.this); render(); }
        });
        side.addView(toggle, buttonLp());
        side.addView(button(S.t("رمز جديد"), TEXT, new View.OnClickListener() {
            @Override public void onClick(View v) {
                CallTopic.renew(CallPairActivity.this);
                Relay.restart(CallPairActivity.this);
                Toast.makeText(CallPairActivity.this, S.t("رمز جديد: امسحه من جديد بكل جوال"), Toast.LENGTH_LONG).show();
                render();
            }
        }), buttonLp());
        side.addView(text(S.t("الرمز الجديد يمنع أي جوال مسح الرمز القديم."), 13, "Regular", DIM, Dir.start()), lp(0));
        body.addView(side, new LinearLayout.LayoutParams(0, -2, 1f));
        QrView qr = new QrView(this);
        qr.setCode(QrCode.encode(CallTopic.link(this)));
        LinearLayout.LayoutParams qp = new LinearLayout.LayoutParams(dp(260), dp(260));
        qp.setMarginStart(dp(36));
        body.addView(qr, qp);
        col.addView(body, lp(0));
        toggle.requestFocus();
    }

    private LinearLayout.LayoutParams lp(int bottom) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = bottom;
        return p;
    }

    private LinearLayout.LayoutParams buttonLp() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, dp(52));
        p.bottomMargin = dp(10);
        return p;
    }

    private View button(String label, int color, View.OnClickListener click) {
        TextView p = text(label, 17, "Medium", color, Gravity.CENTER);
        p.setFocusable(true);
        p.setClickable(true);
        p.setId(View.generateViewId());
        GlassPaint.card(p, look, 14);
        p.setOnClickListener(click);
        return p;
    }

    private TextView text(String s, float sp, String weight, int color, int gravity) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sp);
        t.setTextColor(color);
        t.setGravity(gravity);
        try { t.setTypeface(Typeface.createFromAsset(getAssets(), "fonts/Thmanyah-" + weight + ".otf")); }
        catch (RuntimeException ignored) { }
        return t;
    }

    private int dp(float v) { return Math.round(v * getResources().getDisplayMetrics().density); }
}

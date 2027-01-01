package sa.urtv.home;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;

import org.json.JSONObject;

/**
 * Bugami/AB_myTV «اتصال من الجوال»: a phone's call on the whole screen, over whatever played, with no one to answer it (assets/call/tv.html
 * rings, answers and shows the phone's picture and voice; the TV sends no picture and no sound of its own). Back ends the call and the app
 * under it comes back; so does the phone's «إنهاء». A new call while one is up takes its place.
 */
public class CallActivity extends Activity {
    static final String EXTRA_OFFER = "offer";
    private static volatile CallActivity showing;
    private WebView web;
    private String offer = "{}";
    private String id = "";

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON | WindowManager.LayoutParams.FLAG_FULLSCREEN);
        if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true); }
        take(getIntent());
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        web.addJavascriptInterface(new Bridge(), "CallHost");
        setContentView(web);
        web.loadUrl("file:///android_asset/call/tv.html");
        showing = this;
    }

    @Override protected void onNewIntent(Intent i) {
        super.onNewIntent(i);
        if (!take(i)) return;
        if (web != null) web.loadUrl("file:///android_asset/call/tv.html");   // the new call takes the screen
    }

    private boolean take(Intent i) {
        String o = i == null ? null : i.getStringExtra(EXTRA_OFFER);
        if (o == null) return false;
        try { id = new JSONObject(o).optString("id"); } catch (Exception e) { return false; }
        offer = o;
        return true;
    }

    /** the phone ended the call */
    static void bye(final String id) {
        final CallActivity a = showing;
        if (a == null || !id.equals(a.id)) return;
        a.runOnUiThread(new Runnable() { @Override public void run() { a.finish(); } });
    }

    @Override public boolean onKeyDown(int code, KeyEvent e) {
        if (code == KeyEvent.KEYCODE_BACK) {
            if (!id.isEmpty()) CallListen.send(this, "{\"t\":\"bye\",\"id\":" + JSONObject.quote(id) + ",\"from\":\"tv\"}");   // the phone hears it
            finish();
            return true;
        }
        return super.onKeyDown(code, e);
    }

    @Override protected void onDestroy() {
        if (showing == this) showing = null;
        if (web != null) { web.destroy(); web = null; }
        super.onDestroy();
    }

    private final class Bridge {
        @JavascriptInterface public String offer() { return offer; }
        @JavascriptInterface public void send(String message) { if (message != null && message.length() < 8000) CallListen.send(CallActivity.this, message); }
        @JavascriptInterface public void end() {
            runOnUiThread(new Runnable() { @Override public void run() { finish(); } });
        }
    }
}

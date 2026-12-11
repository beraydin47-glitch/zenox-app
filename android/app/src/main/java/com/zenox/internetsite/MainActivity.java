package com.zenox.internetsite;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.webkit.JsResult;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import java.io.File;

public class MainActivity extends Activity {
    private WebView wv;
    private ValueCallback<Uri[]> cb;
    private ZenoxServer server;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        try {
            server = new ZenoxServer(new File(getFilesDir(), "apps"), n -> getAssets().open(n));
            server.start();
        } catch (Exception e) {
            finish();
            return;
        }
        wv = new WebView(this);
        setContentView(wv);
        WebSettings s = wv.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setAllowFileAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        wv.setWebViewClient(new WebViewClient());
        wv.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView w, ValueCallback<Uri[]> c, FileChooserParams p) {
                if (cb != null) cb.onReceiveValue(null);
                cb = c;
                try {
                    Intent i = p.createIntent();
                    i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    startActivityForResult(i, 1);
                } catch (Exception e) {
                    cb = null;
                    return false;
                }
                return true;
            }
            @Override
            public boolean onJsConfirm(WebView w, String url, String msg, JsResult r) {
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                    .setPositiveButton("Tamam", (d, i) -> r.confirm())
                    .setNegativeButton("İptal", (d, i) -> r.cancel())
                    .setOnCancelListener(d -> r.cancel()).show();
                return true;
            }
            @Override
            public boolean onJsAlert(WebView w, String url, String msg, JsResult r) {
                new AlertDialog.Builder(MainActivity.this).setMessage(msg)
                    .setPositiveButton("Tamam", (d, i) -> r.confirm())
                    .setOnCancelListener(d -> r.confirm()).show();
                return true;
            }
        });
        wv.loadUrl("http://127.0.0.1:" + server.port + "/");
    }

    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        if (req == 1 && cb != null) {
            cb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            cb = null;
        }
    }

    @Override
    public void onBackPressed() {
        moveTaskToBack(true);
    }
}

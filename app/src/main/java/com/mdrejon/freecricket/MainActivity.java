package com.mdrejon.freecricket;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.speech.tts.TextToSpeech;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;

import java.util.Locale;

public class MainActivity extends AppCompatActivity {

    private WebView webView;
    private TextToSpeech tts;
    private boolean ttsReady = false;
    private ValueCallback<Uri[]> filePathCallback;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (filePathCallback == null) return;
                Uri[] results = null;
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    Uri dataUri = result.getData().getData();
                    if (dataUri != null) {
                        results = new Uri[]{dataUri};
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Initialize native Android Text-to-Speech (works smoothly for Bangla & English)
        tts = new TextToSpeech(this, status -> {
            if (status == TextToSpeech.SUCCESS) {
                ttsReady = true;
            }
        });

        webView = new WebView(this);
        setContentView(webView);

        WebSettings s = webView.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setAllowContentAccess(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setBuiltInZoomControls(false);
        s.setDisplayZoomControls(false);

        webView.addJavascriptInterface(new AndroidBridge(), "AndroidNative");

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                String url = uri.toString();
                // Keep local app file and YouTube embeds inside WebView
                if (url.startsWith("file://") || url.contains("youtube.com/embed")) {
                    return false;
                }
                // Open external links (YouTube watch, share links, etc.) in external app/browser
                try {
                    Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                    startActivity(intent);
                    return true;
                } catch (Exception e) {
                    Toast.makeText(MainActivity.this, "Cannot open link", Toast.LENGTH_SHORT).show();
                    return true;
                }
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                // Seamlessly bridge speechSynthesis calls to native Android TextToSpeech
                String ttsShim = "(function(){"
                        + "if(window.AndroidNative && typeof window.speakText==='function'){"
                        + "  var origSpeak = window.speakText;"
                        + "  window.speakText = function(text, label){"
                        + "    try {"
                        + "      var lang = (typeof state!=='undefined' && state.lang==='bn') ? 'bn-BD' : 'en-US';"
                        + "      window.AndroidNative.speak(String(text||''), lang);"
                        + "      var bar = document.getElementById('voiceBar');"
                        + "      var bt = document.getElementById('voiceBarText');"
                        + "      if(bt) bt.textContent = label || (lang==='bn-BD' ? 'পড়ে শোনানো হচ্ছে...' : 'Reading aloud...');"
                        + "      if(bar) bar.classList.remove('hidden');"
                        + "    } catch(e){ origSpeak(text, label); }"
                        + "  };"
                        + "  window.stopVoice = function(){"
                        + "    try { window.AndroidNative.stopSpeak(); } catch(e){}"
                        + "    var bar = document.getElementById('voiceBar');"
                        + "    if(bar) bar.classList.add('hidden');"
                        + "  };"
                        + "}"
                        + "})();";
                view.evaluateJavascript(ttsShim, null);
            }
        });

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback, FileChooserParams params) {
                if (filePathCallback != null) {
                    filePathCallback.onReceiveValue(null);
                }
                filePathCallback = callback;
                try {
                    Intent intent = params.createIntent();
                    fileChooserLauncher.launch(intent);
                    return true;
                } catch (Exception e) {
                    filePathCallback = null;
                    return false;
                }
            }
        });

        webView.loadUrl("file:///android_asset/free_cricket.html");
    }

    public class AndroidBridge {
        @JavascriptInterface
        public void speak(String text, String langTag) {
            runOnUiThread(() -> {
                if (!ttsReady || tts == null || text == null || text.isEmpty()) return;
                Locale loc = langTag != null && langTag.startsWith("bn")
                        ? new Locale("bn", "BD")
                        : Locale.US;
                int res = tts.setLanguage(loc);
                if (res == TextToSpeech.LANG_MISSING_DATA || res == TextToSpeech.LANG_NOT_SUPPORTED) {
                    if (loc.getLanguage().equals("bn")) {
                        tts.setLanguage(new Locale("bn", "IN"));
                    } else {
                        tts.setLanguage(Locale.US);
                    }
                }
                tts.setSpeechRate(0.95f);
                tts.speak(text, TextToSpeech.QUEUE_FLUSH, null, "free_cricket_tts");
            });
        }

        @JavascriptInterface
        public void stopSpeak() {
            runOnUiThread(() -> {
                if (tts != null) tts.stop();
            });
        }

        @JavascriptInterface
        public void shareText(String text) {
            runOnUiThread(() -> {
                Intent sendIntent = new Intent(Intent.ACTION_SEND);
                sendIntent.putExtra(Intent.EXTRA_TEXT, text);
                sendIntent.setType("text/plain");
                startActivity(Intent.createChooser(sendIntent, "Share Free Cricket"));
            });
        }
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        if (tts != null) {
            tts.stop();
            tts.shutdown();
        }
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}

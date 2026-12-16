package com.stream.hub;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.graphics.Color;
import android.view.Gravity;
import android.view.ViewGroup;

public class CineCalidadWebActivity extends Activity {

    private WebView webView;
    private ProgressBar progress;
    private TextView message;

    // CINE_AUTO_START
    private final android.os.Handler autoHandler =
        new android.os.Handler(android.os.Looper.getMainLooper());
    private int autoAttempts = 0;

    private static final String AUTO_SCRIPT =
        "(function() {" +
        "var nodes=document.querySelectorAll('button,a,[role=button],[aria-label],[title]');" +
        "for(var i=0;i<nodes.length;i++) {" +
        "var e=nodes[i];" +
        "var t=((e.innerText||'')+' '+(e.getAttribute('aria-label')||'')+' '+(e.title||'')).toLowerCase().trim();" +
        "if(e.getClientRects().length && /^(skip ad|skip|saltar publicidad|saltar anuncio|saltar|omitir publicidad|omitir anuncio|omitir|close ad|close|cerrar anuncio|cerrar publicidad|cerrar)\\b/.test(t)) {" +
        "e.click(); break;" +
        "}" +
        "}" +
        "var videos=document.querySelectorAll('video');" +
        "for(var j=0;j<videos.length;j++) {" +
        "var v=videos[j];" +
        "if(v.paused && v.readyState>=2) {var r=v.play(); if(r&&r.catch)r.catch(function(){});}" +
        "}" +
        "return videos.length;" +
        "})()";

    private final Runnable autoStart = new Runnable() {
        @Override public void run() {
            if (webView == null || isFinishing() || isDestroyed()) return;
            webView.evaluateJavascript(AUTO_SCRIPT, null);
            if (++autoAttempts < 45) {
                autoHandler.postDelayed(this, 1000);
            }
        }
    };

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().setFlags(
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON,
            WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        );

        String url = getIntent().getStringExtra("url");
        if (url == null || !url.startsWith("https://")) {
            finish();
            return;
        }

        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(Color.BLACK);

        webView = new WebView(this);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setMediaPlaybackRequiresUserGesture(false);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setUserAgentString(
            "Mozilla/5.0 (Windows NT 10.0; Win64; x64) " +
            "AppleWebKit/537.36 (KHTML, like Gecko) " +
            "Chrome/151.0.0.0 Safari/537.36"
        );

        progress = new ProgressBar(this, null,
            android.R.attr.progressBarStyleHorizontal);
        progress.setMax(100);

        message = new TextView(this);
        message.setTextColor(Color.WHITE);
        message.setTextSize(14);
        message.setGravity(Gravity.CENTER);
        message.setText("Cargando reproductor de Cine Calidad...");

        root.addView(webView, new FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.MATCH_PARENT
        ));

        FrameLayout.LayoutParams progressParams =
            new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                5,
                Gravity.TOP
            );
        root.addView(progress, progressParams);

        FrameLayout.LayoutParams messageParams =
            new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM
            );
        messageParams.setMargins(12, 8, 12, 24);
        root.addView(message, messageParams);

        setContentView(root);

        // CINE_POPUP_DIAGNOSTIC
        webView.getSettings().setSupportMultipleWindows(true);
        webView.getSettings().setJavaScriptCanOpenWindowsAutomatically(true);

        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public boolean onCreateWindow(
                WebView view, boolean isDialog, boolean isUserGesture,
                android.os.Message resultMsg
            ) {
                android.util.Log.e(
                    "CineCalidadPopup",
                    "Ventana nueva solicitada. Gesto usuario: " + isUserGesture
                );
                return false;
            }
            @Override
            public void onProgressChanged(WebView view, int value) {
                progress.setProgress(value);
                progress.setVisibility(value >= 100 ? View.GONE : View.VISIBLE);
            }

            @Override
            public void onReceivedTitle(WebView view, String title) {
                if (title != null && !title.isEmpty()) {
                    message.setText(title);
                }
            }
        });

        webView.setWebViewClient(new WebViewClient() {
            // CINE_REQUEST_TRACE + AD_FILTER
            @Override
            public android.webkit.WebResourceResponse shouldInterceptRequest(
                WebView view, WebResourceRequest request
            ) {
                android.net.Uri uri = request.getUrl();
                String host = uri.getHost();

                if (host != null) {
                    String h = host.toLowerCase(java.util.Locale.US);
                    if (h.equals("agl003.com") || h.endsWith(".agl003.com") ||
                        h.equals("xbeat.space") || h.endsWith(".xbeat.space") ||
                        h.endsWith(".ffb7df5a878b59e42e257c042f54bed2.com")) {
                        android.util.Log.e(
                            "CineRequestTrace",
                            "BLOCKED_AD " + h + " " + uri.getPath()
                        );
                        return new android.webkit.WebResourceResponse(
                            "text/plain",
                            "UTF-8",
                            new java.io.ByteArrayInputStream(new byte[0])
                        );
                    }
                }

                android.util.Log.e(
                    "CineRequestTrace",
                    request.getMethod() + " " + host + " " + uri.getPath()
                );

                return super.shouldInterceptRequest(view, request);
            }

            // CINE_NAV_DIAGNOSTIC
            @Override
            public boolean shouldOverrideUrlLoading(
                WebView view, WebResourceRequest request
            ) {
                android.util.Log.e(
                    "CineCalidadNav",
                    "NAVEGACIÓN: " + request.getUrl()
                );
                return false;
            }

            @Override
            public void onLoadResource(WebView view, String url) {
                if (url != null && (
                    url.contains("cinecalidad") ||
                    url.contains("videoapp") ||
                    url.contains("vimeos")
                )) {
                    android.util.Log.e(
                        "CineCalidadNav",
                        "RECURSO: " + url
                    );
                }
            }

            @Override
            public void onPageFinished(WebView view, String loadedUrl) {
                message.setText("Reproductor cargado");
                android.util.Log.e(
                    "CineCalidadWeb",
                    "Página cargada: " + loadedUrl
                );
                autoHandler.removeCallbacks(autoStart);
                autoAttempts = 0;
                autoHandler.postDelayed(autoStart, 1200);
            }

            @Override
            public void onReceivedError(
                WebView view,
                WebResourceRequest request,
                android.webkit.WebResourceError error
            ) {
                if (request.isForMainFrame()) {
                    message.setText("Error al cargar: " +
                        error.getDescription());
                    android.util.Log.e(
                        "CineCalidadWeb",
                        "Error: " + error.getDescription()
                    );
                }
            }
        });

        webView.loadUrl(url);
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
        autoHandler.removeCallbacks(autoStart);
        if (webView != null) {
            webView.stopLoading();
            webView.loadUrl("about:blank");
            webView.destroy();
            webView = null;
        }
        super.onDestroy();
    }
}

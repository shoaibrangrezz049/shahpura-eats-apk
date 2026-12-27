package com.edudesk.parents;

import android.Manifest;
import android.annotation.SuppressLint;
import android.app.Activity;
import android.app.Dialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.ConnectivityManager;
import android.net.Network;
import android.net.NetworkCapabilities;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Message;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.CookieManager;
import android.webkit.JavascriptInterface;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import androidx.activity.OnBackPressedCallback;
import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.appcompat.app.AppCompatActivity;
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout;

public class MainActivity extends AppCompatActivity {

    private static final String PARENTS_HOME_URL = "https://shahpura-eats.vercel.app/?source=apk";
    private static final String ALLOWED_HOST = "shahpura-eats.vercel.app";
    private static final String OFFER_CHANNEL_ID = "offers_channel";

    private WebView webView;
    private SwipeRefreshLayout swipeRefresh;
    private LinearLayout loadingOverlay;
    private LinearLayout offlineOverlay;
    private TextView offlineMsg;
    private ValueCallback<Uri[]> filePathCallback;
    private long lastBackPressMs = 0L;

    private final ActivityResultLauncher<Intent> fileChooserLauncher =
            registerForActivityResult(new ActivityResultContracts.StartActivityForResult(), result -> {
                if (filePathCallback == null) return;
                Uri[] results = null;
                if (result.getResultCode() == Activity.RESULT_OK && result.getData() != null) {
                    Intent data = result.getData();
                    if (data.getClipData() != null && data.getClipData().getItemCount() > 0) {
                        int count = data.getClipData().getItemCount();
                        results = new Uri[count];
                        for (int i = 0; i < count; i++) {
                            results[i] = data.getClipData().getItemAt(i).getUri();
                        }
                    } else if (data.getData() != null) {
                        results = new Uri[]{data.getData()};
                    }
                }
                filePathCallback.onReceiveValue(results);
                filePathCallback = null;
            });

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);
        createOfferNotificationChannel();
        java.util.List<String> perms = new java.util.ArrayList<>();
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.POST_NOTIFICATIONS);
        }
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            perms.add(Manifest.permission.ACCESS_FINE_LOCATION);
        }
        if (!perms.isEmpty()) {
            requestPermissions(perms.toArray(new String[0]), 102);
        }

        swipeRefresh = findViewById(R.id.swipe_refresh);
        webView = findViewById(R.id.webview);
        loadingOverlay = findViewById(R.id.loading_overlay);
        offlineOverlay = findViewById(R.id.offline_overlay);
        offlineMsg = findViewById(R.id.offline_msg);
        Button btnRetry = findViewById(R.id.btn_retry);

        configureWebView(webView, false);

        swipeRefresh.setColorSchemeResources(R.color.brand_primary, R.color.brand_green);
        swipeRefresh.setOnChildScrollUpCallback((parent, child) -> webView != null && webView.getScrollY() > 0);
        swipeRefresh.setOnRefreshListener(() -> {
            updateCacheMode(webView);
            webView.reload();
        });

        btnRetry.setOnClickListener(v -> {
            offlineOverlay.setVisibility(View.GONE);
            loadingOverlay.setVisibility(View.VISIBLE);
            updateCacheMode(webView);
            webView.loadUrl(resolveInitialUrl(getIntent()));
        });

        getOnBackPressedDispatcher().addCallback(this, new OnBackPressedCallback(true) {
            @Override
            public void handleOnBackPressed() {
                if (webView == null) {
                    handleBrowserBack();
                    return;
                }
                webView.evaluateJavascript(
                    "typeof window.handleCustomerBack === 'function' && window.handleCustomerBack()",
                    handled -> {
                        if (!"true".equals(handled) && !isFinishing() && !isDestroyed()) {
                            handleBrowserBack();
                        }
                    });
            }

            private void handleBrowserBack() {
                if (webView != null && webView.canGoBack()) {
                    webView.goBack();
                } else {
                    long now = System.currentTimeMillis();
                    if (now - lastBackPressMs < 1800) {
                        finish();
                    } else {
                        lastBackPressMs = now;
                        Toast.makeText(MainActivity.this, "Band karne ke liye dubara Back dabayein", Toast.LENGTH_SHORT).show();
                    }
                }
            }
        });

        webView.loadUrl(resolveInitialUrl(getIntent()));
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String target = resolveInitialUrl(intent);
        if (webView != null && target != null) {
            webView.loadUrl(target);
        }
    }

    private String resolveInitialUrl(Intent intent) {
        if (intent != null && intent.getData() != null) {
            Uri data = intent.getData();
            if (ALLOWED_HOST.equalsIgnoreCase(data.getHost())) {
                return data.toString();
            }
        }
        return PARENTS_HOME_URL;
    }

    private boolean isNetworkAvailable() {
        ConnectivityManager cm = (ConnectivityManager) getSystemService(Context.CONNECTIVITY_SERVICE);
        if (cm == null) return false;
        Network network = cm.getActiveNetwork();
        if (network == null) return false;
        NetworkCapabilities caps = cm.getNetworkCapabilities(network);
        return caps != null && (caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR)
                || caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET));
    }

    private void updateCacheMode(WebView target) {
        if (target == null) return;
        target.getSettings().setCacheMode(
                isNetworkAvailable() ? WebSettings.LOAD_DEFAULT : WebSettings.LOAD_CACHE_ELSE_NETWORK
        );
    }

    @SuppressLint({"SetJavaScriptEnabled", "AddJavascriptInterface"})
    private void configureWebView(WebView target, boolean isPopup) {
        WebSettings settings = target.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setDatabaseEnabled(true);
        settings.setGeolocationEnabled(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setBuiltInZoomControls(isPopup);
        settings.setDisplayZoomControls(false);
        settings.setSupportMultipleWindows(!isPopup);
        settings.setJavaScriptCanOpenWindowsAutomatically(true);
        settings.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        updateCacheMode(target);

        CookieManager.getInstance().setAcceptCookie(true);
        CookieManager.getInstance().setAcceptThirdPartyCookies(target, true);

        target.addJavascriptInterface(new PrintJsBridge(target), "AndroidPrintBridge");
        target.addJavascriptInterface(new CustomerNotifyBridge(), "AndroidCustomer");

        target.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (handleExternalUri(uri)) {
                    return true;
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                loadingOverlay.setVisibility(View.GONE);
                offlineOverlay.setVisibility(View.GONE);
                swipeRefresh.setRefreshing(false);
                // Redirect window.print() to Android's native PrintManager (PDF save/print)
                view.evaluateJavascript(
                        "(function(){window.print=function(){if(window.AndroidPrintBridge){window.AndroidPrintBridge.printNow();}};})();",
                        null
                );
            }

            @Override
            public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError error) {
                super.onReceivedError(view, request, error);
                if (request != null && request.isForMainFrame() && !isPopup) {
                    swipeRefresh.setRefreshing(false);
                    loadingOverlay.setVisibility(View.GONE);
                    if (!isNetworkAvailable()) {
                        offlineMsg.setText("Internet band hai. Mobile Data / Wi-Fi ON karke Retry dabayein.");
                    } else {
                        offlineMsg.setText("Page load nahi ho paaya. Network check karke dubara Retry karein.");
                    }
                    offlineOverlay.setVisibility(View.VISIBLE);
                }
            }
        });

        if (!isPopup) {
            target.setWebChromeClient(new WebChromeClient() {
                @Override
                public void onGeolocationPermissionsShowPrompt(String origin, android.webkit.GeolocationPermissions.Callback callback) {
                    callback.invoke(origin, true, false);
                }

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
                    } catch (ActivityNotFoundException e) {
                        filePathCallback = null;
                        Toast.makeText(MainActivity.this, "File picker open nahi ho paaya.", Toast.LENGTH_SHORT).show();
                        return false;
                    }
                }

                @Override
                public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
                    openPopupWindow(resultMsg);
                    return true;
                }
            });
        }
    }

    private void openPopupWindow(Message resultMsg) {
        Dialog popupDialog = new Dialog(this, android.R.style.Theme_DeviceDefault_Light_NoActionBar);
        popupDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);

        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setPadding(24, 18, 24, 18);
        toolbar.setBackgroundColor(getColor(R.color.brand_primary));

        TextView title = new TextView(this);
        title.setText("EduDesk Document / Print Preview");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(15f);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        toolbar.addView(title, titleLp);

        WebView popupWebView = new WebView(this);

        Button btnPrint = new Button(this);
        btnPrint.setText("Save PDF / Print");
        btnPrint.setAllCaps(false);
        btnPrint.setTextColor(0xFFFFFFFF);
        btnPrint.setBackgroundColor(getColor(R.color.brand_green));
        btnPrint.setOnClickListener(v -> printWebViewDocument(popupWebView));
        toolbar.addView(btnPrint);

        Button btnClose = new Button(this);
        btnClose.setText("Close");
        btnClose.setAllCaps(false);
        btnClose.setTextColor(0xFFFFFFFF);
        btnClose.setBackgroundColor(0x33FFFFFF);
        LinearLayout.LayoutParams closeLp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        closeLp.setMarginStart(16);
        toolbar.addView(btnClose, closeLp);

        configureWebView(popupWebView, true);
        popupWebView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri uri = request.getUrl();
                if (handleExternalUri(uri)) {
                    popupDialog.dismiss();
                    return true;
                }
                return false;
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                view.evaluateJavascript(
                        "(function(){window.print=function(){if(window.AndroidPrintBridge){window.AndroidPrintBridge.printNow();}};})();",
                        null
                );
            }
        });

        btnClose.setOnClickListener(v -> {
            popupDialog.dismiss();
            popupWebView.destroy();
        });
        popupDialog.setOnDismissListener(d -> popupWebView.destroy());

        root.addView(toolbar, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        root.addView(popupWebView, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        popupDialog.setContentView(root);
        popupDialog.show();

        WebView.WebViewTransport transport = (WebView.WebViewTransport) resultMsg.obj;
        transport.setWebView(popupWebView);
        resultMsg.sendToTarget();
    }

    private boolean handleExternalUri(Uri uri) {
        if (uri == null) return false;
        String scheme = uri.getScheme() != null ? uri.getScheme().toLowerCase() : "";
        String host = uri.getHost() != null ? uri.getHost().toLowerCase() : "";

        // Keep EduDesk portal pages inside our app WebView
        if (("https".equals(scheme) || "http".equals(scheme)) && ALLOWED_HOST.equals(host)) {
            return false;
        }
        // Launch WhatsApp, UPI, Dialer, Email, or external browser natively
        if ("upi".equals(scheme)
                || "whatsapp".equals(scheme)
                || "tel".equals(scheme)
                || "mailto".equals(scheme)
                || "wa.me".equals(host)
                || "api.whatsapp.com".equals(host)
                || "https".equals(scheme)
                || "http".equals(scheme)) {
            try {
                Intent intent = new Intent(Intent.ACTION_VIEW, uri);
                startActivity(intent);
            } catch (ActivityNotFoundException e) {
                String msg = "upi".equals(scheme)
                        ? "Phone mein koi UPI App (GPay/PhonePe/Paytm) nahi mila."
                        : "Required app open nahi ho paaya.";
                Toast.makeText(this, msg, Toast.LENGTH_SHORT).show();
            }
            return true;
        }
        return false;
    }

    private void printWebViewDocument(WebView target) {
        if (target == null) return;
        PrintManager printManager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
        if (printManager == null) {
            Toast.makeText(this, "Print / PDF service available nahi hai.", Toast.LENGTH_SHORT).show();
            return;
        }
        String jobName = "EduDesk_Parents_Document_" + System.currentTimeMillis();
        PrintDocumentAdapter adapter = target.createPrintDocumentAdapter(jobName);
        printManager.print(jobName, adapter, new PrintAttributes.Builder().build());
    }

    private void createOfferNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    OFFER_CHANNEL_ID,
                    "Offers & Updates",
                    NotificationManager.IMPORTANCE_HIGH
            );
            channel.setDescription("Food deals and order notifications from Shahpura Eats");
            channel.enableVibration(true);
            NotificationManager nm = getSystemService(NotificationManager.class);
            if (nm != null) nm.createNotificationChannel(channel);
        }
    }

    private void showOfferSystemNotification(String title, String body) {
        NotificationManager nm = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) return;
        Intent intent = new Intent(this, MainActivity.class);
        intent.setFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent pi = PendingIntent.getActivity(
                this,
                0,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
        );
        Notification.Builder builder = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? new Notification.Builder(this, OFFER_CHANNEL_ID)
                : new Notification.Builder(this);
        builder.setContentTitle(title)
                .setContentText(body)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setAutoCancel(true)
                .setContentIntent(pi)
                .setDefaults(Notification.DEFAULT_SOUND | Notification.DEFAULT_VIBRATE);
        nm.notify((int) (System.currentTimeMillis() % 100000), builder.build());
    }

    private class CustomerNotifyBridge {
        @JavascriptInterface
        public void setHomePull(boolean active) {
            runOnUiThread(() -> swipeRefresh.setEnabled(!active));
        }

        @JavascriptInterface
        public void notifyOffer(String title, String body) {
            runOnUiThread(() -> showOfferSystemNotification(title, body));
        }
    }

    private class PrintJsBridge {
        private final WebView targetView;

        PrintJsBridge(WebView targetView) {
            this.targetView = targetView;
        }

        @JavascriptInterface
        public void printNow() {
            runOnUiThread(() -> printWebViewDocument(targetView));
        }
    }

    @Override
    protected void onDestroy() {
        if (webView != null) {
            webView.destroy();
        }
        super.onDestroy();
    }
}

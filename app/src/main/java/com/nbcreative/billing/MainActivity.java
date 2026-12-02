package com.nbcreative.billing;

import android.annotation.SuppressLint;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.print.PrintAttributes;
import android.print.PrintDocumentAdapter;
import android.print.PrintManager;
import android.provider.MediaStore;
import android.util.Base64;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;

public class MainActivity extends AppCompatActivity {

    private WebView webView;

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(true);
        settings.setAllowContentAccess(true);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);

        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String url) {
                if (url != null && (url.startsWith("https://wa.me/") || url.startsWith("whatsapp:") || url.startsWith("tel:"))) {
                    try {
                        Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                        startActivity(intent);
                        return true;
                    } catch (Exception ignored) {}
                }
                return false;
            }
        });
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new AndroidBridge(), "AndroidBridge");
        webView.loadUrl("file:///android_asset/index.html");
    }

    @Override
    public void onBackPressed() {
        if (webView != null && webView.canGoBack()) {
            webView.goBack();
        } else {
            super.onBackPressed();
        }
    }

    private File writePdfToDownloadsAndCache(byte[] pdfBytes, String filename) throws Exception {
        String safeName = (filename == null || filename.trim().isEmpty()) ? "NB_Creative_Bill.pdf" : filename.replaceAll("[^a-zA-Z0-9._-]", "_");
        if (!safeName.toLowerCase().endsWith(".pdf")) {
            safeName += ".pdf";
        }

        // 1. Save permanently to Phone File Manager -> Downloads
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            ContentValues values = new ContentValues();
            values.put(MediaStore.Downloads.DISPLAY_NAME, safeName);
            values.put(MediaStore.Downloads.MIME_TYPE, "application/pdf");
            values.put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/NB Creative Bills");
            ContentResolver resolver = getContentResolver();
            Uri uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values);
            if (uri != null) {
                try (OutputStream os = resolver.openOutputStream(uri)) {
                    if (os != null) {
                        os.write(pdfBytes);
                        os.flush();
                    }
                }
            }
        } else {
            File dlDir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "NB Creative Bills");
            if (!dlDir.exists()) dlDir.mkdirs();
            File dlFile = new File(dlDir, safeName);
            try (FileOutputStream fos = new FileOutputStream(dlFile)) {
                fos.write(pdfBytes);
                fos.flush();
            }
        }

        // 2. Also save copy in app cache for reliable FileProvider WhatsApp sharing
        File cacheDir = new File(getCacheDir(), "bills");
        if (!cacheDir.exists()) cacheDir.mkdirs();
        File shareFile = new File(cacheDir, safeName);
        try (FileOutputStream fos = new FileOutputStream(shareFile)) {
            fos.write(pdfBytes);
            fos.flush();
        }
        return shareFile;
    }

    private String findInstalledWhatsAppPackage() {
        PackageManager pm = getPackageManager();
        String[] pkgs = new String[]{"com.whatsapp.w4b", "com.whatsapp"};
        for (String pkg : pkgs) {
            try {
                pm.getPackageInfo(pkg, 0);
                return pkg;
            } catch (Exception ignored) {}
        }
        return null;
    }

    public class AndroidBridge {

        @JavascriptInterface
        public void savePdf(String base64Pdf, String filename) {
            try {
                byte[] pdfBytes = Base64.decode(base64Pdf, Base64.DEFAULT);
                writePdfToDownloadsAndCache(pdfBytes, filename);
                runOnUiThread(() -> Toast.makeText(
                        MainActivity.this,
                        "PDF saved in Downloads/NB Creative Bills/" + filename,
                        Toast.LENGTH_LONG
                ).show());
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                        MainActivity.this,
                        "PDF save failed: " + e.getMessage(),
                        Toast.LENGTH_LONG
                ).show());
            }
        }

        @JavascriptInterface
        public void sharePdfToWhatsApp(String base64Pdf, String filename, String phone, String messageText) {
            try {
                byte[] pdfBytes = Base64.decode(base64Pdf, Base64.DEFAULT);
                File shareFile = writePdfToDownloadsAndCache(pdfBytes, filename);
                Uri contentUri = FileProvider.getUriForFile(
                        MainActivity.this,
                        getPackageName() + ".fileprovider",
                        shareFile
                );

                runOnUiThread(() -> {
                    Toast.makeText(
                            MainActivity.this,
                            "PDF saved in Downloads/NB Creative Bills!",
                            Toast.LENGTH_SHORT
                    ).show();

                    Intent sendIntent = new Intent(Intent.ACTION_SEND);
                    sendIntent.setType("application/pdf");
                    sendIntent.putExtra(Intent.EXTRA_STREAM, contentUri);
                    if (messageText != null && !messageText.isEmpty()) {
                        sendIntent.putExtra(Intent.EXTRA_TEXT, messageText);
                    }
                    sendIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                    String waPkg = findInstalledWhatsAppPackage();
                    if (waPkg != null) {
                        sendIntent.setPackage(waPkg);
                        try {
                            startActivity(sendIntent);
                            return;
                        } catch (Exception ignored) {
                            sendIntent.setPackage(null);
                        }
                    }
                    startActivity(Intent.createChooser(sendIntent, "Send NB Creative Bill PDF"));
                });
            } catch (Exception e) {
                runOnUiThread(() -> Toast.makeText(
                        MainActivity.this,
                        "Share error: " + e.getMessage(),
                        Toast.LENGTH_LONG
                ).show());
            }
        }

        @JavascriptInterface
        public void printPage() {
            runOnUiThread(() -> {
                PrintManager printManager = (PrintManager) getSystemService(Context.PRINT_SERVICE);
                if (printManager != null && webView != null) {
                    PrintDocumentAdapter adapter = webView.createPrintDocumentAdapter("NB_Creative_Bill");
                    PrintAttributes attrs = new PrintAttributes.Builder()
                            .setMediaSize(PrintAttributes.MediaSize.ISO_A4)
                            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
                            .build();
                    printManager.print("NB Creative Bill", adapter, attrs);
                }
            });
        }
    }
}

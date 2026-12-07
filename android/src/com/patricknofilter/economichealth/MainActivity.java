package com.patricknofilter.economichealth;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.Settings;
import android.webkit.JavascriptInterface;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.File;
import java.lang.ref.WeakReference;

/**
 * Economic Health - WebView shell.
 * Loads the single-file dashboard from assets. Universal file-URL access is
 * enabled so the file:// page can fetch https market APIs (Stooq) directly
 * without CORS issues.
 *
 * Self-update: the page checks version.json on GitHub; when a newer release
 * exists it calls Android.downloadUpdate(url, fileName) through the JS
 * bridge. The APK downloads via DownloadManager into the app's external
 * files dir and the system installer is opened on completion (Android
 * still asks the user to confirm the install).
 */
public class MainActivity extends Activity {
    private WebView wv;
    private long downloadId = -1;
    private String pendingFileName = null;

    private final BroadcastReceiver downloadReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context ctx, Intent intent) {
            long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1);
            if (id != downloadId) return;
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            Cursor c = dm.query(new DownloadManager.Query().setFilterById(id));
            boolean ok = false;
            if (c != null && c.moveToFirst()) {
                int status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                ok = status == DownloadManager.STATUS_SUCCESSFUL;
            }
            if (c != null) c.close();
            if (ok) installApk(pendingFileName);
            else Toast.makeText(MainActivity.this, "Download pembaruan gagal, coba lagi", Toast.LENGTH_LONG).show();
        }
    };

    /** JS bridge exposed to the page as window.Android. */
    public static class UpdateBridge {
        private final WeakReference<MainActivity> ref;

        UpdateBridge(MainActivity a) {
            ref = new WeakReference<>(a);
        }

        @JavascriptInterface
        public void downloadUpdate(String url, String fileName) {
            MainActivity a = ref.get();
            if (a == null) return;
            a.runOnUiThread(() -> a.startDownload(url, fileName));
        }
    }

    private File updateFile(String fileName) {
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        return dir == null ? null : new File(dir, fileName);
    }

    private void startDownload(String url, String fileName) {
        pendingFileName = fileName;
        File f = updateFile(fileName);
        if (f != null && f.exists() && f.length() > 0) {
            installApk(fileName); // already downloaded earlier
            return;
        }
        DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
        req.setTitle("Economic Health — pembaruan");
        req.setDescription("Mengunduh " + fileName);
        req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
        req.setDestinationInExternalFilesDir(this, Environment.DIRECTORY_DOWNLOADS, fileName);
        req.setMimeType("application/vnd.android.package-archive");
        downloadId = dm.enqueue(req);
        Toast.makeText(this, "Mengunduh pembaruan…", Toast.LENGTH_SHORT).show();
    }

    private void installApk(String fileName) {
        if (fileName == null) return;
        if (Build.VERSION.SDK_INT >= 26 && !getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(this, "Izinkan instal dari app ini, lalu ketuk Download lagi", Toast.LENGTH_LONG).show();
            Intent s = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + getPackageName()));
            startActivity(s);
            return;
        }
        File f = updateFile(fileName);
        if (f == null || !f.exists()) {
            Toast.makeText(this, "File pembaruan tidak ditemukan", Toast.LENGTH_LONG).show();
            return;
        }
        Uri uri = Uri.parse("content://" + getPackageName() + ".fileprovider/" + fileName);
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(uri, "application/vnd.android.package-archive");
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
        startActivity(i);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        wv = new WebView(this);
        WebSettings ws = wv.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setAllowFileAccess(true);
        ws.setAllowContentAccess(true);
        // Allow the local file:// dashboard to call https APIs (CORS bypass)
        ws.setAllowFileAccessFromFileURLs(true);
        ws.setAllowUniversalAccessFromFileURLs(true);
        ws.setMediaPlaybackRequiresUserGesture(false);
        ws.setLoadWithOverviewMode(true);
        ws.setUseWideViewPort(true);
        // Explicit Chrome-Mobile UA (matches the UA investing.com was verified with)
        // so sites serve the standard mobile page instead of a WebView-specific one.
        ws.setUserAgentString("Mozilla/5.0 (Linux; Android 14; SM-A336E) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
        wv.setWebViewClient(new WebViewClient());
        wv.addJavascriptInterface(new UpdateBridge(this), "Android");
        // Android 14+ requires an explicit export flag for this broadcast;
        // the sender is the system DownloadManager, so EXPORTED it is.
        // Guarded so a receiver problem can never take the app down.
        try {
            IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(downloadReceiver, filter, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(downloadReceiver, filter);
            }
        } catch (Exception ignored) {
        }
        setContentView(wv);
        if (savedInstanceState == null) {
            wv.loadUrl("file:///android_asset/www/index.html");
        }
    }

    @Override
    protected void onDestroy() {
        try {
            unregisterReceiver(downloadReceiver);
        } catch (IllegalArgumentException ignored) {
        }
        super.onDestroy();
    }

    @Override
    protected void onSaveInstanceState(Bundle outState) {
        super.onSaveInstanceState(outState);
        wv.saveState(outState);
    }

    @Override
    protected void onRestoreInstanceState(Bundle savedInstanceState) {
        super.onRestoreInstanceState(savedInstanceState);
        wv.restoreState(savedInstanceState);
    }

    @Override
    public void onBackPressed() {
        // Ask the page to close its topmost overlay (stock detail -> stock list
        // -> IHSG detail); only leave the app when no overlay is open.
        wv.evaluateJavascript(
            "(window.__closeTop ? window.__closeTop() : 'none')",
            v -> {
                if ("\"closed\"".equals(v)) return; // overlay handled it
                if (wv.canGoBack()) wv.goBack();
                else MainActivity.super.onBackPressed();
            });
    }
}

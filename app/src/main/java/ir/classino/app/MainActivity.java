package ir.classino.app;

import android.Manifest;
import android.app.Activity;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.view.WindowManager;
import android.webkit.DownloadListener;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.HashMap;

/** Classino: loads the bundled site (assets/index.html) from a secure https origin, so the microphone works. */
public class MainActivity extends Activity {
    private static final String HOST = "appassets.androidx.net";
    private static final String HOME = "https://" + HOST + "/index.html";
    private static final int REQ_MIC = 1, REQ_FILE = 2;

    private WebView web;
    private PermissionRequest pendingWebPerm;
    private ValueCallback<Uri[]> fileCb;
    private long lastBack;

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setSupportZoom(false);
        s.setBuiltInZoomControls(false);
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_NEVER_ALLOW);
        s.setUserAgentString(s.getUserAgentString() + " ClassinoApp/1.0");
        web.setOverScrollMode(View.OVER_SCROLL_NEVER);

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView v, WebResourceRequest r) {
                return serve(r.getUrl());
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                return openExternal(r.getUrl());
            }

            @SuppressWarnings("deprecation")
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String url) {
                return openExternal(Uri.parse(url));
            }
        });

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onPermissionRequest(final PermissionRequest req) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!HOST.equals(req.getOrigin().getHost())) { req.deny(); return; }
                        boolean audio = false;
                        for (String r : req.getResources()) {
                            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) audio = true;
                        }
                        if (!audio) { req.deny(); return; }
                        if (hasMic()) {
                            req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                        } else {
                            pendingWebPerm = req;
                            requestMic();
                        }
                    }
                });
            }

            @Override
            public void onPermissionRequestCanceled(PermissionRequest req) {
                if (pendingWebPerm == req) pendingWebPerm = null;
            }

            @Override
            public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams params) {
                if (fileCb != null) fileCb.onReceiveValue(null);
                fileCb = cb;
                try {
                    startActivityForResult(params.createIntent(), REQ_FILE);
                } catch (Exception e) {
                    fileCb = null;
                    return false;
                }
                return true;
            }
        });

        web.setDownloadListener(new DownloadListener() {
            @Override
            public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                if (url.startsWith("data:")) saveDataUrl(url);
                else openExternal(Uri.parse(url));
            }
        });

        if (!hasMic()) requestMic();   // ask for the microphone once, at first launch
        if (state == null) web.loadUrl(HOME); else web.restoreState(state);
    }

    // ---- bundled site served as https://appassets.androidx.net/ (secure origin => microphone allowed) ----
    private WebResourceResponse serve(Uri u) {
        if (!HOST.equals(u.getHost())) return null;
        String p = u.getPath();
        if (p == null || p.equals("/")) p = "/index.html";
        try {
            InputStream in = getAssets().open(p.substring(1));
            String mime = p.endsWith(".html") ? "text/html" : p.endsWith(".js") ? "application/javascript"
                    : p.endsWith(".css") ? "text/css" : "application/octet-stream";
            return new WebResourceResponse(mime, "UTF-8", in);
        } catch (IOException e) {
            return new WebResourceResponse("text/plain", "UTF-8", 404, "Not Found",
                    new HashMap<String, String>(), new ByteArrayInputStream(new byte[0]));
        }
    }

    private boolean openExternal(Uri u) {
        if (HOST.equals(u.getHost())) return false;
        String sc = u.getScheme();
        if ("http".equals(sc) || "https".equals(sc)) {
            try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception ignored) { }
        }
        return true;
    }

    // ---- microphone permission ----
    private boolean hasMic() {
        return Build.VERSION.SDK_INT < 23
                || checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED;
    }

    private void requestMic() {
        if (Build.VERSION.SDK_INT >= 23) requestPermissions(new String[]{Manifest.permission.RECORD_AUDIO}, REQ_MIC);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        super.onRequestPermissionsResult(code, perms, res);
        if (code != REQ_MIC) return;
        boolean ok = res.length > 0 && res[0] == PackageManager.PERMISSION_GRANTED;
        if (pendingWebPerm != null) {
            if (ok) pendingWebPerm.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
            else pendingWebPerm.deny();
            pendingWebPerm = null;
        }
        if (!ok) Toast.makeText(this, "برای صحبت‌کردن، دسترسی میکروفون را از تنظیمات برنامه فعال کن.", Toast.LENGTH_LONG).show();
    }

    // ---- PDF upload (file chooser) ----
    @Override
    protected void onActivityResult(int req, int res, Intent data) {
        super.onActivityResult(req, res, data);
        if (req == REQ_FILE && fileCb != null) {
            fileCb.onReceiveValue(WebChromeClient.FileChooserParams.parseResult(res, data));
            fileCb = null;
        }
    }

    // ---- "save image" button: data: URLs ----
    private void saveDataUrl(String url) {
        try {
            int c = url.indexOf(',');
            String mime = url.substring(5, c).split(";")[0];
            byte[] data = Base64.decode(url.substring(c + 1), Base64.DEFAULT);
            String ext = mime.endsWith("png") ? "png" : mime.endsWith("jpeg") ? "jpg" : mime.endsWith("pdf") ? "pdf" : "bin";
            String name = "classino-" + System.currentTimeMillis() + "." + ext;
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues v = new ContentValues();
                v.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                v.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                v.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/Classino");
                Uri out = getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, v);
                OutputStream os = getContentResolver().openOutputStream(out);
                os.write(data);
                os.close();
                Toast.makeText(this, "ذخیره شد: Downloads/Classino", Toast.LENGTH_LONG).show();
            } else {
                File f = new File(getExternalFilesDir(Environment.DIRECTORY_PICTURES), name);
                FileOutputStream os = new FileOutputStream(f);
                os.write(data);
                os.close();
                Toast.makeText(this, "ذخیره شد: " + f.getAbsolutePath(), Toast.LENGTH_LONG).show();
            }
        } catch (Exception e) {
            Toast.makeText(this, "ذخیره‌ی فایل ناموفق بود.", Toast.LENGTH_LONG).show();
        }
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        long now = System.currentTimeMillis();
        if (now - lastBack < 2000) super.onBackPressed();
        else {
            lastBack = now;
            Toast.makeText(this, "برای خروج، دوباره بزن.", Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    protected void onDestroy() {
        if (web != null) web.destroy();
        super.onDestroy();
    }
}

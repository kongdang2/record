package io.github.kongdang2.tongbeonyeok;

import android.Manifest;
import android.app.Activity;
import android.content.ActivityNotFoundException;
import android.content.ContentResolver;
import android.content.ContentValues;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.util.Base64;
import android.view.View;
import android.view.WindowInsets;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;

import java.io.File;
import java.io.FileOutputStream;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 통번역 웹앱(https://kongdang2.github.io/record/)을 그대로 띄우는 껍데기.
 * 화면·기능은 웹앱 그대로이고, 안드로이드에서만 필요한 것만 더한다:
 *  - 녹음·정리 중 백그라운드 유지(KeepAliveService + KeepWebView)
 *  - 마이크 권한, 파일 고르기, 녹음·Word 파일을 다운로드 폴더에 저장
 * 웹앱 쪽은 window.TbAndroid 가 있으면 이 기능들을 쓴다(index.html 의 TbNative).
 */
public class MainActivity extends Activity {
    static final String HOME = "https://kongdang2.github.io/record/";
    static final String HOST = "kongdang2.github.io";
    static final int REQ_PERM = 1, REQ_FILE = 2;

    private KeepWebView web;
    private PermissionRequest pendingPerm;
    private ValueCallback<Uri[]> pendingFiles;

    @Override
    protected void onCreate(Bundle saved) {
        super.onCreate(saved);
        web = new KeepWebView(this);
        web.setBackgroundColor(Color.WHITE);
        android.widget.FrameLayout root = new android.widget.FrameLayout(this);
        root.setBackgroundColor(Color.WHITE);
        root.addView(web, new android.widget.FrameLayout.LayoutParams(-1, -1));
        setContentView(root);
        fitInsets(root);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setUserAgentString(s.getUserAgentString() + " TbAndroid/" + BuildConfigHelper.version(this));
        if (Build.VERSION.SDK_INT >= 26) web.setRendererPriorityPolicy(WebView.RENDERER_PRIORITY_IMPORTANT, false);

        web.addJavascriptInterface(new Bridge(), "TbAndroid");
        web.setWebViewClient(new Client());
        web.setWebChromeClient(new Chrome());
        web.setDownloadListener((url, ua, cd, mime, len) -> openOutside(Uri.parse(url)));

        if (saved != null) web.restoreState(saved);
        if (web.getUrl() == null) web.loadUrl(HOME);
    }

    /* 안드로이드 15부터 화면이 상태 표시줄·키보드 밑까지 깔린다 — 그만큼 안쪽으로 띄운다 */
    @SuppressWarnings("deprecation")
    private void fitInsets(View v) {
        v.setOnApplyWindowInsetsListener((view, ins) -> {
            int l, t, r, b;
            if (Build.VERSION.SDK_INT >= 30) {
                android.graphics.Insets i = ins.getInsets(WindowInsets.Type.systemBars() | WindowInsets.Type.ime() | WindowInsets.Type.displayCutout());
                l = i.left; t = i.top; r = i.right; b = i.bottom;
            } else {
                l = ins.getSystemWindowInsetLeft(); t = ins.getSystemWindowInsetTop();
                r = ins.getSystemWindowInsetRight(); b = ins.getSystemWindowInsetBottom();
            }
            view.setPadding(l, t, r, b);
            return ins;
        });
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    /* 뒤로 — 웹앱 안에서 뒤로 갈 곳이 있으면 거기로, 없으면 앱을 끄지 않고 뒤로 보낸다(녹음이 끊기지 않게) */
    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (web.canGoBack()) web.goBack();
        else moveTaskToBack(true);
    }

    @Override
    protected void onDestroy() {
        KeepAliveService.stop(this);
        if (web != null) { web.setKeepAlive(false); web.destroy(); }
        super.onDestroy();
    }

    private void openOutside(Uri u) {
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); }
        catch (ActivityNotFoundException e) { toast("열 수 있는 앱이 없습니다"); }
    }

    private void toast(String m) { runOnUiThread(() -> Toast.makeText(this, m, Toast.LENGTH_SHORT).show()); }

    static boolean ours(Uri u) {
        return u != null && "https".equals(u.getScheme()) && HOST.equalsIgnoreCase(u.getHost());
    }

    /* ── 페이지 이동: 웹앱 주소만 앱 안에서, 나머지는 기본 브라우저로 ── */
    private class Client extends WebViewClient {
        @Override
        public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest req) {
            Uri u = req.getUrl();
            if (ours(u)) return false;
            openOutside(u);
            return true;
        }

        @Override
        public boolean onRenderProcessGone(WebView v, RenderProcessGoneDetail d) {
            // 화면 엔진이 죽으면 앱이 같이 꺼지지 않게 다시 띄운다
            KeepAliveService.stop(MainActivity.this);
            recreate();
            return true;
        }
    }

    /* ── 마이크 권한 · 파일 고르기 ── */
    private class Chrome extends WebChromeClient {
        @Override
        public void onPermissionRequest(PermissionRequest req) {
            runOnUiThread(() -> {
                boolean audio = false;
                for (String r : req.getResources()) if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(r)) audio = true;
                if (!audio || !ours(req.getOrigin())) { req.deny(); return; }
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                    req.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
                    return;
                }
                if (pendingPerm != null) pendingPerm.deny();
                pendingPerm = req;
                List<String> want = new ArrayList<>();
                want.add(Manifest.permission.RECORD_AUDIO);
                if (Build.VERSION.SDK_INT >= 33) want.add(Manifest.permission.POST_NOTIFICATIONS);
                requestPermissions(want.toArray(new String[0]), REQ_PERM);
            });
        }

        @Override
        public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
            if (pendingFiles != null) pendingFiles.onReceiveValue(null);
            pendingFiles = cb;
            Intent i = new Intent(Intent.ACTION_GET_CONTENT);
            i.addCategory(Intent.CATEGORY_OPENABLE);
            String[] types = p.getAcceptTypes();
            List<String> mimes = new ArrayList<>();
            if (types != null) for (String t : types) for (String x : t.split(",")) {
                x = x.trim();
                if (x.contains("/")) mimes.add(x);
            }
            i.setType(mimes.size() == 1 ? mimes.get(0) : "*/*");
            if (mimes.size() > 1) i.putExtra(Intent.EXTRA_MIME_TYPES, mimes.toArray(new String[0]));
            if (p.getMode() == FileChooserParams.MODE_OPEN_MULTIPLE) i.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
            try { startActivityForResult(Intent.createChooser(i, "파일 고르기"), REQ_FILE); }
            catch (ActivityNotFoundException e) { pendingFiles = null; return false; }
            return true;
        }
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] res) {
        if (code != REQ_PERM || pendingPerm == null) return;
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
            pendingPerm.grant(new String[]{PermissionRequest.RESOURCE_AUDIO_CAPTURE});
        else {
            pendingPerm.deny();
            toast("마이크 권한이 없어 녹음할 수 없습니다 — 설정 > 앱 > 통번역 > 권한에서 켜 주세요");
        }
        pendingPerm = null;
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        super.onActivityResult(code, result, data);
        if (code != REQ_FILE || pendingFiles == null) return;
        Uri[] out = null;
        if (result == RESULT_OK && data != null) {
            if (data.getClipData() != null) {
                int n = data.getClipData().getItemCount();
                out = new Uri[n];
                for (int k = 0; k < n; k++) out[k] = data.getClipData().getItemAt(k).getUri();
            } else if (data.getData() != null) out = new Uri[]{data.getData()};
        }
        pendingFiles.onReceiveValue(out);
        pendingFiles = null;
    }

    /* ── 웹앱이 부르는 기능(window.TbAndroid) ── */
    private class Bridge {
        private final Map<String, OutputStream> outs = new HashMap<>();
        private final Map<String, Uri> uris = new HashMap<>();
        private int seq = 0;

        /** 녹음(mic)·정리(any) 중이면 알림을 띄우고 백그라운드에서도 계속 돌게 한다. 둘 다 끝나면 끈다 */
        @JavascriptInterface
        public void keepAlive(boolean mic, boolean any, String text) {
            runOnUiThread(() -> {
                if (any) {
                    KeepAliveService.update(MainActivity.this, mic, text);
                    web.setKeepAlive(true);
                } else {
                    KeepAliveService.stop(MainActivity.this);
                    web.setKeepAlive(false);
                }
            });
        }

        @JavascriptInterface
        public String version() { return BuildConfigHelper.version(MainActivity.this); }

        /** 파일 저장 시작 — 다운로드/통번역 폴더. 돌려주는 값으로 saveChunk·saveEnd 를 부른다 */
        @JavascriptInterface
        public synchronized String saveBegin(String name, String mime) {
            try {
                String id = "f" + (++seq);
                if (mime == null || mime.isEmpty()) mime = "application/octet-stream";
                OutputStream os;
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues cv = new ContentValues();
                    cv.put(MediaStore.MediaColumns.DISPLAY_NAME, name);
                    cv.put(MediaStore.MediaColumns.MIME_TYPE, mime);
                    cv.put(MediaStore.MediaColumns.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/통번역");
                    cv.put(MediaStore.MediaColumns.IS_PENDING, 1);
                    ContentResolver cr = getContentResolver();
                    Uri u = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
                    if (u == null) return "";
                    os = cr.openOutputStream(u);
                    uris.put(id, u);
                } else {
                    File dir = new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "통번역");
                    dir.mkdirs();
                    os = new FileOutputStream(new File(dir, name));
                }
                if (os == null) return "";
                outs.put(id, os);
                return id;
            } catch (Exception e) {
                return "";
            }
        }

        @JavascriptInterface
        public synchronized boolean saveChunk(String id, String b64) {
            OutputStream os = outs.get(id);
            if (os == null) return false;
            try { os.write(Base64.decode(b64, Base64.DEFAULT)); return true; }
            catch (Exception e) { return false; }
        }

        @JavascriptInterface
        public synchronized String saveEnd(String id, boolean ok) {
            OutputStream os = outs.remove(id);
            Uri u = uris.remove(id);
            try { if (os != null) os.close(); } catch (Exception e) { ok = false; }
            if (u != null) {
                try {
                    if (ok) {
                        ContentValues cv = new ContentValues();
                        cv.put(MediaStore.MediaColumns.IS_PENDING, 0);
                        getContentResolver().update(u, cv, null, null);
                    } else getContentResolver().delete(u, null, null);
                } catch (Exception e) { ok = false; }
            }
            if (!ok) { toast("파일을 저장하지 못했습니다"); return ""; }
            String where = Build.VERSION.SDK_INT >= 29 ? "다운로드/통번역" : "앱 폴더(Android/data/…/Download/통번역)";
            toast(where + " 폴더에 저장했습니다");
            return where;
        }
    }
}

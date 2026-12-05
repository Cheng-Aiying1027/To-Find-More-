package com.priceradar.app;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLContext;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.security.cert.X509Certificate;

import android.webkit.JavascriptInterface;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;

import java.io.File;
import java.io.FileOutputStream;

/**
 * 原生 HTTP 桥:WebView 里的 JS 通过它发请求,绕过 WebView 的 CORS 限制。
 * 支持自定义 header(带 Cookie)、超时,返回 JSON 字符串。
 */
public class ApiBridge {
    private static final String TAG = "ApiBridge";
    private final MainActivity act;

    public ApiBridge(MainActivity act) {
        this.act = act;
        initTrustAll();
    }

    /** 保留无参构造以兼容旧调用 */
    public ApiBridge() { this.act = null; initTrustAll(); }

    private void initTrustAll() {
        // 允许所有证书 —— 针对部分电商站点证书链在移动端 WebView 的问题。
        // 仅用于本工具抓取公开价格,不涉及用户隐私提交。
        try {
            TrustManager[] trustAll = new TrustManager[]{new X509TrustManager() {
                public void checkClientTrusted(X509Certificate[] chain, String authType) {}
                public void checkServerTrusted(X509Certificate[] chain, String authType) {}
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
            }};
            SSLContext sc = SSLContext.getInstance("TLS");
            sc.init(null, trustAll, new java.security.SecureRandom());
            HttpsURLConnection.setDefaultSSLSocketFactory(sc.getSocketFactory());
        } catch (Exception e) {
            Log.e(TAG, "SSL init failed", e);
        }
    }

    // ===== 双模式抓取相关:由主界面 JS 调用 =====
    @JavascriptInterface
    public String loginStatus() { return act != null ? act.loginStatus() : "{\"logged\":false}"; }

    @JavascriptInterface
    public void openLogin() { if (act != null) act.openLogin(); }

    /** 打开闲鱼搜索页触发验证框(keyword 为当前查询词) */
    @JavascriptInterface
    public void openVerify(String keyword) { if (act != null) act.openVerify(keyword); }

    @JavascriptInterface
    public void closeLogin() { if (act != null) act.closeLogin(); }

    @JavascriptInterface
    public String exportCookie() { return act != null ? act.exportXyCookie() : ""; }

    /** 在闲鱼 WebView 上下文抓取,结果回传主界面 window[cbName](json) */
    @JavascriptInterface
    public void webSearch(String keyword, String cbName) {
        if (act != null) act.webSearch(keyword, cbName);
    }

    /** DOM 抓取:打开闲鱼搜索页,读取页面已渲染的真实商品数据 */
    @JavascriptInterface
    public void domSearch(String keyword, String cbName) {
        if (act != null) act.domSearch(keyword, cbName);
    }

    /** JS 调用:http(url, method, headersJson, body) -> 返回 {status, body, headers} */
    @JavascriptInterface
    public String http(String url, String method, String headersJson, String body) {
        HttpURLConnection conn = null;
        try {
            URL u = new URL(url);
            conn = (HttpURLConnection) u.openConnection();
            conn.setRequestMethod(method == null ? "GET" : method.toUpperCase());
            conn.setConnectTimeout(20000);
            conn.setReadTimeout(20000);
            conn.setInstanceFollowRedirects(true);
            conn.setDoInput(true);

            if (headersJson != null && !headersJson.trim().isEmpty()) {
                JSONObject headers = new JSONObject(headersJson);
                Iterator<String> keys = headers.keys();
                while (keys.hasNext()) {
                    String k = keys.next();
                    conn.setRequestProperty(k, headers.getString(k));
                }
            }

            if (body != null && !body.isEmpty()
                    && !"GET".equalsIgnoreCase(conn.getRequestMethod())) {
                conn.setDoOutput(true);
                conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
                OutputStream os = conn.getOutputStream();
                os.write(body.getBytes(StandardCharsets.UTF_8));
                os.flush();
                os.close();
            }

            int status = conn.getResponseCode();
            InputStream is = status >= 400 ? conn.getErrorStream() : conn.getInputStream();
            String resp = readStream(is);
            // 响应里的 Set-Cookie (供两步 token 流程使用)
            JSONObject respHeaders = new JSONObject();
            Map<String, java.util.List<String>> h = conn.getHeaderFields();
            for (Map.Entry<String, java.util.List<String>> e : h.entrySet()) {
                if (e.getKey() != null && !e.getValue().isEmpty()) {
                    // 多个 Set-Cookie 会被合并到同一个 key 的列表里,必须全部拼接,
                    // 否则可能丢掉携带 _m_h5_tk 的那个,导致签名流程拿不到 token。
                    if ("Set-Cookie".equalsIgnoreCase(e.getKey())) {
                        respHeaders.put(e.getKey(), String.join("; ", e.getValue()));
                    } else {
                        respHeaders.put(e.getKey(), e.getValue().get(0));
                    }
                }
            }
            JSONObject out = new JSONObject();
            out.put("status", status);
            out.put("body", resp);
            out.put("headers", respHeaders);
            return out.toString();
        } catch (Exception e) {
            Log.e(TAG, "http error: " + e.getMessage(), e);
            JSONObject out = new JSONObject();
            try {
                out.put("status", 0);
                out.put("body", "");
                out.put("error", String.valueOf(e.getMessage()));
                out.put("headers", new JSONObject());
            } catch (Exception ignored) {}
            return out.toString();
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private String readStream(InputStream is) {
        if (is == null) return "";
        StringBuilder sb = new StringBuilder();
        try (BufferedReader br = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
            String line;
            while ((line = br.readLine()) != null) sb.append(line).append("\n");
        } catch (Exception e) {
            Log.e(TAG, "read error", e);
        }
        return sb.toString();
    }

    /** 开屏主动查询:闲鱼预热页是否已加载完成 */
    @JavascriptInterface
    public boolean isWarmDone() { return act != null && act.isWarmDone(); }

    @JavascriptInterface
    public String version() { return "1.0"; }

    // ==================== OTA 在线更新 ====================

    /** 当前 App 版本信息;版本比对由前端 JS 完成,这里只提供本地版本号 */
    @JavascriptInterface
    public String appVersion() {
        if (act == null) return "{\"code\":0,\"name\":\"\"}";
        try {
            android.content.pm.PackageInfo pi = act.getPackageManager()
                    .getPackageInfo(act.getPackageName(), 0);
            JSONObject o = new JSONObject();
            o.put("code", pi.versionCode);
            o.put("name", pi.versionName);
            return o.toString();
        } catch (Exception e) {
            return "{\"code\":0,\"name\":\"\",\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    /**
     * 异步下载 APK 到 cacheDir/ota/,通过 cbName 回调进度与结果。
     * 回调 JSON: {phase:'progress',pct:0-100,received,total} / {phase:'done',size} / {phase:'error',msg}
     */
    @JavascriptInterface
    public void downloadApk(final String url, final String cbName) {
        if (act == null) return;
        new Thread(new Runnable() {
            @Override public void run() {
                HttpURLConnection conn = null;
                FileOutputStream fos = null;
                try {
                    URL u = new URL(url);
                    conn = (HttpURLConnection) u.openConnection();
                    conn.setRequestMethod("GET");
                    conn.setConnectTimeout(20000);
                    conn.setReadTimeout(30000);
                    conn.setInstanceFollowRedirects(true);
                    int status = conn.getResponseCode();
                    if (status < 200 || status >= 300) {
                        emit(cbName, "{\"phase\":\"error\",\"msg\":\"HTTP " + status + "\"}");
                        return;
                    }
                    File dir = new File(act.getCacheDir(), "ota");
                    if (!dir.exists()) dir.mkdirs();
                    File apk = new File(dir, OtaFileProvider.FILE_NAME);
                    if (apk.exists()) apk.delete();
                    long total = conn.getContentLength();
                    InputStream is = conn.getInputStream();
                    fos = new FileOutputStream(apk);
                    byte[] buf = new byte[16 * 1024];
                    long received = 0;
                    int n;
                    int lastPct = -1;
                    long lastEmit = 0;
                    while ((n = is.read(buf)) > 0) {
                        fos.write(buf, 0, n);
                        received += n;
                        int pct = total > 0 ? (int) (received * 100 / total) : -1;
                        long now = System.currentTimeMillis();
                        // 节流:百分比变化且距上次 >=120ms 才回调,避免刷屏
                        if (pct >= 0 && pct != lastPct && now - lastEmit >= 120) {
                            lastPct = pct; lastEmit = now;
                            emit(cbName, "{\"phase\":\"progress\",\"pct\":" + pct
                                    + ",\"received\":" + received + ",\"total\":" + total + "}");
                        }
                    }
                    fos.flush();
                    if (is != null) is.close();
                    JSONObject done = new JSONObject();
                    done.put("phase", "done");
                    done.put("size", apk.length());
                    emit(cbName, done.toString());
                } catch (Exception e) {
                    Log.e(TAG, "downloadApk error: " + e.getMessage(), e);
                    JSONObject err = new JSONObject();
                    try {
                        err.put("phase", "error");
                        err.put("msg", String.valueOf(e.getMessage()));
                    } catch (Exception ignored) {}
                    emit(cbName, err.toString());
                } finally {
                    if (fos != null) try { fos.close(); } catch (Exception ignored) {}
                    if (conn != null) conn.disconnect();
                }
            }
        }).start();
    }

    /** 把下载回调安全送回主线程 WebView */
    private void emit(String cbName, String json) {
        if (act == null || cbName == null) return;
        final String js = "(function(){try{var f=window[" + JSONObject.quote(cbName)
                + "];if(f)f(" + JSONObject.quote(json) + ");}catch(e){}})()";
        act.runOnUiThread(new Runnable() {
            @Override public void run() { act.evalJs(js); }
        });
    }

    /** 拉起系统安装器安装已下载的 APK;若未授予"安装未知应用"权限则引导去设置页 */
    @JavascriptInterface
    public void installApk() {
        if (act == null) return;
        act.runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    File apk = new File(act.getCacheDir(), "ota/" + OtaFileProvider.FILE_NAME);
                    if (!apk.exists()) { act.evalJs("if(window.onOtaError)window.onOtaError('安装包不存在,请重新下载')"); return; }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            && !act.getPackageManager().canRequestPackageInstalls()) {
                        // 未开启"允许安装未知应用" → 引导到设置页,并回传提示
                        Intent intent = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:" + act.getPackageName()));
                        act.startActivity(intent);
                        act.evalJs("if(window.onOtaNeedPerm)window.onOtaNeedPerm()");
                        return;
                    }
                    Uri uri = OtaFileProvider.apkUri(act.getPackageName() + ".otaprovider");
                    Intent install = new Intent(Intent.ACTION_VIEW);
                    install.setDataAndType(uri, "application/vnd.android.package-archive");
                    install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    install.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    act.startActivity(install);
                } catch (Exception e) {
                    Log.e(TAG, "installApk error", e);
                    act.evalJs("if(window.onOtaError)window.onOtaError(" + JSONObject.quote(String.valueOf(e.getMessage())) + ")");
                }
            }
        });
    }
}

package com.priceradar.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.view.Gravity;
import android.net.Uri;
import android.os.Bundle;
import android.util.Log;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;

/** 主界面:管理「UI WebView」和「闲鱼登录/抓取 WebView」两个 WebView */
public class MainActivity extends Activity {
    private static final String TAG = "FOM";
    private ValueCallback<Uri[]> filePathCallback;
    private static final int FILE_CHOOSER_REQUEST = 1001;

    private WebView web;      // 主界面(index.html)
    private WebView xyWeb;    // 闲鱼登录 + 抓取(真实浏览器环境)
    private Button backBtn;   // 从闲鱼页返回主界面
    private String pendingDomCb = null;  // DOM 抓取:等待注入提取脚本的回调名
    private boolean warmDone = false;     // 闲鱼预热页是否已加载完成(开屏进度条据此结束)
    private boolean warmNotified = false; // 是否已通知过 JS,避免重复

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);

        // ---- 根布局:叠加两个 WebView ----
        FrameLayout root = new FrameLayout(this);

        web = new WebView(this);
        setupCommon(web, false);
        web.addJavascriptInterface(new ApiBridge(this), "NativeHttp");
        web.loadUrl("file:///android_asset/index.html");
        root.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        xyWeb = new WebView(this);
        setupCommon(xyWeb, true);
        cm.setAcceptThirdPartyCookies(xyWeb, true);
        xyWeb.addJavascriptInterface(new FomBridge(), "FomBridge");
        xyWeb.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView v, String url) {
                // 登录态变化时可主动通知主界面刷新状态
                web.evaluateJavascript("if(window.onXyPage)window.onXyPage()", null);
                // 预热完成:闲鱼首页加载完 → 通知开屏进度条结束(必须在主线程)
                if (url != null && url.contains("goofish.com") && !warmNotified) {
                    markWarmDone();
                }
                // DOM 抓取:搜索页加载完成后,延迟注入提取脚本(等 SPA 异步渲染商品)
                if (pendingDomCb != null && url != null && url.contains("goofish.com")
                        && url.contains("/search")) {
                    final String cb = pendingDomCb;
                    pendingDomCb = null;
                    v.postDelayed(new Runnable() {
                        @Override public void run() {
                            try { v.evaluateJavascript(buildDomExtractScript(cb), null); }
                            catch (Exception e) { callbackMain(cb, "{\"__error\":\"inject failed: " + e.getMessage() + "\"}"); }
                        }
                    }, 1200);
                }
            }
        });
        xyWeb.loadUrl("about:blank");
        FrameLayout.LayoutParams xyParams = new FrameLayout.LayoutParams(1, 1);
        xyWeb.setVisibility(View.VISIBLE);   // 保持可见,避免 JS 被节流
        root.addView(xyWeb, xyParams);

        // ---- 返回按钮:盖在闲鱼 WebView 顶部 ----
        backBtn = new Button(this);
        backBtn.setText("← 返回 Find Out More");
        backBtn.setBackgroundColor(Color.parseColor("#20232b"));
        backBtn.setTextColor(Color.WHITE);
        backBtn.setAlpha(0.92f);
        backBtn.setVisibility(View.GONE);
        FrameLayout.LayoutParams bp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        // 移到底部居中,避免遮挡闲鱼顶部搜索框
        bp.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        bp.bottomMargin = 16;
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { closeLogin(); }
        });
        root.addView(backBtn, bp);

        setContentView(root);

        // 后台预热:App 一启动就加载闲鱼首页,与开屏并行,提前热好渲染进程/登录态/缓存。
        // 开屏进度条会等预热完成(onWarmDone)后再进主界面,把加载卡顿藏在开屏遮罩下。
        web.postDelayed(new Runnable() {
            @Override public void run() { warmupXy(); }
        }, 120);
        // 兜底:无论闲鱼页是否加载成功,12 秒后强制结束预热等待,绝不把用户挡在开屏
        web.postDelayed(new Runnable() {
            @Override public void run() { markWarmDone(); }
        }, 12000);
    }

    /** 供 JS 主动查询预热是否完成(防止回调时序错过) */
    public boolean isWarmDone() { return warmDone; }

    /** 供 ApiBridge 在主线程向 UI WebView 注入 JS(OTA 下载回调等) */
    public void evalJs(String js) {
        try { web.evaluateJavascript(js, null); }
        catch (Exception e) { Log.e(TAG, "evalJs failed", e); }
    }

    /** 标记预热完成并通知开屏进度条(只通知一次) */
    private void markWarmDone() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (warmNotified) return;
                warmNotified = true;
                warmDone = true;
                // 缩回闲鱼页,确保主界面在前
                hideXyTiny();
                web.bringToFront();
                web.evaluateJavascript("if(window.onWarmDone)window.onWarmDone()", null);
            }
        });
    }

    /** 后台预热:提前加载闲鱼首页,把浏览器环境/登录态/缓存热好,首次查询更快。用户全程看不到。 */
    private void warmupXy() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    String u = xyWeb.getUrl();
                    if (u != null && u.contains("goofish.com")) return;  // 已加载过,不重复
                    // 正常尺寸渲染(保证 SPA 环境建立),但被主界面盖住 —— 用户看不到
                    showXyFull();
                    web.setVisibility(View.VISIBLE);
                    web.bringToFront();
                    backBtn.setVisibility(View.GONE);
                    xyWeb.loadUrl("https://www.goofish.com/");
                } catch (Exception e) {
                    Log.e(TAG, "warmup failed", e);
                }
            }
        });
    }

    private void setupCommon(WebView w, boolean isXy) {
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(true);
        s.setCacheMode(WebSettings.LOAD_NO_CACHE);
        s.setJavaScriptCanOpenWindowsAutomatically(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        if (isXy) {
            // 闲鱼 H5 用真实移动 UA,便于拿到移动站点与正确风控环境
            s.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36");
        } else {
            s.setUserAgentString("Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/122.0.0.0 Mobile Safari/537.36");
            w.setWebChromeClient(new WebChromeClient() {
                @Override
                public boolean onShowFileChooser(WebView view, ValueCallback<Uri[]> callback,
                                                 FileChooserParams params) {
                    if (filePathCallback != null) filePathCallback.onReceiveValue(null);
                    filePathCallback = callback;
                    try {
                        Intent intent = new Intent(Intent.ACTION_GET_CONTENT);
                        intent.setType("image/*");
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        startActivityForResult(Intent.createChooser(intent, "选择背景图片"),
                                FILE_CHOOSER_REQUEST);
                    } catch (Exception e) {
                        filePathCallback.onReceiveValue(null);
                        filePathCallback = null;
                    }
                    return true;
                }
            });
        }
    }

    // ===== 提供给主 WebView 的原生能力 =====
    // 把闲鱼 WebView 缩成 1x1 藏在角落,但保持 VISIBLE —— WebView 不可见(GONE)时
    // Chromium 会暂停页面的定时器与 script 加载,导致 JSONP 回调永不触发。
    private void hideXyTiny() {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) xyWeb.getLayoutParams();
        p.width = 1; p.height = 1; p.leftMargin = 0; p.topMargin = 0;
        xyWeb.setLayoutParams(p);
        xyWeb.setVisibility(View.VISIBLE);   // 关键:保持 VISIBLE
    }
    private void showXyFull() {
        FrameLayout.LayoutParams p = (FrameLayout.LayoutParams) xyWeb.getLayoutParams();
        p.width = ViewGroup.LayoutParams.MATCH_PARENT;
        p.height = ViewGroup.LayoutParams.MATCH_PARENT;
        xyWeb.setLayoutParams(p);
        xyWeb.setVisibility(View.VISIBLE);
    }

    public void openLogin() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                web.setVisibility(View.GONE);
                showXyFull();
                backBtn.setVisibility(View.VISIBLE);
                String u = xyWeb.getUrl();
                if (u == null || !u.contains("goofish.com")) {
                    xyWeb.loadUrl("https://www.goofish.com/");
                }
            }
        });
    }

    /** 打开闲鱼搜索页(带关键词):真正触发一次搜索请求,让闲鱼前端在风控时弹出验证框 */
    public void openVerify(final String keyword) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                web.setVisibility(View.GONE);
                showXyFull();
                backBtn.setVisibility(View.VISIBLE);
                try {
                    String q = java.net.URLEncoder.encode(keyword == null ? "" : keyword.trim(), "UTF-8");
                    if (q.isEmpty()) q = java.net.URLEncoder.encode("手机", "UTF-8");
                    xyWeb.loadUrl("https://www.goofish.com/search?q=" + q);
                } catch (Exception e) {
                    xyWeb.loadUrl("https://www.goofish.com/");
                }
            }
        });
    }

    public void closeLogin() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                hideXyTiny();                 // 不设 GONE,改为 1x1 保持可见
                backBtn.setVisibility(View.GONE);
                web.setVisibility(View.VISIBLE);
                web.bringToFront();
                web.evaluateJavascript("if(window.onXyPage)window.onXyPage()", null);
            }
        });
    }

    /** 是否已登录闲鱼(cookie 里含 unb/tracknick) */
    public String loginStatus() {
        try {
            String ck = CookieManager.getInstance().getCookie("https://www.goofish.com/");
            boolean ok = ck != null && (ck.contains("unb=") || ck.contains("tracknick="));
            JSONObject o = new JSONObject();
            o.put("logged", ok);
            o.put("cookieLen", ck == null ? 0 : ck.length());
            return o.toString();
        } catch (Exception e) {
            return "{\"logged\":false,\"error\":\"" + e.getMessage() + "\"}";
        }
    }

    /** 导出当前闲鱼 WebView 的 cookie,供调试/第三方用 */
    public String exportXyCookie() {
        String ck = CookieManager.getInstance().getCookie("https://www.goofish.com/");
        return ck == null ? "" : ck;
    }

    /** DOM 抓取:后台打开闲鱼搜索页,从已渲染的页面里读取商品卡片(标题+价格)。
     *  闲鱼 WebView 保持正常视口(保证 SPA 渲染出商品),但被主界面完全遮挡,用户全程看不到跳转。 */
    public void domSearch(final String keyword, final String cbName) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                // 后台静默:闲鱼页用全屏尺寸正常渲染,主界面盖在其上(背景不透明,完全遮挡)
                showXyFull();
                web.setVisibility(View.VISIBLE);
                web.bringToFront();
                backBtn.setVisibility(View.GONE);   // 后台抓取不需要返回按钮
                try {
                    String q = java.net.URLEncoder.encode(keyword == null ? "" : keyword.trim(), "UTF-8");
                    if (q.isEmpty()) q = java.net.URLEncoder.encode("手机", "UTF-8");
                    pendingDomCb = cbName;
                    // 总是重新加载:确保上次的 1x1 视口变化后 SPA 完整重渲染,拿到最新真实数据
                    String target = "https://www.goofish.com/search?q=" + q;
                    xyWeb.loadUrl(target);
                } catch (Exception e) {
                    pendingDomCb = null;
                    callbackMain(cbName, "{\"__error\":\"open search failed: " + e.getMessage() + "\"}");
                }
            }
        });
    }

    /**
     * 构造"读屏幕"脚本:在闲鱼搜索页里遍历 DOM,提取每个商品卡片的标题与价格。
     * 不依赖任何私有接口/签名/token —— 只读取页面已经渲染出来的真实文本。
     * 结果经 FomBridge.onSearchResult 回传主界面。
     */
    private String buildDomExtractScript(String cbName) {
        String cb;
        try { cb = JSONObject.quote(cbName); } catch (Exception e) { cb = "\"\""; }
        return "(function(){\n"
                + "var CB=" + cb + ";\n"
                + "function send(o){try{FomBridge.onSearchResult(CB,JSON.stringify(o));}catch(e){}}\n"
                + "function grabOnce(){\n"
                + "  var out=[],seen={};\n"
                + "  var nodes=document.querySelectorAll('a,div,span');\n"
                + "  for(var i=0;i<nodes.length;i++){\n"
                + "    var el=nodes[i];\n"
                + "    var t=(el.innerText||'').trim();\n"
                + "    if(!t||t.length<6||t.length>400)continue;\n"
                + "    // 必须以 ¥ 价格开头或包含明确价格\n"
                + "    var pm=t.match(/[¥￥]\\s*([0-9][0-9,]*(?:\\.[0-9]+)?)/);\n"
                + "    if(!pm)continue;\n"
                + "    var price=parseFloat(pm[1].replace(/,/g,''));\n"
                + "    if(!price||price<10||price>9999999)continue;\n"
                + "    // 标题:取节点内除价格外最长的文本片段;价格与标题同行时把价格及之后剥掉\n"
                + "    var lines=t.split('\\n').map(function(x){return x.trim()}).filter(function(x){return x.length>0});\n"
                + "    var title='';\n"
                + "    for(var j=0;j<lines.length;j++){\n"
                + "      var L=lines[j];\n"
                + "      // 去掉本行里的价格及其后内容(如 \"小米13...¥2,350\")\n"
                + "      var cut=L.search(/[¥￥]/);\n"
                + "      if(cut>=0){var head=L.slice(0,cut).replace(/\\s+/g,' ').trim();if(head.length>title.length)title=head;continue;}\n"
                + "      if(L.length>(title||'').length)title=L;\n"
                + "    }\n"
                + "    // 兜底:整段文本去掉价格后作为标题\n"
                + "    if(title.length<4){var head=t.replace(/[¥￥][0-9,.]+/g,'').replace(/\\s+/g,' ').trim();if(head.length>=4)title=head;}\n"
                + "    // 去掉常见的卖家/的地区尾巴不影响成色判断,这里保留\n"
                + "    if(!title||title.length<4)continue;\n"
                + "    var key=title+'@'+price;\n"
                + "    if(seen[key])continue;seen[key]=1;\n"
                + "    out.push({title:title,price:price});\n"
                + "  }\n"
                + "  return out;\n"
                + "}\n"
                + "// 轮询:页面异步渲染,抓到 >=8 条或累计 ~12 秒就回传\n"
                + "var tries=0,best=[];\n"
                + "var iv=setInterval(function(){\n"
                + "  tries++;\n"
                + "  try{var r=grabOnce();if(r.length>best.length)best=r;}catch(e){}\n"
                + "  if(best.length>=25||tries>=24){clearInterval(iv);\n"
                + "    send({data:best,__dom:true,__tries:tries});\n"
                + "  }\n"
                + "},500);\n"
                + "})();";
    }

    /** 在闲鱼 WebView 上下文发起 mtop 搜索(JSONP),结果回调主 WebView 的 cbName */
    public void webSearch(final String keyword, final String cbName) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                String url = xyWeb.getUrl();
                // 必须先在真实闲鱼页面上下文里(about:blank 无法发合法 JSONP/带 cookie)
                if (url == null || !url.contains("goofish.com")) {
                    callbackMain(cbName, "{\"__error\":\"尚未打开闲鱼页面,请先到设置里点『打开闲鱼·扫码登录』,登录并点返回后再查询\"}");
                    return;
                }
                try {
                    String md5 = readAsset("md5.min.js");
                    String script = buildSearchScript(keyword, cbName);
                    // 合并为一次注入,避免 md5 与脚本两次异步调用的时序竞争
                    xyWeb.evaluateJavascript(md5 + "\n" + script, null);
                } catch (Exception e) {
                    callbackMain(cbName, "{\"__error\":\"inject failed: " + e.getMessage() + "\"}");
                }
            }
        });
    }

    private String buildSearchScript(String keyword, String cbName) {
        String kw;
        try { kw = JSONObject.quote(keyword); } catch (Exception e) { kw = "\"\""; }
        String cb;
        try { cb = JSONObject.quote(cbName); } catch (Exception e) { cb = "\"\""; }
        return "(function(){\n"
                + "var KW=" + kw + ", CB=" + cb + ";\n"
                + "var APPKEY='12574478',API='mtop.taobao.idlemtopsearch.pc.search';\n"
                + "var EP='https://h5api.m.goofish.com/h5/'+API+'/1.0/';\n"
                + "var dataStr=JSON.stringify({pageNumber:1,keyword:KW,fromFilter:false,rowsPerPage:30,sortType:0,filterParams:[]});\n"
                + "function send(err,j){try{FomBridge.onSearchResult(CB, JSON.stringify(j||{__error:err||'empty'}));}catch(e){}}\n"
                + "function qs(t,sign,cb){return 'jsv=2.7.2&appKey='+APPKEY+'&t='+t+'&sign='+sign\n"
                + "  +'&api='+API+'&v=1.0&type=jsonp&dataType=jsonp&callback='+cb+'&data='+encodeURIComponent(dataStr);}\n"
                + "function jsonp(url,name,done){var s=document.createElement('script');var finished=false;\n"
                + "  var timer=setTimeout(function(){if(finished)return;finished=true;done(null,'timeout');clean();},10000);\n"
                + "  window[name]=function(j){if(finished)return;finished=true;done(j,null);clean();};\n"
                + "  function clean(){clearTimeout(timer);try{delete window[name]}catch(e){}if(s.parentNode)s.parentNode.removeChild(s);}\n"
                + "  s.onerror=function(){if(finished)return;finished=true;done(null,'network');clean();};\n"
                + "  try{s.src=url;document.head.appendChild(s);}catch(e){finished=true;done(null,'append:'+e.message);}\n"
                + "}\n"
                + "// 探测页面环境\n"
                + "var ck='';try{ck=document.cookie||'';}catch(e){ck='cookie-blocked:'+e.message;}\n"
                + "var hasTk=/_m_h5_tk=/.test(ck);\n"
                + "var m0=ck.match(/_m_h5_tk=([^;]+)/);var oldToken=m0?m0[1].split('_')[0]:'';\n"
                + "var n1='__fomA'+Date.now();\n"
                + "jsonp(EP+'?'+qs(String(Date.now()),'',n1),n1,function(j1,e1){\n"
                + "  if(e1){send('step1 '+e1+' (登录态:'+(hasTk?'有':'无')+')');return;}\n"
                + "  var r1=(j1&&j1.ret&&j1.ret[0])||'';\n"
                + "  // ★核心修复:第一步空 sign 请求后服务端会下发【全新】_m_h5_tk,必须【此刻重新读取】\n"
                + "  var ck2='';try{ck2=document.cookie||'';}catch(e){}\n"
                + "  var m=ck2.match(/_m_h5_tk=([^;]+)/);\n"
                + "  var token=m?m[1].split('_')[0]:'';\n"
                + "  // 兜底:直接向原生层读 h5api 域的 token(document.cookie 受域限制可能读不到)\n"
                + "  if(!token){try{var ct=FomBridge.getH5Token();if(ct){var mm=ct.match(/_m_h5_tk=([^;]+)/);token=mm?mm[1].split('_')[0]:'';}}catch(e){}}\n"
                + "  if(!token){send('no token (登录态:'+(hasTk?'有':'无')+' 第一步ret:'+r1+')');return;}\n"
                + "  var t=String(Date.now());\n"
                + "  var sign=(typeof md5==='function')?md5(token+'&'+t+'&'+APPKEY+'&'+dataStr):'';\n"
                + "  var n2='__fomB'+Date.now();\n"
                + "  jsonp(EP+'?'+qs(t,sign,n2),n2,function(j2,e2){\n"
                + "    if(e2){send('step2 '+e2);return;}\n"
                + "    // 附带诊断:第一步返回码 + token 是否刷新,便于定位风控\n"
                + "    if(j2&&typeof j2==='object'){j2.__step1ret=r1;j2.__tokenChanged=(oldToken!==token);}\n"
                + "    send(null,j2);\n"
                + "  });\n"
                + "});\n"
                + "})();";
    }

    /** FomBridge 收到结果后,回调主 WebView 的 JS 函数(必须在主线程) */
    private void callbackMain(final String cbName, final String jsonStr) {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                try {
                    // 后台抓取结束:确保主界面始终在前,闲鱼页缩回 1x1 后台,用户全程看不到跳转
                    web.setVisibility(View.VISIBLE);
                    web.bringToFront();
                    hideXyTiny();
                    backBtn.setVisibility(View.GONE);
                    String safeCb = JSONObject.quote(cbName);
                    String js = "(function(){var f=window[" + safeCb + "];if(f)f(" + JSONObject.quote(jsonStr) + ");})()";
                    web.evaluateJavascript(js, null);
                } catch (Exception e) {
                    Log.e(TAG, "callbackMain failed", e);
                }
            }
        });
    }

    private String readAsset(String name) {
        try {
            InputStream is = getAssets().open(name);
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[4096]; int n;
            while ((n = is.read(buf)) > 0) bos.write(buf, 0, n);
            is.close();
            return new String(bos.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    /** 挂在闲鱼 WebView:抓取脚本完成后把 JSON 回传 */
    public class FomBridge {
        @android.webkit.JavascriptInterface
        public void onSearchResult(String cbName, String json) {
            callbackMain(cbName, json);
        }

        /** 直接向原生层读取 h5api.m.goofish.com 域下的 token,避开 document.cookie 的域限制 */
        @android.webkit.JavascriptInterface
        public String getH5Token() {
            try {
                String all = CookieManager.getInstance().getCookie("https://h5api.m.goofish.com/");
                return all == null ? "" : all;
            } catch (Exception e) {
                return "";
            }
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == FILE_CHOOSER_REQUEST && filePathCallback != null) {
            Uri[] results = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                results = new Uri[]{data.getData()};
            }
            filePathCallback.onReceiveValue(results);
            filePathCallback = null;
        }
    }

    @Override
    public void onBackPressed() {
        // 只有登录页全屏打开(返回按钮可见)时,返回键才退回主界面
        if (backBtn.getVisibility() == View.VISIBLE) { closeLogin(); return; }
        super.onBackPressed();
    }
}

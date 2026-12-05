// Find Out More V1.0.A —— Windows 桌面版主进程
// 架构与安卓版一一对应:
//   安卓: 主 WebView(index.html) + 后台闲鱼 WebView(read DOM) + @JavascriptInterface 桥
//   Windows: 主 BrowserWindow(index.html) + 后台 BrowserWindow(read DOM) + contextBridge IPC 桥
const { app, BrowserWindow, ipcMain, session, shell } = require('electron');
const path = require('path');
const fs = require('fs');
const http = require('http');
const https = require('https');

// ===== OTA:版本信息 & 下载目录 =====
const PKG = require('./package.json');
// PC 版本码:从 V1.2.0 起与手机版本序列独立。PC 改用独立序列,以 200 为起点,
// 每次 PC 发版在此基础递增;与手机的 versionCode(118 等)不再同步。
const APP_VERSION_CODE = 200;
let lastDownloadFile = null;    // 最近一次下载的 zip 完整路径,供 installApk 打开所在目录
function downloadsDir() {
  try { return app.getPath('downloads'); } catch (e) { return path.join(app.getPath('home'), 'Downloads'); }
}

const DOM_EXTRACT = fs.readFileSync(path.join(__dirname, 'dom-extract.js'), 'utf8');
const UA = 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36';

let mainWin = null;      // 主界面窗口
let xyWin = null;        // 后台闲鱼窗口(登录/抓取用,可被带到前台完成登录/验证)
let pendingCb = null;    // 当前 domSearch 的回调名
let warmDone = false;
let warmNotified = false;

function createMainWindow() {
  mainWin = new BrowserWindow({
    width: 480, height: 860,
    minWidth: 380, minHeight: 620,
    title: 'Find Out More',
    icon: path.join(__dirname, 'build', 'icon.ico'),
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      webSecurity: false
    }
  });
  mainWin.setMenuBarVisibility(false);
  mainWin.loadFile(path.join(__dirname, 'assets', 'index.html'));
  mainWin.on('closed', () => { mainWin = null; });
}

function createXyWindow() {
  xyWin = new BrowserWindow({
    width: 1180, height: 860,
    show: false,
    title: '闲鱼 · Find Out More',
    webPreferences: {
      contextIsolation: true,
      nodeIntegration: false
    }
  });
  xyWin.setMenuBarVisibility(false);
  // 与安卓一致:所有窗口共享默认 session,登录态(Cookie)在登录窗口与主窗口间互通
  xyWin.webContents.setUserAgent(UA);

  xyWin.webContents.on('did-finish-load', () => {
    const url = xyWin.webContents.getURL() || '';
    notifyMain('onXyPage');
    if (url.indexOf('goofish.com') >= 0 && !warmNotified) markWarmDone();

    if (pendingCb && url.indexOf('goofish.com') >= 0 && url.indexOf('/search') >= 0) {
      const cb = pendingCb;
      pendingCb = null;
      // 等 SPA 异步渲染商品(与安卓 1200ms 延迟一致)
      setTimeout(() => runDomExtract(cb), 1200);
    }
  });

  xyWin.on('closed', () => { xyWin = null; });
}

async function runDomExtract(cb) {
  try {
    const result = await xyWin.webContents.executeJavaScript(DOM_EXTRACT, true);
    callbackMain(cb, JSON.stringify(result));
  } catch (e) {
    callbackMain(cb, JSON.stringify({ __error: 'inject failed: ' + (e && e.message || e) }));
  }
  // 抓取结束:把闲鱼窗口重新隐藏,主界面回到前台(用户全程看不到跳转)
  hideXy();
}

function callbackMain(cbName, jsonStr) {
  if (!mainWin || mainWin.isDestroyed()) return;
  const js = '(function(){var f=window[' + JSON.stringify(cbName) + '];if(f)f(' + JSON.stringify(jsonStr) + ');})()';
  mainWin.webContents.executeJavaScript(js).catch(() => {});
}

function notifyMain(fn) {
  if (mainWin && !mainWin.isDestroyed()) {
    mainWin.webContents.executeJavaScript('if(window.' + fn + ')window.' + fn + '()').catch(() => {});
  }
}

function markWarmDone() {
  if (warmNotified) return;
  warmNotified = true;
  warmDone = true;
  hideXy();
  notifyMain('onWarmDone');
}

function showXy() {
  if (!xyWin) return;
  xyWin.show();
  xyWin.focus();
}
function hideXy() {
  if (!xyWin) return;
  // 隐藏而非销毁,保留登录态与渲染环境
  xyWin.hide();
  if (mainWin && !mainWin.isDestroyed()) mainWin.focus();
}

// ===== IPC:对齐安卓 ApiBridge =====
ipcMain.on('native:loginStatus', (e) => {
  try {
    session.defaultSession.cookies.get({ url: 'https://www.goofish.com/' }).then((cks) => {
      const ck = cks.map(c => c.name + '=' + c.value).join('; ');
      const ok = ck.indexOf('unb=') >= 0 || ck.indexOf('tracknick=') >= 0;
      e.returnValue = JSON.stringify({ logged: ok, cookieLen: ck.length });
    }).catch(() => { e.returnValue = '{"logged":false}'; });
  } catch (err) {
    e.returnValue = '{"logged":false}';
  }
});

ipcMain.on('native:exportCookie', (e) => {
  session.defaultSession.cookies.get({ url: 'https://www.goofish.com/' }).then((cks) => {
    e.returnValue = cks.map(c => c.name + '=' + c.value).join('; ');
  }).catch(() => { e.returnValue = ''; });
});

ipcMain.on('native:isWarmDone', (e) => { e.returnValue = warmDone; });

ipcMain.on('native:openLogin', () => {
  if (!xyWin) return;
  showXy();
  const url = xyWin.webContents.getURL() || '';
  if (!url || url === 'about:blank' || url.indexOf('goofish.com') < 0) {
    xyWin.loadURL('https://www.goofish.com/');
  }
});

ipcMain.on('native:openVerify', (event, keyword) => {
  if (!xyWin) return;
  let q = '';
  try { q = encodeURIComponent(String(keyword || '').trim()); } catch (err) {}
  if (!q) q = encodeURIComponent('手机');
  showXy();
  xyWin.loadURL('https://www.goofish.com/search?q=' + q);
});

ipcMain.on('native:closeLogin', () => { hideXy(); });

ipcMain.on('native:domSearch', (event, keyword, cbName) => {
  if (!xyWin) { callbackMain(cbName, JSON.stringify({ __error: 'browser not ready' })); return; }
  showXyFullHidden();
  let q = '';
  try { q = encodeURIComponent(String(keyword || '').trim()); } catch (err) {}
  if (!q) q = encodeURIComponent('手机');
  pendingCb = cbName;
  xyWin.loadURL('https://www.goofish.com/search?q=' + q);
});

// DOM 抓取时:窗口用正常尺寸渲染(保证 SPA 出商品),但立刻隐藏,用户看不到
function showXyFullHidden() {
  if (!xyWin) return;
  xyWin.setSize(1180, 860);
  xyWin.hide();
  if (mainWin && !mainWin.isDestroyed()) mainWin.focus();
}

// 通用 HTTP:对齐安卓 ApiBridge.http(url,method,headersJson,body) -> {status,body,headers}
// 异步返回(ipcRenderer.invoke);前端 otaCheck/httpGet 均已兼容 Promise 与同步两种返回
ipcMain.handle('native:http', async (event, url, method, headersJson, body) => {
  return new Promise((resolve) => {
    try {
      const u = new URL(url);
      const mod = u.protocol === 'https:' ? https : http;
      const opts = {
        method: method ? String(method).toUpperCase() : 'GET',
        headers: {},
        timeout: 20000
      };
      if (headersJson) {
        try {
          const hs = JSON.parse(headersJson);
          Object.keys(hs).forEach(k => { opts.headers[k] = hs[k]; });
        } catch (e) {}
      }
      const req = mod.request(u, opts, (res) => {
        const chunks = [];
        res.on('data', d => chunks.push(d));
        res.on('end', () => {
          const respHeaders = {};
          Object.keys(res.headers).forEach(k => {
            const v = res.headers[k];
            respHeaders[k] = Array.isArray(v) ? v.join('; ') : String(v);
          });
          resolve({ status: res.statusCode || 0, body: Buffer.concat(chunks).toString('utf8'), headers: respHeaders });
        });
      });
      req.on('timeout', () => req.destroy(new Error('timeout')));
      req.on('error', (err) => resolve({ status: 0, body: '', error: String(err && err.message || err), headers: {} }));
      if (body && opts.method !== 'GET') req.write(body);
      req.end();
    } catch (err) {
      resolve({ status: 0, body: '', error: String(err && err.message || err), headers: {} });
    }
  });
});

// ===== OTA 桥:对齐安卓 ApiBridge =====
// 当前版本信息(同步返回 JSON 字符串)
ipcMain.on('native:appVersion', (e) => {
  const name = (PKG.productName || '').replace(/^Find Out More\s*/i, '') || (PKG.version || '');
  e.returnValue = JSON.stringify({ code: APP_VERSION_CODE, name: name });
});

// 回调渲染进程的 OTA 回调(与安卓 emit 等价)
function otaCallback(cbName, obj) {
  if (!mainWin || mainWin.isDestroyed() || !cbName) return;
  const js = '(function(){try{var f=window[' + JSON.stringify(cbName) + '];if(f)f(' + JSON.stringify(JSON.stringify(obj)) + ');}catch(e){}})()';
  mainWin.webContents.executeJavaScript(js).catch(() => {});
}

// 下载更新包(zip)到下载目录;回调 {phase:'progress',pct} / {phase:'done',file,size} / {phase:'error',msg}
ipcMain.on('native:downloadApk', (event, url, cbName) => {
  (async () => {
    let received = 0, total = 0, lastPct = -1, lastEmit = 0;
    try {
      const u = new URL(url);
      const mod = u.protocol === 'https:' ? https : http;
      // 从 URL 推断文件名,兜底为带时间戳的 zip
      let fileName = path.basename(u.pathname) || '';
      if (!fileName || !/\.zip$/i.test(fileName)) fileName = 'Find-Out-More-update-' + Date.now() + '.zip';
      const dest = path.join(downloadsDir(), fileName);
      const tmp = dest + '.part';
      const file = fs.createWriteStream(tmp);
      await new Promise((resolve, reject) => {
        const req = mod.get(url, { timeout: 30000 }, (res) => {
          if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
            // 处理重定向
            res.resume();
            const mod2 = res.headers.location.startsWith('https:') ? https : http;
            const req2 = mod2.get(res.headers.location, { timeout: 30000 }, (res2) => pipe(res2));
            req2.on('timeout', () => req2.destroy(new Error('timeout')));
            req2.on('error', reject);
            return;
          }
          if (res.statusCode < 200 || res.statusCode >= 300) { res.resume(); reject(new Error('HTTP ' + res.statusCode)); return; }
          pipe(res);
        });
        function pipe(res) {
          total = Number(res.headers['content-length']) || 0;
          res.on('data', (d) => {
            received += d.length;
            const pct = total > 0 ? Math.min(100, Math.floor(received * 100 / total)) : -1;
            const now = Date.now();
            if (pct >= 0 && pct !== lastPct && now - lastEmit >= 120) {
              lastPct = pct; lastEmit = now;
              otaCallback(cbName, { phase: 'progress', pct: pct, received: received, total: total });
            }
          });
          res.pipe(file);
          res.on('end', resolve);
          res.on('error', reject);
        }
        req.on('timeout', () => req.destroy(new Error('timeout')));
        req.on('error', reject);
      });
      await new Promise((resolve, reject) => { file.end(resolve); file.on('error', reject); });
      fs.renameSync(tmp, dest);
      lastDownloadFile = dest;
      otaCallback(cbName, { phase: 'done', file: dest, size: fs.statSync(dest).size });
    } catch (err) {
      // 清理未完成的临时文件
      try { const d = path.join(downloadsDir(), path.basename(new URL(url).pathname) || 'x'); if (fs.existsSync(d + '.part')) fs.unlinkSync(d + '.part'); } catch (e) {}
      otaCallback(cbName, { phase: 'error', msg: String(err && err.message || err) });
    }
  })();
});

// 半自动安装:打开下载目录并选中刚下载的 zip,用户手动解压覆盖
ipcMain.on('native:installApk', () => {
  try {
    if (lastDownloadFile && fs.existsSync(lastDownloadFile)) {
      shell.showItemInFolder(lastDownloadFile);
    } else {
      shell.openPath(downloadsDir());
    }
  } catch (e) {
    try { shell.openPath(downloadsDir()); } catch (e2) {}
  }
});

// ===== 生命周期 =====
app.whenReady().then(() => {
  createMainWindow();
  createXyWindow();
  // 后台预热:启动即加载闲鱼首页,与开屏并行,首次查询更快(与安卓一致)
  setTimeout(() => {
    if (xyWin && !xyWin.webContents.isLoading()) {
      const url = xyWin.webContents.getURL() || '';
      if (!url || url === 'about:blank') xyWin.loadURL('https://www.goofish.com/');
    }
  }, 150);
  // 兜底:12 秒后无论如何结束预热等待,绝不挡在开屏
  setTimeout(() => { markWarmDone(); }, 12000);
});

app.on('window-all-closed', () => {
  if (process.platform !== 'darwin') app.quit();
});

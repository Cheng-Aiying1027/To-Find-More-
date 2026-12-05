// 预加载脚本:向渲染进程暴露与安卓 WebView 完全一致的 NativeHttp 桥接口。
// 安卓端由 MainActivity.ApiBridge(@JavascriptInterface)提供,这里用 Electron IPC 等价实现。
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('NativeHttp', {
  // 同步返回 JSON 字符串 —— 对齐 Android @JavascriptInterface String 返回值
  loginStatus: () => ipcRenderer.sendSync('native:loginStatus'),
  exportCookie: () => ipcRenderer.sendSync('native:exportCookie'),
  isWarmDone: () => ipcRenderer.sendSync('native:isWarmDone'),
  version: () => '1.0.A',
  // OTA:当前版本信息(同步返回 JSON 字符串,对齐安卓 appVersion)
  appVersion: () => ipcRenderer.sendSync('native:appVersion'),

  // 无返回值命令
  openLogin: () => ipcRenderer.send('native:openLogin'),
  openVerify: (keyword) => ipcRenderer.send('native:openVerify', keyword),
  closeLogin: () => ipcRenderer.send('native:closeLogin'),

  // 异步桥(http 走 Promise,前端已做兼容;domSearch 走回调)
  http: (url, method, headersJson, body) => ipcRenderer.invoke('native:http', url, method, headersJson, body),
  // OTA:下载更新包(zip),主进程通过 cbName 回调进度;完成后 installApk 打开下载目录
  downloadApk: (url, cbName) => ipcRenderer.send('native:downloadApk', url, cbName),
  installApk: () => ipcRenderer.send('native:installApk'),
  domSearch: (keyword, cbName) => ipcRenderer.send('native:domSearch', keyword, cbName),
  webSearch: (keyword, cbName) => ipcRenderer.send('native:domSearch', keyword, cbName)
});

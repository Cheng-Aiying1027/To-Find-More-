# Find Out More

> 二手商品行情实时查询工具 —— 输入商品名，一次看清「全新价」与「闲鱼在售挂牌价」。

支持 **Android** 与 **Windows** 双端，内置在线更新（OTA），数据全部来自公开页面实时抓取。**抓不到就如实报错，绝不编造任何价格。**

---

## ✨ 功能特性

- **双价对比**：同时返回电商全新价与闲鱼二手挂牌价的统计结果
- **价格统计**：最低价 / 最高价 / 中位数 / 平均值，并按成色分档（全新未拆、99 新、95 新、有明显使用痕迹）
- **异常剔除**：自动过滤引流帖、缺配件、价格偏离中位数 40%～3 倍的异常样本
- **数据安全**：抓不到就明确报错并给出重试建议，不虚构、不兜底假数据
- **多数据源**：支持三种数据来源切换，并提供 App 内登录入口
- **后台静默抓取**：启动即预热页面，查询全程后台执行，不打断当前操作
- **丰富设置**：数据源与登录 / 外观（主题壁纸）/ 软件更新 / 免责声明 四个选项卡
- **交互细节**：搜索推荐、历史记录、液态玻璃风格 UI、非线性开屏动画
- **在线更新**：正式版 / 体验版双渠道 OTA，可随时双向切换

---

## 🏗️ 项目结构

| 目录 | 说明 |
|------|------|
| `price-radar-apk/` | Android 工程（Java + WebView，Gradle 构建） |
| `find-out-more-desktop/` | Windows 桌面版（Electron） |
| `fom-shared/` | 双端共用的前端页面 `index.html` |
| `ota-source/` | OTA 在线更新源站点（版本清单 + 安装包） |
| 根目录 `.md` / `.txt` | 更新日志、OTA 配置说明等文档 |

---

## 🛠️ 技术栈

- **Android**：Java、WebView、`@JavascriptInterface` 原生桥、Gradle（minSdk 24 / targetSdk 35）
- **Windows**：Electron 33、Node.js、preload IPC，绿色 zip 版免安装
- **前端**：原生 HTML / CSS / JavaScript，MD5 签名
- **更新**：自建 OTA 源，正式版 / 体验版双渠道

核心链路：前端通过原生 HTTP 桥发起请求 → 后台 WebView 读取闲鱼搜索页 DOM → JS Bridge 回调主线程 → 前端做统计与展示。安卓端与 PC 端共用同一套前端与版本比对逻辑。

---

## 🚀 本地构建

**Android**
```bash
cd price-radar-apk
./gradlew assembleRelease
```
产物位于 `app/build/outputs/apk/release/`。（签名密钥 `fom-release.jks` 不随仓库分发，需自行配置。）

**Windows**
```bash
cd find-out-more-desktop
npm install
npm start          # 本地运行
npm run dist       # 打包 Windows x64 绿色版
```

---

## 🔄 版本与更新

- **版本序列相互独立**：手机版沿用 `1.2.0` → `1.2.1`…（versionCode 118+）；电脑版从 `V1.0.A` 起独立递增（versionCode 200+），两者更新源完全分开。
- **Android**：检测到新版本后自动下载并调用系统安装器安装（需允许安装未知应用）。
- **Windows**：采用半自动方式 —— 下载新版 zip 到「下载」文件夹并打开，手动解压覆盖旧目录即可（覆盖前请先退出程序）。

> ⚠️ OTA 源地址含访问凭据（`sharecode`），已内嵌在应用中，用户无需输入。公开仓库不包含真实凭据，请以应用内配置为准。

---

## 📄 免责声明

本工具仅用于个人学习与行情参考，所有数据来自第三方公开页面，不构成任何交易建议。使用时请遵守相关平台的服务条款与Robots 协议，因使用本工具产生的任何后果由使用者自行承担。

---

## 👤 作者

程艾影

---

<!--
仓库简介（复制到你 GitHub 仓库的 Description 栏）：
Find Out More —— 输入商品名，一次看清全新价与闲鱼二手挂牌价。支持 Android/Windows 双端，内置正式版/体验版双渠道在线更新，抓不到就如实报错，绝不编造价格。
-->

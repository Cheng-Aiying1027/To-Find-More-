# Find Out More · 在线更新（OTA）配置说明

从 **v1.1.C** 起 App 内置在线更新；**v1.1.D** 起官方源内嵌进 App，用户无需填任何地址；从 **v1.1.G** 起支持**双渠道更新**（正式版 / 体验版）；从 **V1.2.0** 起 Windows 桌面版也支持在线更新（半自动）。

> **版本序列已分离**：从 **PC v1.0.A** 起，电脑版与手机版版本号**不再同步**，各自独立演进。手机版沿用 `1.2.0` → `1.2.1`… 序列（versionCode 118、119…）；电脑版改为 `1.0.A` → `1.0.B`… 序列，versionCode 以 **200** 为起点独立递增。两者更新源完全独立。

## 桌面版（Windows）更新说明

Windows 版是 **zip 绿色版、无系统安装器**，所以 OTA 采用**半自动**方式：检查到新版本 → 下载新版 zip 到「下载」文件夹 → 自动打开该文件夹 → **你手动解压并覆盖旧目录**即可完成更新（覆盖时程序需先退出）。安卓版仍是全自动调用系统安装器，两者更新源相互独立。

桌面版专用更新源（写死在 PC 前端，路径为站点 `desktop/` 子目录）：

```
正式版：https://a9e0e33f684d2fb76.app.workbuddy.host/desktop/version.json?sharecode=PVFSORAIUB
体验版：https://a9e0e33f684d2fb76.app.workbuddy.host/desktop/version-beta.json?sharecode=PVFSORAIUB
```

桌面版与安卓版共用同一套前端与版本比对逻辑，但**版本码各管各的**：桌面版当前为 **v1.0.A / code 200**（独立序列起点），手机版为 1.2.0 / code 118。桌面版发版时，把 Windows zip 放进 `ota-source/desktop/`，更新该目录两个 json 的 versionCode（在 200 基础上递增）/ versionName / apkUrl / changelog，**无需改动手机版任何版本号**。

## 零、已内嵌的双渠道更新源（用户无需操作）

App「设置 → 软件更新」内有「**正式版 / 体验版**」两个二级选项，各自独立检查与更新。打开 App 时默认选中**本机所属渠道**（版本号含 `beta` 即为体验版，否则正式版）。每天启动静默检查一次，也可手动点「检查更新」。**用户不需要输入任何东西**。

两条内置源（供维护者参考，已写死在 App 里）：

```
正式版：https://a9e0e33f684d2fb76.app.workbuddy.host/version.json?sharecode=PVFSORAIUB
体验版：https://a9e0e33f684d2fb76.app.workbuddy.host/version-beta.json?sharecode=PVFSORAIUB
```

> ⚠️ 末尾的 `?sharecode=PVFSORAIUB` 是访问凭据，**必须完整保留**，缺了会返回 403。

**当前线上版本**：正式版 **V1.2.0（versionCode 118）**、体验版 **V1.2.0-beta.2（versionCode 118）**——两渠道 code 已对齐。

从 **V1.2.0** 起，跨渠道切换做了专门优化：**体验版用户可随时一键切回最新正式版**（反之亦然）。

- 装的是 **体验版（beta.1 或更早）**：切到「正式版」检查会显示"发现正式版 V1.2.0［切换渠道］"，点「切换到正式版」即可下载安装，无需先卸载。
- 装的是 **正式版 V1.2.0**：切到「体验版」检查会显示"发现体验版 V1.2.0-beta.2［切换渠道］"，可直接切换过去。
- 同渠道内仍按 versionCode 判断更新；跨渠道只看版本名是否不同，不受 code 大小限制。

## 一、发版工作流（重要）

每次出新版本时，你（用户）告诉我**这个版本是正式版还是体验版**，我按下面规则处理：

| 你告诉我 | 我的操作 |
|----------|----------|
| 正式版 | 版本号用正常名字（如 `1.2.1`），把 APK 放到站点目录，更新 **version.json** 的 versionCode / versionName / apkUrl / changelog |
| 体验版 | 版本号加 `-beta` 后缀（如 `1.2.1-beta.1`），把 APK 放到站点目录，更新 **version-beta.json**，并把该体验版 versionName 保持含 `beta` |

**关键规则**：

1. **两渠道 versionCode 保持对齐**：每一次发版，正式版和体验版的 **versionCode 用同一个数字**（如这次都是 118）。这样两个渠道的包能互相覆盖安装——Android 只允许装 code ≥ 当前版本的包，若两渠道 code 不一致，用户从高 code 渠道就切不回低 code 渠道了。
2. **versionName 决定渠道归属**：名字含 `beta`（大小写不敏感）→ 体验版；否则 → 正式版。App 装好后据此默认选中对应渠道。
3. **同渠道按 code 比对**：正式版用户只看 version.json，体验版用户只看 version-beta.json；目标 code 比本机大才提示更新。
4. **跨渠道按版本名比对**：切到另一渠道时，只要目标版本名与本机不同，就提示"切换到 XX 版"，不受 code 大小限制，可双向随时切换。
5. **每次发版顺带更新另一渠道**：为保证对齐，更新某一渠道时，把另一渠道的 versionCode 也提到相同数字（versionName / apkUrl / changelog 按需更新），避免 code 错位导致切不回去。

## 二、version.json 格式（两个文件同格式）

正式版文件名 `version.json`，体验版文件名 `version-beta.json`，字段相同：

```json
{
  "versionCode": 116,
  "versionName": "1.1.G",
  "apkUrl": "https://a9e0e33f684d2fb76.app.workbuddy.host/fom-v1.1.G.apk?sharecode=PVFSORAIUB",
  "changelog": "本次更新说明，\n 可换行",
  "force": false,
  "minVersionCode": 0
}
```

| 字段 | 必填 | 说明 |
|------|------|------|
| `versionCode` | ✅ | 整数，必须**大于**该渠道用户当前版本才提示更新。 |
| `versionName` | ✅ | 展示版本名；含 `beta` 表示这是体验版。 |
| `apkUrl` | ✅ | 新 APK 直链（带 sharecode）。 |
| `changelog` | 建议 | 更新说明，`\n` 换行。 |
| `force` | 否 | `true` 弹强制更新弹窗；默认 `false`。 |
| `minVersionCode` | 否 | 低于此版本必须更新；默认 `0`。 |

> ⚠️ apkUrl 里的文件名建议用纯英文数字（如 `fom-v1.2.0-beta1.apk`），避免中文/空格导致个别机型下载失败。

## 三、站点文件

托管目录：`/workspace/ota-source/`

- `version.json` —— 正式版源
- `version-beta.json` —— 体验版源
- `*.apk` —— 各版本安装包（直链）
- `index.html` —— 说明页（展示两条源当前版本）

改完文件后重新发布即可，链接不变。

## 四、常见问题

- **提示"无法连接更新源"**：网络问题或访问凭据缺失。确认 URL 末尾带 `?sharecode=PVFSORAIUB`。
- **提示"内容不是合法 JSON"**：地址指向了网页而非 JSON 文件，或 JSON 格式有误。
- **下载后没自动安装**：Android 8+ 需开启「允许安装未知应用」，App 会自动引导到设置页，开启后回 App 再点一次「立即更新」。
- **切到体验版没提示更新**：体验版源的 versionCode 不大于本机，或暂无独立体验版包——属正常。

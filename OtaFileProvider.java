package com.priceradar.app;

import android.content.ContentProvider;
import android.content.ContentValues;
import android.database.Cursor;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import android.util.Log;

import java.io.File;
import java.io.FileNotFoundException;

/**
 * OTA 专用 FileProvider:只暴露 cacheDir/ota/ 下 fileName 白名单里的 APK 文件给系统安装器。
 * 自建而非 androidx.core.content.FileProvider —— 工程零依赖,避免引入 support 库。
 */
public class OtaFileProvider extends ContentProvider {
    private static final String TAG = "FOM-OTA";
    public static final String FILE_NAME = "fom-update.apk";

    @Override public boolean onCreate() { return true; }

    /** 供安装方使用的 content Uri */
    public static Uri apkUri(String authority) {
        return Uri.parse("content://" + authority + "/apk/" + FILE_NAME);
    }

    @Override
    public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        // 路径白名单:只允许 /apk/fom-update.apk,拒绝一切穿越
        String path = uri.getPath();
        if (path == null || !path.equals("/apk/" + FILE_NAME)) {
            throw new FileNotFoundException("forbidden path: " + path);
        }
        File f = new File(getContext().getCacheDir(), "ota/" + FILE_NAME);
        if (!f.exists()) throw new FileNotFoundException("apk not downloaded yet");
        int m = ParcelFileDescriptor.MODE_READ_ONLY;
        try {
            return ParcelFileDescriptor.open(f, m);
        } catch (Exception e) {
            Log.e(TAG, "openFile failed", e);
            throw new FileNotFoundException(e.getMessage());
        }
    }

    @Override public String getType(Uri uri) { return "application/vnd.android.package-archive"; }
    @Override public Cursor query(Uri uri, String[] p, String s, String[] a, String o) { return null; }
    @Override public Uri insert(Uri uri, ContentValues v) { return null; }
    @Override public int update(Uri uri, ContentValues v, String s, String[] a) { return 0; }
    @Override public int delete(Uri uri, String s, String[] a) { return 0; }
}

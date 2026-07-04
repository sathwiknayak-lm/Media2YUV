package com.example.h264decoderapp;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;

import androidx.core.app.ActivityCompat;
import androidx.core.content.ContextCompat;

/**
 * Storage permission handling. Writing/reading the app-specific external
 * directory (getExternalFilesDir) never requires runtime permissions on
 * Android 10+ (API 29+) because it is exempt from scoped storage. These
 * checks only matter on Android 9 (API 28) and below.
 */
public class PermissionUtils {

    public static final int STORAGE_PERMISSION_REQUEST_CODE = 1001;

    private PermissionUtils() {
    }

    public static boolean isStoragePermissionRequired() {
        return Build.VERSION.SDK_INT <= Build.VERSION_CODES.P; // API 28
    }

    public static boolean hasStoragePermission(Activity activity) {
        if (!isStoragePermissionRequired()) return true;
        return ContextCompat.checkSelfPermission(activity, Manifest.permission.WRITE_EXTERNAL_STORAGE)
                == PackageManager.PERMISSION_GRANTED;
    }

    public static void requestStoragePermission(Activity activity) {
        ActivityCompat.requestPermissions(
                activity,
                new String[]{Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE},
                STORAGE_PERMISSION_REQUEST_CODE
        );
    }
}
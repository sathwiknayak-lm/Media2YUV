package com.example.h264decoderapp;

import android.content.Context;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;

/**
 * Handles all file/path concerns for the app-specific external "video" directory:
 * /storage/emulated/0/Android/data/com.example.h264decoderapp/files/video/
 */
public class StorageHelper {

    private static final String VIDEO_SUBDIR = "video";
    private static final String[] VIDEO_EXTENSIONS = {".mp4", ".h264", ".264", ".avc"};

    private StorageHelper() {
    }

    public static File getVideoDir(Context context) {
        File dir = context.getExternalFilesDir(VIDEO_SUBDIR);
        if (dir != null && !dir.exists()) {
            dir.mkdirs();
        }
        return dir;
    }

    public static List<File> listVideoFiles(Context context) {
        List<File> result = new ArrayList<>();
        File dir = getVideoDir(context);
        if (dir == null) return result;

        File[] files = dir.listFiles((d, name) -> {
            String lower = name.toLowerCase();
            for (String ext : VIDEO_EXTENSIONS) {
                if (lower.endsWith(ext)) return true;
            }
            return false;
        });

        if (files != null) {
            result.addAll(Arrays.asList(files));
            result.sort(Comparator.comparing(File::getName));
        }
        return result;
    }

    /**
     * Creates a fresh output folder for one decode session, named after the video
     * (e.g. "myclip" -> myclip/, or myclip_2/, myclip_3/, ... if it already exists),
     * so each session's per-frame YUV dumps land in their own directory.
     */
    public static synchronized File getNextOutputDirForVideo(Context context, File videoFile) {
        File videoDir = getVideoDir(context);
        String baseName = stripExtension(videoFile.getName());

        File candidate = new File(videoDir, baseName);
        int suffix = 1;
        while (candidate.exists()) {
            suffix++;
            candidate = new File(videoDir, baseName + "_" + suffix);
        }

        candidate.mkdirs();
        return candidate;
    }

    private static String stripExtension(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }
}
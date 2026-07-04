package com.example.h264decoderapp;

import android.os.Bundle;
import android.util.Log;
import android.widget.ArrayAdapter;
import android.widget.Button;
import android.widget.ListView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

public class MainActivity extends AppCompatActivity implements H264Decoder.DecodeListener {

    private static final String TAG = "H264App";

    private TextView statusText;
    private ListView videoListView;
    private ArrayAdapter<String> videoAdapter;

    private List<File> videoFiles = new ArrayList<>();
    private File selectedVideo;
    private H264Decoder decoder;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        statusText = findViewById(R.id.statusText);
        videoListView = findViewById(R.id.videoListView);
        Button refreshButton = findViewById(R.id.refreshButton);
        Button startButton = findViewById(R.id.startButton);
        Button stopButton = findViewById(R.id.stopButton);

        videoAdapter = new ArrayAdapter<>(this, android.R.layout.simple_list_item_single_choice);
        videoListView.setAdapter(videoAdapter);
        videoListView.setOnItemClickListener((parent, view, position, id) -> {
            selectedVideo = videoFiles.get(position);
            statusText.setText("Selected: " + selectedVideo.getName());
        });

        refreshButton.setOnClickListener(v -> refreshVideoList());
        startButton.setOnClickListener(v -> onStartClicked());
        stopButton.setOnClickListener(v -> {
            if (decoder != null) decoder.stop();
        });

        if (PermissionUtils.hasStoragePermission(this)) {
            refreshVideoList();
        } else {
            PermissionUtils.requestStoragePermission(this);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == PermissionUtils.STORAGE_PERMISSION_REQUEST_CODE) {
            if (PermissionUtils.hasStoragePermission(this)) {
                refreshVideoList();
            } else {
                statusText.setText("Storage permission denied. Cannot access video folder.");
            }
        }
    }

    private void refreshVideoList() {
        videoFiles = StorageHelper.listVideoFiles(this);
        videoAdapter.clear();
        for (File f : videoFiles) {
            videoAdapter.add(f.getName());
        }
        videoAdapter.notifyDataSetChanged();

        File dir = StorageHelper.getVideoDir(this);
        if (videoFiles.isEmpty()) {
            statusText.setText("No videos found. Copy a video into:\n" + dir);
        } else {
            statusText.setText("Video folder:\n" + dir);
        }
    }

    private void onStartClicked() {
        if (selectedVideo == null) {
            Toast.makeText(this, "Select a video first", Toast.LENGTH_SHORT).show();
            return;
        }
        if (!PermissionUtils.hasStoragePermission(this)) {
            PermissionUtils.requestStoragePermission(this);
            return;
        }

        File outputDir = StorageHelper.getNextOutputDirForVideo(this, selectedVideo);
        statusText.setText("Decoding " + selectedVideo.getName() + " ...");

        decoder = new H264Decoder(selectedVideo, outputDir, this);
        new Thread(() -> decoder.startDecode()).start();
    }

    @Override
    public void onProgress(String message) {
        runOnUiThread(() -> statusText.setText(message));
    }

    @Override
    public void onComplete(File outputDir, int frameCount, long totalTimeMs) {
        runOnUiThread(() -> {
            String msg = "Decode done. " + frameCount + " frame(s) dumped in:\n" + outputDir.getAbsolutePath()
                    + "\nTime: " + totalTimeMs + " ms";
            statusText.setText(msg);
            Log.d(TAG, msg);
        });
    }

    @Override
    public void onError(String message) {
        runOnUiThread(() -> {
            statusText.setText(message);
            Log.e(TAG, message);
        });
    }
}
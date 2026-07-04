package com.example.h264decoderapp;

import android.media.MediaCodec;
import android.media.MediaExtractor;
import android.media.MediaFormat;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.util.List;
import java.util.Locale;

/**
 * Decodes a single video file exactly once, dumping each decoded frame as its
 * own file (frame_00001.yuv, frame_00002.yuv, ...) into outputDir.
 *
 * Supports two input kinds:
 *  - Container files (.mp4, ...): parsed with MediaExtractor.
 *  - Raw Annex-B elementary streams (.h264/.264/.avc, no container): NAL units
 *    are split out by AnnexBParser and fed to MediaCodec directly.
 */
public class H264Decoder {

    private static final String TAG = "H264Decoder";
    private static final String CODEC_NAME = "OMX.google.h264.decoder";

    // Raw Annex-B streams carry no header, so the real frame size isn't known until
    // the decoder parses the in-band SPS; it reports it via INFO_OUTPUT_FORMAT_CHANGED.
    private static final int RAW_STREAM_PLACEHOLDER_WIDTH = 1920;
    private static final int RAW_STREAM_PLACEHOLDER_HEIGHT = 1080;
    private static final long RAW_STREAM_FRAME_DURATION_US = 33_333L; // synthetic ~30fps timestamps

    public interface DecodeListener {
        void onProgress(String message);

        void onComplete(File outputDir, int frameCount, long totalTimeMs);

        void onError(String message);
    }

    private interface InputSource {
        /** Reads the next sample into buffer at position 0. Returns sample size, or -1 at end of stream. */
        int readSample(ByteBuffer buffer);

        long getSampleTimeUs();

        void release();
    }

    private final File inputFile;
    private final File outputDir;
    private final DecodeListener listener;

    private volatile boolean keepRunning = true;

    public H264Decoder(File inputFile, File outputDir, DecodeListener listener) {
        this.inputFile = inputFile;
        this.outputDir = outputDir;
        this.listener = listener;
    }

    public void stop() {
        keepRunning = false;
    }

    public void startDecode() {
        MediaCodec decoder = null;
        InputSource source = null;

        try {
            MediaFormat format;
            if (isRawAnnexBStream(inputFile)) {
                List<byte[]> nalUnits = AnnexBParser.splitNalUnits(Files.readAllBytes(inputFile.toPath()));
                if (nalUnits.isEmpty()) {
                    listener.onError("No NAL units found in " + inputFile.getName() + " - not a valid raw H.264 stream.");
                    return;
                }
                Log.d(TAG, "Raw Annex-B stream: " + nalUnits.size() + " NAL units");
                format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC,
                        RAW_STREAM_PLACEHOLDER_WIDTH, RAW_STREAM_PLACEHOLDER_HEIGHT);
                source = new AnnexBInputSource(nalUnits);
            } else {
                MediaExtractor extractor = new MediaExtractor();
                extractor.setDataSource(inputFile.getAbsolutePath());
                format = findVideoTrackFormat(extractor);
                if (format == null) {
                    extractor.release();
                    listener.onError("No video track found in " + inputFile.getName());
                    return;
                }
                Log.d(TAG, "Video track found: " + format.getString(MediaFormat.KEY_MIME));
                source = new ContainerInputSource(extractor);
            }

            decoder = MediaCodec.createByCodecName(CODEC_NAME);
            decoder.configure(format, null, null, 0);
            decoder.start();

            DecodeResult result = runDecodeLoop(decoder, source);

            Log.d(TAG, "Decode complete | frames: " + result.frameCount + " | total: " + result.totalTimeMs + " ms");
            if (keepRunning) {
                listener.onComplete(outputDir, result.frameCount, result.totalTimeMs);
            } else {
                listener.onProgress("Stopped by user after " + result.frameCount + " frames.");
            }

        } catch (IOException e) {
            Log.e(TAG, "Decode error", e);
            listener.onError("Error: " + e.getMessage());
        } finally {
            if (decoder != null) {
                decoder.stop();
                decoder.release();
            }
            if (source != null) {
                source.release();
            }
        }
    }

    private static boolean isRawAnnexBStream(File file) {
        String name = file.getName().toLowerCase();
        return name.endsWith(".h264") || name.endsWith(".264") || name.endsWith(".avc");
    }

    private static MediaFormat findVideoTrackFormat(MediaExtractor extractor) {
        for (int i = 0; i < extractor.getTrackCount(); i++) {
            MediaFormat trackFormat = extractor.getTrackFormat(i);
            String mime = trackFormat.getString(MediaFormat.KEY_MIME);
            if (mime != null && mime.startsWith("video/")) {
                extractor.selectTrack(i);
                return trackFormat;
            }
        }
        return null;
    }

    private DecodeResult runDecodeLoop(MediaCodec decoder, InputSource source) throws IOException {
        int frameCount = 0;
        boolean inputDone = false;
        boolean outputDone = false;
        long startTime = System.currentTimeMillis();
        MediaCodec.BufferInfo bufferInfo = new MediaCodec.BufferInfo();

        while (!outputDone && keepRunning) {

            if (!inputDone) {
                int inputIndex = decoder.dequeueInputBuffer(10000);
                if (inputIndex >= 0) {
                    ByteBuffer inputBuffer = decoder.getInputBuffer(inputIndex);
                    int sampleSize = source.readSample(inputBuffer);

                    if (sampleSize < 0) {
                        decoder.queueInputBuffer(inputIndex, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM);
                        inputDone = true;
                    } else {
                        decoder.queueInputBuffer(inputIndex, 0, sampleSize, source.getSampleTimeUs(), 0);
                    }
                }
            }

            int outputIndex = decoder.dequeueOutputBuffer(bufferInfo, 10000);

            if (outputIndex == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                Log.d(TAG, "Output format changed: " + decoder.getOutputFormat());
            } else if (outputIndex >= 0) {
                if (bufferInfo.size > 0) {
                    ByteBuffer outputBuffer = decoder.getOutputBuffer(outputIndex);
                    frameCount++;
                    File frameFile = new File(outputDir, String.format(Locale.US, "frame_%05d.yuv", frameCount));
                    writeFrameToFile(outputBuffer, bufferInfo, frameFile);

                    if (frameCount % 100 == 0) {
                        listener.onProgress("Decoding... frame " + frameCount);
                    }
                }

                decoder.releaseOutputBuffer(outputIndex, false);

                if ((bufferInfo.flags & MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                    outputDone = true;
                }
            }
        }

        long totalTime = System.currentTimeMillis() - startTime;
        return new DecodeResult(frameCount, totalTime);
    }

    private void writeFrameToFile(ByteBuffer buffer, MediaCodec.BufferInfo info, File outFile) throws IOException {
        buffer.position(info.offset);
        buffer.limit(info.offset + info.size);
        byte[] data = new byte[info.size];
        buffer.get(data);
        try (FileOutputStream out = new FileOutputStream(outFile)) {
            out.write(data);
        }
    }

    private static class DecodeResult {
        final int frameCount;
        final long totalTimeMs;

        DecodeResult(int frameCount, long totalTimeMs) {
            this.frameCount = frameCount;
            this.totalTimeMs = totalTimeMs;
        }
    }

    private static class ContainerInputSource implements InputSource {
        private final MediaExtractor extractor;
        private long lastSampleTimeUs;

        ContainerInputSource(MediaExtractor extractor) {
            this.extractor = extractor;
        }

        @Override
        public int readSample(ByteBuffer buffer) {
            int size = extractor.readSampleData(buffer, 0);
            if (size >= 0) {
                lastSampleTimeUs = extractor.getSampleTime();
                extractor.advance();
            }
            return size;
        }

        @Override
        public long getSampleTimeUs() {
            return lastSampleTimeUs;
        }

        @Override
        public void release() {
            extractor.release();
        }
    }

    private static class AnnexBInputSource implements InputSource {
        private final List<byte[]> nalUnits;
        private int index = 0;
        private long nextSampleTimeUs = 0;
        private long lastSampleTimeUs;

        AnnexBInputSource(List<byte[]> nalUnits) {
            this.nalUnits = nalUnits;
        }

        @Override
        public int readSample(ByteBuffer buffer) {
            if (index >= nalUnits.size()) return -1;
            byte[] nal = nalUnits.get(index++);
            buffer.put(nal);
            lastSampleTimeUs = nextSampleTimeUs;
            nextSampleTimeUs += RAW_STREAM_FRAME_DURATION_US;
            return nal.length;
        }

        @Override
        public long getSampleTimeUs() {
            return lastSampleTimeUs;
        }

        @Override
        public void release() {
            // no resources to release
        }
    }
}